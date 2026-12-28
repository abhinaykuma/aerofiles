package com.expressive.files.ui.components

import androidx.core.net.toUri
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

internal data class VideoPreview(val path: String, val uri: String?, val edge: Int, val key: String)

internal class VideoPreviewFactory(context: Context? = null) : Fetcher.Factory<VideoPreview> {
    private val maxConcurrentDecodes: Int = run {
        val am = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am?.isLowRamDevice == true) 2 else 3
    }
    private val slots = Semaphore(maxConcurrentDecodes)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    override fun create(data: VideoPreview, options: Options, imageLoader: ImageLoader) = Fetcher {
        withContext(Dispatchers.IO) {
            val cache = imageLoader.diskCache
            val cached = runCatching {
                cache?.openSnapshot(data.key)?.use { BitmapFactory.decodeFile(it.data.toString()) }
            }.getOrNull()
            if (cached != null) {
                return@withContext ImageFetchResult(cached.asImage(), true, DataSource.DISK)
            }

            val leader = CompletableDeferred<Bitmap?>()
            val existing = inFlight.putIfAbsent(data.key, leader)
            if (existing != null) {
                return@withContext existing.await()?.let {
                    ImageFetchResult(it.asImage(), true, DataSource.MEMORY)
                }
            }

            try {
                val frame = slots.withPermit {
                    ensureActive()
                    runCatching {
                        cache?.openSnapshot(data.key)?.use { BitmapFactory.decodeFile(it.data.toString()) }
                    }.getOrNull()?.let { return@withPermit it }

                    val decoded = thumbnail(data, options)
                    ensureActive()
                    if (decoded != null) cache?.store(data.key, decoded)
                    decoded
                }
                leader.complete(frame)
                frame?.let { ImageFetchResult(it.asImage(), true, DataSource.DISK) }
            } catch (ce: CancellationException) {
                leader.complete(null)
                throw ce
            } catch (_: Throwable) {
                leader.complete(null)
                null
            } finally {
                inFlight.remove(data.key, leader)
            }
        }
    }

    private fun thumbnail(data: VideoPreview, options: Options): Bitmap? {
        val uri = (data.uri ?: data.path).toUri()
        if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
            runCatching {
                options.context.contentResolver.loadThumbnail(uri, Size(data.edge, data.edge), null)
            }.getOrNull()?.let { return it }
        }
        if (Build.VERSION.SDK_INT < 27 && !data.path.startsWith("content://")) {
            @Suppress("DEPRECATION")
            return ThumbnailUtils.createVideoThumbnail(data.path, MediaStore.Video.Thumbnails.MINI_KIND)
        }
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "content") retriever.setDataSource(options.context, uri)
            else retriever.setDataSource(data.path)
            if (Build.VERSION.SDK_INT >= 27) {
                retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, data.edge, data.edge)
            } else retriever.frameAtTime
        } finally {
            retriever.release()
        }
    }

    private fun DiskCache.store(key: String, bitmap: Bitmap) {
        // A full cache must never prevent a decoded preview from reaching the screen.
        runCatching {
            val editor = openEditor(key) ?: return
            try {
                editor.data.toFile().outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                editor.commit()
            } catch (error: Exception) {
                editor.abort()
            }
        }
    }
}
