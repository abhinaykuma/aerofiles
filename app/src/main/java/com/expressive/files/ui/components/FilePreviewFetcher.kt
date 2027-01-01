package com.expressive.files.ui.components

import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import com.expressive.files.BuildConfig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Data key passed to Coil 3 for non-standard thumbnails (PDF page 0, APK icon, Audio cover art).
 */
data class FilePreviewKey(
    val path: String,
    val extension: String,
    val mimeCategory: String,
    val modifiedMillis: Long = 0L,
    val sizeBytes: Long = 0L,
    val edgePx: Int = 256
)

/**
 * Custom Coil 3 Fetcher executing strictly on Dispatchers.IO for:
 * - PDF first-page preview (aspect-preserving, capped to requested display edge)
 * - APK app icon extraction (PackageManager.getPackageArchiveInfo, PNG cached with alpha)
 * - Audio embedded album art (MediaMetadataRetriever.embeddedPicture)
 * Supports both local filesystem paths and content:// URIs, deduplicates concurrent
 * identical decodes, persists thumbnails in Coil DiskCache, and scales concurrency to device RAM.
 */
class FilePreviewFetcher(
    private val key: FilePreviewKey,
    private val context: Context,
    private val diskCache: DiskCache?,
    private val decodeSemaphore: Semaphore,
    private val inFlight: ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>
) : Fetcher {

    private val cacheKey: String
        get() = "fp|${key.path}|${key.extension}|${key.modifiedMillis}|${key.sizeBytes}|${key.edgePx}"

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val k = cacheKey
        if (BuildConfig.OPTIMIZE_FILE_LISTINGS) {
            val bitmap = ThumbnailFlights(inFlight).load(k) {
                runCatching {
                    diskCache?.openSnapshot(k)?.use { BitmapFactory.decodeFile(it.data.toString()) }
                }.getOrNull() ?: decodeSemaphore.withPermit {
                    ensureActive()
                    decodeAndStore(k)
                }
            }
            return@withContext bitmap?.let { ImageFetchResult(it.asImage(), true, DataSource.DISK) }
        }
        runCatching {
            diskCache?.openSnapshot(k)?.use { BitmapFactory.decodeFile(it.data.toString()) }
        }.getOrNull()?.let { cached ->
            return@withContext ImageFetchResult(
                image = cached.asImage(),
                isSampled = true,
                dataSource = DataSource.DISK
            )
        }

        val leader = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(k, leader)
        if (existing != null) {
            val shared = existing.await()
            return@withContext shared?.let {
                ImageFetchResult(image = it.asImage(), isSampled = true, dataSource = DataSource.MEMORY)
            }
        }

        var decoded: Bitmap? = null
        try {
            decoded = decodeSemaphore.withPermit {
                ensureActive()
                // Double-check disk cache in case a sibling finished while waiting for semaphore.
                runCatching {
                    diskCache?.openSnapshot(k)?.use { BitmapFactory.decodeFile(it.data.toString()) }
                }.getOrNull()?.let { return@withPermit it }

                decodeAndStore(k)
            }
            leader.complete(decoded)
            decoded?.let {
                ImageFetchResult(
                    image = it.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK
                )
            }
        } catch (ce: CancellationException) {
            leader.complete(null)
            throw ce
        } catch (_: Throwable) {
            leader.complete(null)
            null
        } finally {
            inFlight.remove(k, leader)
        }
    }

    private suspend fun decodeAndStore(k: String): Bitmap? {
        val isContentUri = key.path.startsWith("content://")
        val fresh: Bitmap? = if (isContentUri) {
            val uri = key.path.toUri()
            when {
                key.extension == "pdf" -> renderPdfFirstPageFromUri(uri)
                key.extension == "apk" -> extractApkIconFromUri(uri)
                key.mimeCategory == "audio" -> extractAudioCoverFromUri(uri)
                else -> null
            }
        } else {
            val file = File(key.path)
            if (!file.isFile || !file.canRead()) {
                null
            } else {
                when {
                    key.extension == "pdf" -> renderPdfFirstPage(file)
                    key.extension == "apk" -> extractApkIcon(file)
                    key.mimeCategory == "audio" -> extractAudioCover(file)
                    else -> null
                }
            }
        }
        currentCoroutineContext().ensureActive()
        if (fresh != null) {
            storeInDiskCache(k, fresh, preserveAlpha = key.extension == "apk")
        }
        return fresh
    }

    private fun renderPdfFirstPage(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            renderPdfFirstPageFromPfd(pfd)
        }
    }.getOrNull()

    private fun renderPdfFirstPageFromUri(uri: Uri): Bitmap? {
        val direct = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                renderPdfFirstPageFromPfd(pfd)
            }
        }.getOrNull()
        if (direct != null) return direct

        // Fallback if content provider PFD is non-seekable
        val tmp = File.createTempFile("prev_pdf_", ".pdf", context.cacheDir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out) }
            } ?: return null
            renderPdfFirstPage(tmp)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun renderPdfFirstPageFromPfd(pfd: ParcelFileDescriptor): Bitmap? =
        PdfRenderer(pfd).use { renderer ->
            if (renderer.pageCount <= 0) return null
            renderer.openPage(0).use { page ->
                val maxEdge = key.edgePx.coerceIn(64, 256)
                val pw = page.width.coerceAtLeast(1)
                val ph = page.height.coerceAtLeast(1)
                val scale = maxEdge.toFloat() / max(pw, ph).toFloat()
                val outW = (pw * scale).roundToInt().coerceIn(32, maxEdge)
                val outH = (ph * scale).roundToInt().coerceIn(32, maxEdge)
                val bmp = createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }

    @Suppress("DEPRECATION")
    private fun extractApkIcon(file: File): Bitmap? = runCatching {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageArchiveInfo(file.absolutePath, 0) ?: return@runCatching null
        val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
        appInfo.sourceDir = file.absolutePath
        appInfo.publicSourceDir = file.absolutePath
        drawableToBitmap(appInfo.loadIcon(pm))
    }.getOrNull()

    private fun extractApkIconFromUri(uri: Uri): Bitmap? {
        val tmp = File.createTempFile("prev_apk_", ".apk", context.cacheDir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out) }
            } ?: return null
            extractApkIcon(tmp)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun extractAudioCover(file: File): Bitmap? = runCatching {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            decodeEmbeddedArt(mmr.embeddedPicture)
        } finally {
            runCatching { mmr.release() }
        }
    }.getOrNull()

    private fun extractAudioCoverFromUri(uri: Uri): Bitmap? = runCatching {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            decodeEmbeddedArt(mmr.embeddedPicture)
        } finally {
            runCatching { mmr.release() }
        }
    }.getOrNull()

    private fun decodeEmbeddedArt(artBytes: ByteArray?): Bitmap? {
        if (artBytes == null || artBytes.isEmpty()) return null
        val target = key.edgePx.coerceIn(64, 256)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, target, target)
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, opts)
    }

    private fun storeInDiskCache(cacheKey: String, bitmap: Bitmap, preserveAlpha: Boolean) {
        val cache = diskCache ?: return
        runCatching {
            val editor = cache.openEditor(cacheKey) ?: return
            try {
                val fmt = if (preserveAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val q = if (preserveAlpha) 100 else 85
                editor.data.toFile().outputStream().use { check(bitmap.compress(fmt, q, it)) }
                editor.commit()
            } catch (_: Exception) {
                editor.abort()
            }
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 128
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 128
        val bmp = createBitmap(w.coerceAtMost(192), h.coerceAtMost(192), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bmp
    }

    private fun computeSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        while (w / sample > reqW * 2 || h / sample > reqH * 2) {
            sample *= 2
        }
        return sample
    }

    class Factory(context: Context) : Fetcher.Factory<FilePreviewKey> {
        private val appContext = context.applicationContext
        private val decodeSemaphore: Semaphore = run {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val permits = if (am?.isLowRamDevice == true) 2 else Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            Semaphore(permits)
        }
        private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

        override fun create(
            data: FilePreviewKey,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = FilePreviewFetcher(
            key = data,
            context = appContext,
            diskCache = imageLoader.diskCache,
            decodeSemaphore = decodeSemaphore,
            inFlight = inFlight
        )
    }
}
