package com.expressive.files.ui.components

import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.videoPreviewKey
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Nearby list and Recent Files sizes can reuse one bitmap without undersampling. */
internal fun previewEdge(pixels: Int, limit: Int): Int {
    val cap = limit.coerceIn(1, 256)
    val edge = pixels.coerceIn(64, 256)
    return minOf((edge + 31) / 32 * 32, cap)
}

internal fun FileItem.previewModel(edge: Int, blockVault: Boolean = true): Any? = when {
    isDirectory || isEncrypted || (blockVault && volumeKind == StorageVolumeKind.VAULT) -> null
    category == FileCategory.VIDEOS -> VideoPreview(
        path, thumbnailUri, edge, videoPreviewKey(path, modifiedMillis, sizeBytes, edge)
    )
    category == FileCategory.IMAGES -> thumbnailUri ?: path
    extension == "pdf" || extension == "apk" || category == FileCategory.AUDIO ->
        FilePreviewKey(path, extension, mimeCategory, modifiedMillis, sizeBytes, edge)
    else -> null
}

/**
 * Join before opening a disk snapshot, so identical visible requests share cache reads too.
 * A recycled row can lose its coroutine while a second row still needs the same preview.
 * Remove a cancelled producer before waking waiters, so just one can take its place.
 */
internal class ThumbnailFlights<T : Any>(
    private val active: ConcurrentHashMap<String, CompletableDeferred<T?>> = ConcurrentHashMap()
) {
    suspend fun load(key: String, produce: suspend () -> T?): T? {
        val context = currentCoroutineContext()
        while (true) {
            context.ensureActive()
            val promise = CompletableDeferred<T?>()
            val existing = active.putIfAbsent(key, promise)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (_: CancellationException) {
                    context.ensureActive()
                    continue
                }
            }
            try {
                val result = try {
                    produce()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                context.ensureActive()
                promise.complete(result)
                return result
            } finally {
                active.remove(key, promise)
                if (!promise.isCompleted) promise.cancel()
            }
        }
    }
}
