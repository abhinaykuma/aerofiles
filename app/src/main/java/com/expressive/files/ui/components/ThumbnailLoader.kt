package com.expressive.files.ui.components

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.expressive.files.data.videoPreviewKey
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.ui.screens.categoryAccent
import com.expressive.files.ui.screens.categoryIcon

/**
 * Singleton Coil 3 ImageLoader configured with VideoFrameDecoder, custom FilePreviewFetcher
 * (PDF page 0, APK icon, Audio embedded album art), memory LRU, and 150 MB disk cache.
 */
object ThumbnailLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            val appCtx = context.applicationContext
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val lowRam = am?.isLowRamDevice == true
            val memPercent = if (lowRam) 0.12 else 0.20
            val diskBytes = if (lowRam) 80L * 1024L * 1024L else 150L * 1024L * 1024L

            instance ?: ImageLoader.Builder(appCtx)
                .components {
                    add(FilePreviewKeyer())
                    add(VideoFrameDecoder.Factory())
                    add(VideoPreviewFactory(appCtx))
                    add(FilePreviewFetcher.Factory(appCtx))
                }
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(appCtx, memPercent)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(appCtx.cacheDir.resolve("image_cache"))
                        .maxSizeBytes(diskBytes)
                        .build()
                }
                .build()
                .also { instance = it }
        }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(@Suppress("UNUSED_PARAMETER") context: Context, level: Int) {
        val cache = instance?.memoryCache ?: return
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> cache.clear()
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.trimToSize(cache.maxSize / 2L)
        }
    }
}

private class FilePreviewKeyer : Keyer<FilePreviewKey> {
    override fun key(data: FilePreviewKey, options: Options): String =
        "${data.path}|${data.extension}|${data.mimeCategory}|${data.modifiedMillis}|${data.sizeBytes}|${data.edgePx}"
}

/**
 * 120fps-safe asynchronous file thumbnail box.
 * Uses explicit `.size(decodeSizePx, decodeSizePx)` and `.crossfade(150)` with squircle fallback.
 */
@Composable
fun FileThumbnailBox(
    file: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    decodeSizePx: Int = 256,
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { ThumbnailLoader.get(context) }

    val supportsPreview = !file.isDirectory && !file.isEncrypted && (
        file.category == FileCategory.IMAGES ||
            file.category == FileCategory.VIDEOS ||
            file.extension == "pdf" ||
            file.extension == "apk" ||
            file.category == FileCategory.AUDIO
        )

    val containerColor = if (file.isDirectory) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        categoryAccent(file.category).copy(alpha = 0.14f)
    }

    val density = LocalDensity.current
    val targetEdgePx = remember(size, decodeSizePx, density) {
        with(density) { size.roundToPx() }.coerceIn(64, decodeSizePx)
    }

    var showFallback by remember(file.path, file.modifiedMillis, file.sizeBytes, file.thumbnailUri, supportsPreview) { mutableStateOf(!supportsPreview) }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        if (supportsPreview && !showFallback) {
            val dataModel: Any = when {
                file.category == FileCategory.VIDEOS -> VideoPreview(
                    file.path, file.thumbnailUri, targetEdgePx,
                    videoPreviewKey(file.path, file.modifiedMillis, file.sizeBytes, targetEdgePx)
                )
                file.category == FileCategory.IMAGES ->
                    file.thumbnailUri ?: file.path
                else -> FilePreviewKey(
                    path = file.path,
                    extension = file.extension,
                    mimeCategory = file.mimeCategory,
                    modifiedMillis = file.modifiedMillis,
                    sizeBytes = file.sizeBytes,
                    edgePx = targetEdgePx
                )
            }

            val request = remember(
                dataModel,
                file.path,
                file.modifiedMillis,
                file.sizeBytes,
                targetEdgePx
            ) {
                val versionKey = "${file.path}|${file.modifiedMillis}|${file.sizeBytes}|$targetEdgePx"
                ImageRequest.Builder(context)
                    .data(dataModel)
                    .size(targetEdgePx, targetEdgePx)
                    .allowHardware(true)
                    .crossfade(false)
                    .apply {
                        when (dataModel) {
                            is VideoPreview -> {
                                memoryCacheKey(dataModel.key)
                                diskCacheKey(dataModel.key)
                            }
                            is FilePreviewKey -> {
                                memoryCacheKey(versionKey)
                                diskCacheKey("fp|${dataModel.path}|${dataModel.extension}|${dataModel.modifiedMillis}|${dataModel.sizeBytes}|${dataModel.edgePx}")
                            }
                            else -> {
                                memoryCacheKey("img|$versionKey")
                                diskCacheKey("img|$versionKey")
                            }
                        }
                    }
                    .build()
            }

            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { showFallback = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (file.isDirectory) Icons.Rounded.Folder else categoryIcon(file.category),
                contentDescription = null,
                tint = if (file.isDirectory) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    categoryAccent(file.category)
                }
            )
        }

        if (file.category == FileCategory.VIDEOS && !file.durationLabel.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = Color(0xB3000000),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
            ) {
                Text(
                    text = file.durationLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}
