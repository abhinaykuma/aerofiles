package com.expressive.files.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Data key passed to Coil 3 for non-standard thumbnails (PDF page 0, APK icon, Audio cover art).
 */
data class FilePreviewKey(
    val path: String,
    val extension: String,
    val mimeCategory: String
)

/**
 * Custom Coil 3 Fetcher executing strictly on Dispatchers.IO for:
 * - PDF first-page preview (200x260 via PdfRenderer)
 * - APK app icon extraction (PackageManager.getPackageArchiveInfo)
 * - Audio embedded album art (MediaMetadataRetriever.embeddedPicture)
 */
class FilePreviewFetcher(
    private val key: FilePreviewKey,
    private val context: Context
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        try {
            val file = File(key.path)
            if (!file.exists() || !file.canRead()) return@withContext null

            val bitmap: Bitmap? = when {
                key.extension == "pdf" -> renderPdfFirstPage(file)
                key.extension == "apk" -> extractApkIcon(file)
                key.mimeCategory == "audio" -> extractAudioCover(file)
                else -> null
            }

            bitmap?.let {
                ImageFetchResult(
                    image = it.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun renderPdfFirstPage(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return@runCatching null
                renderer.openPage(0).use { page ->
                    val bmp = Bitmap.createBitmap(200, 260, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractApkIcon(file: File): Bitmap? = runCatching {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageArchiveInfo(file.absolutePath, 0) ?: return@runCatching null
        val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
        appInfo.sourceDir = file.absolutePath
        appInfo.publicSourceDir = file.absolutePath
        drawableToBitmap(appInfo.loadIcon(pm))
    }.getOrNull()

    private fun extractAudioCover(file: File): Bitmap? = runCatching {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            val artBytes = mmr.embeddedPicture ?: return@runCatching null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, opts)
            opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, 160, 160)
            opts.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size, opts)
        } finally {
            runCatching { mmr.release() }
        }
    }.getOrNull()

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 128
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 128
        val bmp = Bitmap.createBitmap(w.coerceAtMost(192), h.coerceAtMost(192), Bitmap.Config.ARGB_8888)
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

    class Factory(private val context: Context) : Fetcher.Factory<FilePreviewKey> {
        override fun create(
            data: FilePreviewKey,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = FilePreviewFetcher(data, context)
    }
}
