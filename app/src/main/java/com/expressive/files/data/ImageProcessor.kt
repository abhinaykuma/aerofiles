package com.expressive.files.data

import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream

enum class PhotoFilterPreset(val label: String) {
    ORIGINAL("Original"),
    VIVID("Vivid"),
    WARM("Warm"),
    COOL("Cool"),
    BW("B&W"),
    FADE("Fade")
}

enum class ImageOutputFormat(val ext: String) {
    JPG("jpg"),
    JPEG("jpeg"),
    PNG("png"),
    WEBP("webp"),
    BMP("bmp"),
    ICO("ico")
}

data class ImageSourceInfo(
    val sourceUriOrPath: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long
)

data class CompressedImageResult(
    val outputFile: File,
    val originalBytes: Long,
    val outputBytes: Long,
    val width: Int,
    val height: Int
)

data class BatchImageConversionResult(
    val outputs: List<CompressedImageResult>,
    val failures: List<Pair<String, String>>
)

/**
 * Real Image Processing pipeline:
 * - EXIF/GPS metadata stripping via AndroidX ExifInterface
 * - Resize & center-crop
 * - Format conversion (PNG / JPG / WEBP / ICO)
 * - Text watermark overlay
 * - Batch pattern renaming
 */
object ImageProcessor {

    suspend fun stripExifMetadata(context: Context, filePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(filePath)
            val tagsToClear = listOf(
                ExifInterface.TAG_GPS_LATITUDE,
                ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE,
                ExifInterface.TAG_GPS_TIMESTAMP,
                ExifInterface.TAG_GPS_DATESTAMP,
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_USER_COMMENT,
                ExifInterface.TAG_ARTIST,
                ExifInterface.TAG_CAMERA_OWNER_NAME
            )
            tagsToClear.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            ToolOutputs.record(context, File(filePath))
        }
    }

    suspend fun processAndSave(
        context: Context,
        sourcePath: String,
        maxDimension: Int,
        squareCrop: Boolean,
        outputFormat: ImageOutputFormat,
        watermarkText: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val srcFile = File(sourcePath)
            if (!srcFile.exists()) throw IllegalStateException("Image file not found")
            val targetEdge = if (maxDimension > 0) {
                if (squareCrop) (maxDimension * 2).coerceAtMost(4096) else maxDimension.coerceAtLeast(512)
            } else {
                3072
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim > 0 && maxDim / sample > targetEdge) {
                sample *= 2
            }

            var working: Bitmap = BitmapFactory.decodeFile(
                srcFile.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: throw IllegalStateException("Unable to decode image")

            try {
                var cur = working
                if (squareCrop) {
                    val side = minOf(cur.width, cur.height)
                    val x = (cur.width - side) / 2
                    val y = (cur.height - side) / 2
                    val cropped = Bitmap.createBitmap(cur, x, y, side, side)
                    if (cropped !== cur) cur.recycle()
                    cur = cropped
                    working = cur
                }

                if (maxDimension > 0 && (cur.width > maxDimension || cur.height > maxDimension)) {
                    val scale = maxDimension.toFloat() / maxOf(cur.width, cur.height).toFloat()
                    val targetW = (cur.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (cur.height * scale).toInt().coerceAtLeast(1)
                    val scaled = cur.scale(targetW, targetH, true)
                    if (scaled !== cur) cur.recycle()
                    cur = scaled
                    working = cur
                }

                if (watermarkText.isNotBlank()) {
                    val mutable = if (cur.isMutable) {
                        cur
                    } else {
                        cur.copy(Bitmap.Config.ARGB_8888, true).also {
                            if (it !== cur) cur.recycle()
                        }
                    }
                    cur = mutable
                    working = cur
                    val canvas = Canvas(mutable)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(190, 255, 255, 255)
                        textSize = (mutable.width * 0.045f).coerceIn(24f, 96f)
                        setShadowLayer(6f, 2f, 2f, Color.argb(160, 0, 0, 0))
                    }
                    val padding = mutable.width * 0.04f
                    canvas.drawText(watermarkText, padding, mutable.height - padding, paint)
                }

                val outName = "${srcFile.nameWithoutExtension}_edited.${outputFormat.ext}"
                val outFile = AtomicFileOperations.uniqueChild(ToolOutputs.directory(context), outName)

                writeFormattedToFile(cur, outputFormat, 92, outFile)
                ToolOutputs.record(context, outFile)
                outFile
            } finally {
                if (!working.isRecycled) working.recycle()
            }
        }
    }

    private fun writeIcoFile(bitmap: Bitmap, outFile: File) {
        val iconBmp = bitmap.scale(256, 256, true)
        val pngBytes = try {
            encodeBitmap(iconBmp, Bitmap.CompressFormat.PNG, 100)
        } finally {
            if (iconBmp !== bitmap && !iconBmp.isRecycled) iconBmp.recycle()
        }
        AtomicFileOperations.atomicWrite(outFile) { fos ->
            // ICO Header (6 bytes) + 1 Directory Entry (16 bytes) + PNG payload
            val header = ByteArray(22)
            header[2] = 1 // type = ICO
            header[4] = 1 // count = 1
            header[6] = 0 // 256px width
            header[7] = 0 // 256px height
            header[10] = 1 // color planes
            header[12] = 32 // bpp
            val size = pngBytes.size
            header[14] = (size and 0xFF).toByte()
            header[15] = ((size shr 8) and 0xFF).toByte()
            header[16] = ((size shr 16) and 0xFF).toByte()
            header[17] = ((size shr 24) and 0xFF).toByte()
            header[18] = 22 // offset = 22
            fos.write(header)
            fos.write(pngBytes)
        }
    }

    suspend fun batchPatternRename(
        context: Context,
        filePaths: List<String>,
        patternPrefix: String,
        startIndex: Int = 1
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPrefix = patternPrefix.trim().ifBlank { "Item" }
            require(File(cleanPrefix).name == cleanPrefix) { "Enter a name without folders" }
            val renamed = mutableListOf<File>()
            filePaths.forEachIndexed { idx, path ->
                val src = File(path)
                val parent = src.parentFile ?: return@forEachIndexed
                if (!src.exists()) return@forEachIndexed
                val ext = src.extension.let { if (it.isBlank()) "" else ".$it" }
                val dest = File(parent, "${cleanPrefix}_${startIndex + idx}$ext")
                if (!dest.exists() && src.renameTo(dest)) {
                    renamed += dest
                }
            }
            ToolOutputs.record(context, *renamed.toTypedArray())
            renamed.size
        }
    }

    suspend fun inspectImageSource(context: Context, sourceUriOrPath: String): Result<ImageSourceInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val staged = stageImageSource(context, sourceUriOrPath)
                try {
                    val (w, h) = inspectStagedImageDimensions(staged.file)
                        ?: throw IllegalStateException("Cannot read selected image")
                    ImageSourceInfo(
                        sourceUriOrPath = sourceUriOrPath,
                        displayName = staged.displayName,
                        width = w,
                        height = h,
                        sizeBytes = staged.sizeBytes
                    )
                } finally {
                    if (staged.isTemp) staged.file.delete()
                }
            }
        }

    suspend fun compressToTargetKb(
        context: Context,
        sourceUriOrPath: String,
        targetKb: Int,
        outputFormat: ImageOutputFormat = ImageOutputFormat.JPG
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val staged = stageImageSource(context, sourceUriOrPath)
            try {
                val originalBytes = staged.sizeBytes
                val baseName = staged.displayName
                require(targetKb in 1..999999)
                val targetBytes = targetKb * 1024L
                val webp = outputFormat == ImageOutputFormat.WEBP
                var working: Bitmap = decodeOrientedBitmapFromStagedFile(staged.file, maxEdge = 3072)
                    ?: throw IllegalStateException("Unable to decode image (${staged.displayName})")

                try {
                    var cur = working
                    val fmt = resolveLossyFormat(outputFormat)
                    var bestBytes: ByteArray? = null
                    var attempts = 0
                    while (attempts < 24) {
                        var low = 12
                        var high = 96
                        var localBest: ByteArray? = null
                        while (low <= high) {
                            val mid = (low + high) / 2
                            val encoded = encodeBitmap(cur, fmt, mid)
                            if (fitsImageTarget(encoded.size, targetBytes, webp)) {
                                localBest = encoded
                                low = mid + 1
                            } else {
                                high = mid - 1
                            }
                        }
                        if (localBest != null) {
                            bestBytes = localBest
                            break
                        }
                        val minAt10 = encodeBitmap(cur, fmt, 10)
                        bestBytes = minAt10
                        if (fitsImageTarget(minAt10.size, targetBytes, webp) || maxOf(cur.width, cur.height) <= 32) {
                            break
                        }
                        val nextW = (cur.width * 0.80f).toInt().coerceAtLeast(1)
                        val nextH = (cur.height * 0.80f).toInt().coerceAtLeast(1)
                        val scaled = cur.scale(nextW, nextH, true)
                        if (scaled !== cur) cur.recycle()
                        cur = scaled
                        working = cur
                        attempts++
                    }

                    val finalBytes = bestBytes ?: encodeBitmap(cur, fmt, 80)
                    val chosenExt = if (outputFormat == ImageOutputFormat.JPEG) "jpeg" else fmtExt(fmt)
                    val outFile = createOutputImageFile(context, "${baseName}_${targetKb}kb", chosenExt)
                    AtomicFileOperations.atomicWrite(outFile, expectedBytes = targetBytes) { output ->
                        exactImageSize(finalBytes, targetBytes, webp, output)
                    }
                    ToolOutputs.record(context, outFile)
                    CompressedImageResult(
                        outputFile = outFile,
                        originalBytes = originalBytes,
                        outputBytes = outFile.length(),
                        width = cur.width,
                        height = cur.height
                    )
                } finally {
                    if (!working.isRecycled) working.recycle()
                }
            } finally {
                if (staged.isTemp) staged.file.delete()
            }
        }
    }

    suspend fun compressPixels(
        context: Context,
        sourceUriOrPath: String,
        scalePercent: Int,
        quality: Int,
        outputFormat: ImageOutputFormat = ImageOutputFormat.JPG
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val staged = stageImageSource(context, sourceUriOrPath)
            try {
                val originalBytes = staged.sizeBytes
                val baseName = staged.displayName
                val original = decodeOrientedBitmapFromStagedFile(staged.file, maxEdge = 3072)
                    ?: throw IllegalStateException("Unable to decode image (${staged.displayName})")
                var scaled: Bitmap? = null
                try {
                    val factor = (scalePercent.coerceIn(10, 100) / 100f)
                    val targetW = (original.width * factor).toInt().coerceAtLeast(16)
                    val targetH = (original.height * factor).toInt().coerceAtLeast(16)
                    scaled = if (targetW == original.width && targetH == original.height) {
                        original
                    } else {
                        original.scale(targetW, targetH, true).also {
                            if (!original.isRecycled) original.recycle()
                        }
                    }
                    val outFile = createOutputImageFile(context, "${baseName}_${scalePercent}pct", outputFormat.ext)
                    writeFormattedToFile(scaled, outputFormat, quality.coerceIn(10, 100), outFile)
                    ToolOutputs.record(context, outFile)
                    CompressedImageResult(
                        outputFile = outFile,
                        originalBytes = originalBytes,
                        outputBytes = outFile.length(),
                        width = scaled.width,
                        height = scaled.height
                    )
                } finally {
                    scaled?.let { if (!it.isRecycled) it.recycle() }
                    if (!original.isRecycled && original !== scaled) original.recycle()
                }
            } finally {
                if (staged.isTemp) staged.file.delete()
            }
        }
    }

    suspend fun resizeDimensions(
        context: Context,
        sourceUriOrPath: String,
        targetWidth: Int,
        targetHeight: Int,
        quality: Int = 92,
        outputFormat: ImageOutputFormat = ImageOutputFormat.JPG
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val staged = stageImageSource(context, sourceUriOrPath)
            try {
                val originalBytes = staged.sizeBytes
                val baseName = staged.displayName
                val original = decodeOrientedBitmapFromStagedFile(staged.file, maxEdge = 3072)
                    ?: throw IllegalStateException("Unable to decode image (${staged.displayName})")
                var resized: Bitmap? = null
                try {
                    val safeW = targetWidth.coerceIn(16, 8192)
                    val safeH = targetHeight.coerceIn(16, 8192)
                    resized = original.scale(safeW, safeH, true)
                    if (resized !== original && !original.isRecycled) original.recycle()
                    val outFile = createOutputImageFile(context, "${baseName}_${safeW}x${safeH}", outputFormat.ext)
                    writeFormattedToFile(resized, outputFormat, quality.coerceIn(10, 100), outFile)
                    ToolOutputs.record(context, outFile)
                    CompressedImageResult(
                        outputFile = outFile,
                        originalBytes = originalBytes,
                        outputBytes = outFile.length(),
                        width = safeW,
                        height = safeH
                    )
                } finally {
                    resized?.let { if (!it.isRecycled) it.recycle() }
                    if (!original.isRecycled && original !== resized) original.recycle()
                }
            } finally {
                if (staged.isTemp) staged.file.delete()
            }
        }
    }

    suspend fun convertPhotoFormat(
        context: Context,
        sourceUriOrPath: String,
        outputFormat: ImageOutputFormat,
        quality: Int = 94,
        webpLossless: Boolean = false,
        maxResizeEdgePx: Int? = null,
        preserveTransparency: Boolean = true
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        try {
            ensureActive()
            val staged = stageImageSource(context, sourceUriOrPath)
            try {
                val originalBytes = staged.sizeBytes
                val baseName = staged.displayName
                val decoded = decodeOrientedBitmapFromStagedFile(staged.file, maxEdge = 3072)
                    ?: throw IllegalStateException("Unable to decode image (${staged.displayName})")
                val prepared = scaleDownBitmapIfNeeded(decoded, maxResizeEdgePx)
                try {
                    ensureActive()
                    val outFile = createOutputImageFile(context, "${baseName}_converted", outputFormat.ext)
                    writeFormattedToFile(
                        bitmap = prepared,
                        fmt = outputFormat,
                        quality = quality.coerceIn(15, 100),
                        outFile = outFile,
                        webpLossless = webpLossless,
                        preserveTransparency = preserveTransparency
                    )
                    ToolOutputs.record(context, outFile)
                    Result.success(
                        CompressedImageResult(
                            outputFile = outFile,
                            originalBytes = originalBytes,
                            outputBytes = outFile.length(),
                            width = prepared.width,
                            height = prepared.height
                        )
                    )
                } finally {
                    if (prepared !== decoded && !decoded.isRecycled) decoded.recycle()
                    if (!prepared.isRecycled) prepared.recycle()
                }
            } finally {
                if (staged.isTemp) staged.file.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Sequentially converts multiple photos into separate non-destructive output files inside
     * AeroFiles' tool output directory, holding at most one decoded bitmap in memory at a time.
     */
    suspend fun convertBatch(
        context: Context,
        sources: List<String>,
        outputFormat: ImageOutputFormat,
        quality: Int = 94,
        webpLossless: Boolean = false,
        maxResizeEdgePx: Int? = null,
        preserveTransparency: Boolean = true,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): BatchImageConversionResult = withContext(Dispatchers.IO) {
        val outputs = mutableListOf<CompressedImageResult>()
        val failures = mutableListOf<Pair<String, String>>()
        val uniqueSources = sources.distinct()
        uniqueSources.forEachIndexed { index, src ->
            ensureActive()
            val res = convertPhotoFormat(
                context = context,
                sourceUriOrPath = src,
                outputFormat = outputFormat,
                quality = quality,
                webpLossless = webpLossless,
                maxResizeEdgePx = maxResizeEdgePx,
                preserveTransparency = preserveTransparency
            )
            res.onSuccess { outputs += it }
                .onFailure { err -> failures += src to (err.message ?: "Conversion failed") }
            onProgress(index + 1, uniqueSources.size)
        }
        BatchImageConversionResult(outputs = outputs, failures = failures)
    }

    internal fun calculateCompressionSavingsPercent(originalBytes: Long, outputBytes: Long): Int {
        if (originalBytes <= 0L) return 0
        return (((originalBytes - outputBytes) * 100.0) / originalBytes).roundToInt()
    }

    internal fun estimateConvertedSizeBytes(
        width: Int,
        height: Int,
        originalBytes: Long,
        fmt: ImageOutputFormat,
        quality: Int,
        webpLossless: Boolean,
        maxResizeEdgePx: Int? = null
    ): Long {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val scaleFactor = if (maxResizeEdgePx != null && maxResizeEdgePx > 0 && max(w, h) > maxResizeEdgePx) {
            val r = maxResizeEdgePx.toDouble() / max(w, h).toDouble()
            r * r
        } else {
            1.0
        }
        val basePixels = (w.toDouble() * h.toDouble() * scaleFactor).coerceAtLeast(1.0)
        val qNorm = (quality.coerceIn(15, 100) / 100.0)
        val estimated = when (fmt) {
            ImageOutputFormat.BMP -> (basePixels * 3.0 + 54.0).roundToLong()
            ImageOutputFormat.ICO -> (minOf(basePixels, 256.0 * 256.0) * 1.4).roundToLong()
            ImageOutputFormat.PNG -> if (originalBytes > 0L) {
                (originalBytes * scaleFactor * 1.35).roundToLong().coerceAtLeast((basePixels * 0.45).roundToLong())
            } else {
                (basePixels * 0.9).roundToLong()
            }
            ImageOutputFormat.WEBP -> if (webpLossless) {
                if (originalBytes > 0L) {
                    (originalBytes * scaleFactor * 1.10).roundToLong().coerceAtLeast((basePixels * 0.35).roundToLong())
                } else {
                    (basePixels * 0.65).roundToLong()
                }
            } else {
                val factor = 0.08 + 0.36 * (qNorm * qNorm)
                (basePixels * factor).roundToLong().coerceAtLeast(2048L)
            }
            ImageOutputFormat.JPG, ImageOutputFormat.JPEG -> {
                val factor = 0.11 + 0.45 * (qNorm * qNorm)
                (basePixels * factor).roundToLong().coerceAtLeast(2048L)
            }
        }
        return estimated.coerceAtLeast(512L)
    }

    internal fun isNativeWebpLosslessSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.R

    internal fun effectiveWebpQuality(
        quality: Int,
        lossless: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Int = if (lossless && sdkInt < Build.VERSION_CODES.R) 100 else quality.coerceIn(15, 100)

    internal fun resolveWebpCompressFormat(lossless: Boolean): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    fun buildPhotoColorMatrix(
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        preset: PhotoFilterPreset = PhotoFilterPreset.ORIGINAL
    ): ColorMatrix {
        val result = ColorMatrix()

        // Preset base transform
        val presetMatrix = when (preset) {
            PhotoFilterPreset.ORIGINAL -> ColorMatrix()
            PhotoFilterPreset.VIVID -> ColorMatrix().apply { setSaturation(1.38f) }
            PhotoFilterPreset.WARM -> ColorMatrix(
                floatArrayOf(
                    1.12f, 0f, 0f, 0f, 10f,
                    0f, 1.03f, 0f, 0f, 4f,
                    0f, 0f, 0.88f, 0f, -6f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            PhotoFilterPreset.COOL -> ColorMatrix(
                floatArrayOf(
                    0.90f, 0f, 0f, 0f, -4f,
                    0f, 1.00f, 0f, 0f, 4f,
                    0f, 0f, 1.16f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            PhotoFilterPreset.BW -> ColorMatrix().apply { setSaturation(0f) }
            PhotoFilterPreset.FADE -> ColorMatrix(
                floatArrayOf(
                    0.86f, 0f, 0f, 0f, 22f,
                    0f, 0.86f, 0f, 0f, 22f,
                    0f, 0f, 0.88f, 0f, 26f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        result.postConcat(presetMatrix)

        if (saturation != 1f) {
            val satM = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2.2f)) }
            result.postConcat(satM)
        }

        if (contrast != 1f || brightness != 0f) {
            val c = contrast.coerceIn(0.4f, 2.0f)
            val translate = (-0.5f * c + 0.5f) * 255f + brightness.coerceIn(-100f, 100f)
            val bcM = ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, translate,
                    0f, c, 0f, 0f, translate,
                    0f, 0f, c, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(bcM)
        }
        return result
    }

    suspend fun applyPhotoEditsAndSave(
        context: Context,
        sourcePathOrUri: String,
        rotationDegrees: Float,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        cropAspectRatio: Float?,
        brightness: Float,
        contrast: Float,
        saturation: Float,
        preset: PhotoFilterPreset,
        watermarkText: String,
        outputFormat: ImageOutputFormat,
        overwriteOriginal: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val staged = stageImageSource(context, sourcePathOrUri)
            try {
                val baseName = staged.displayName
                var working: Bitmap = decodeOrientedBitmapFromStagedFile(staged.file, maxEdge = 3200)
                    ?: throw IllegalStateException("Unable to decode image (${staged.displayName})")

            try {
                var cur = working
                // 1. Rotate / Flip
                val normRot = ((rotationDegrees % 360f) + 360f) % 360f
                if (normRot != 0f || flipHorizontal || flipVertical) {
                    val m = Matrix().apply {
                        if (normRot != 0f) postRotate(normRot)
                        if (flipHorizontal || flipVertical) {
                            postScale(if (flipHorizontal) -1f else 1f, if (flipVertical) -1f else 1f)
                        }
                    }
                    val transformed = Bitmap.createBitmap(cur, 0, 0, cur.width, cur.height, m, true)
                    if (transformed !== cur) cur.recycle()
                    cur = transformed
                    working = cur
                }

                // 2. Center Aspect Crop
                if (cropAspectRatio != null && cropAspectRatio > 0f) {
                    val w = cur.width
                    val h = cur.height
                    val currentRatio = w.toFloat() / h.toFloat()
                    val (cropW, cropH) = if (currentRatio > cropAspectRatio) {
                        val targetW = (h * cropAspectRatio).toInt().coerceIn(1, w)
                        targetW to h
                    } else {
                        val targetH = (w / cropAspectRatio).toInt().coerceIn(1, h)
                        w to targetH
                    }
                    val x = ((w - cropW) / 2).coerceAtLeast(0)
                    val y = ((h - cropH) / 2).coerceAtLeast(0)
                    if (cropW != w || cropH != h) {
                        val cropped = Bitmap.createBitmap(cur, x, y, cropW, cropH)
                        if (cropped !== cur) cur.recycle()
                        cur = cropped
                        working = cur
                    }
                }

                // 3. Color adjustments + Preset + Optional Watermark
                val hasColorChange = brightness != 0f || contrast != 1f || saturation != 1f || preset != PhotoFilterPreset.ORIGINAL
                val hasWatermark = watermarkText.isNotBlank()
                if (hasColorChange || hasWatermark) {
                    val outBmp = createBitmap(cur.width, cur.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(outBmp)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    if (hasColorChange) {
                        paint.colorFilter = ColorMatrixColorFilter(
                            buildPhotoColorMatrix(brightness, contrast, saturation, preset)
                        )
                    }
                    canvas.drawBitmap(cur, 0f, 0f, paint)
                    if (outBmp !== cur) cur.recycle()
                    cur = outBmp
                    working = cur

                    if (hasWatermark) {
                        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(200, 255, 255, 255)
                            textSize = (cur.width * 0.042f).coerceIn(22f, 92f)
                            setShadowLayer(6f, 2f, 2f, Color.argb(170, 0, 0, 0))
                        }
                        val pad = cur.width * 0.04f
                        canvas.drawText(watermarkText, pad, cur.height - pad, wmPaint)
                    }
                }

                val srcFile = if (!sourcePathOrUri.startsWith("content://") && !sourcePathOrUri.startsWith("file://")) {
                    File(sourcePathOrUri)
                } else null
                val outFile = if (overwriteOriginal && srcFile != null && srcFile.exists() && srcFile.canWrite()) {
                    writeFormattedToFile(cur, outputFormat, 94, srcFile)
                    ToolOutputs.record(context, srcFile)
                    srcFile
                } else {
                    val parentDir = ToolOutputs.directory(context)
                    val candidate = uniquePhotoFile(parentDir, "${baseName}_edited.${outputFormat.ext}")
                    writeFormattedToFile(cur, outputFormat, 94, candidate)
                    ToolOutputs.record(context, candidate)
                    candidate
                }
                outFile
            } finally {
                if (!working.isRecycled) working.recycle()
            }
            } finally {
                if (staged.isTemp) staged.file.delete()
            }
        }
    }

    private fun uniquePhotoFile(parent: File, fileName: String): File {
        var f = File(parent, fileName)
        if (!f.exists()) return f
        val stem = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "jpg")
        var n = 2
        while (f.exists()) {
            f = File(parent, "${stem}_$n.$ext")
            n++
        }
        return f
    }

    private data class StagedImageSource(
        val file: File,
        val displayName: String,
        val sizeBytes: Long,
        val isTemp: Boolean
    )

    internal fun decodeBitmapForTool(
        context: Context,
        sourceUriOrPath: String,
        maxEdge: Int = 3072
    ): Bitmap? {
        val staged = runCatching { stageImageSource(context, sourceUriOrPath) }.getOrNull() ?: return null
        return try {
            decodeOrientedBitmapFromStagedFile(staged.file, maxEdge)
        } finally {
            if (staged.isTemp) staged.file.delete()
        }
    }

    internal fun selectWritableDir(candidates: List<File>): File? =
        candidates.firstOrNull { isDirectoryWritable(it) }

    internal fun isDirectoryWritable(dir: File): Boolean =
        runCatching {
            if (!dir.exists() && !dir.mkdirs()) return@runCatching false
            if (!dir.isDirectory) return@runCatching false
            val probe = File.createTempFile(".aeroprobe_", ".tmp", dir)
            probe.delete()
            true
        }.getOrDefault(false)

    private fun sanitizeImageStem(raw: String?): String =
        raw?.substringBeforeLast('.')
            ?.replace(Regex("[^A-Za-z0-9_-]"), "_")
            ?.trim('_')
            ?.ifBlank { "image" }
            ?: "image"

    private fun stageImageSource(context: Context, sourceUriOrPath: String): StagedImageSource {
        if (!sourceUriOrPath.startsWith("content://")) {
            val path = if (sourceUriOrPath.startsWith("file://")) {
                sourceUriOrPath.toUri().path ?: sourceUriOrPath
            } else {
                sourceUriOrPath
            }
            val file = File(path)
            if (!file.exists() || !file.canRead()) {
                throw IllegalStateException("Image file not found or unreadable")
            }
            return StagedImageSource(
                file = file,
                displayName = sanitizeImageStem(file.name),
                sizeBytes = file.length(),
                isTemp = false
            )
        }

        val uri = sourceUriOrPath.toUri()
        var displayName: String? = null
        var queriedSize = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) queriedSize = cursor.getLong(sizeIdx)
                }
            }
        }

        val tempFile = File.createTempFile("aeroimg_", ".tmp", context.cacheDir)
        var copiedOk = false
        try {
            val copiedBytes = copyUriToTempFile(context, uri, tempFile)
            if (copiedBytes <= 0L) {
                throw IllegalStateException("Selected image stream is empty or inaccessible")
            }
            copiedOk = true
            val rawName = displayName ?: uri.lastPathSegment?.substringAfterLast('/')
            return StagedImageSource(
                file = tempFile,
                displayName = sanitizeImageStem(rawName),
                sizeBytes = if (queriedSize > 0L) queriedSize else copiedBytes,
                isTemp = true
            )
        } finally {
            if (!copiedOk) tempFile.delete()
        }
    }

    private fun copyUriToTempFile(context: Context, uri: Uri, dst: File): Long {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dst).use { out ->
                input.copyTo(out, bufferSize = 32 * 1024)
            }
            return dst.length()
        }
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                FileOutputStream(dst).use { out ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            }
            return dst.length()
        }
        throw IllegalStateException("Cannot open selected image URI")
    }

    private fun inspectStagedImageDimensions(stagedFile: File): Pair<Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(stagedFile.absolutePath, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            return bounds.outWidth to bounds.outHeight
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var decodedSize: Pair<Int, Int>? = null
            runCatching {
                val src = ImageDecoder.createSource(stagedFile)
                val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decodedSize = info.size.width to info.size.height
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetSampleSize(4)
                }
                bmp.recycle()
            }
            decodedSize?.takeIf { it.first > 0 && it.second > 0 }?.let { return it }
        }

        val icoPng = runCatching { extractPngFromIcoBytes(stagedFile.readBytes()) }.getOrNull()
        if (icoPng != null) {
            val icoBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(icoPng, 0, icoPng.size, icoBounds)
            if (icoBounds.outWidth > 0 && icoBounds.outHeight > 0) {
                return icoBounds.outWidth to icoBounds.outHeight
            }
        }
        return null
    }

    private fun decodeOrientedBitmapFromStagedFile(
        stagedFile: File,
        maxEdge: Int = 3072
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(stagedFile.absolutePath, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > maxEdge) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val base = BitmapFactory.decodeFile(stagedFile.absolutePath, opts)
            if (base != null) {
                val orientation = runCatching {
                    ExifInterface(stagedFile.absolutePath).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                return ensureSoftwareArgb8888(applyExifOrientation(base, orientation))
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val src = ImageDecoder.createSource(stagedFile)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val maxDim = maxOf(w, h)
                    if (maxDim > maxEdge && maxDim > 0) {
                        val scale = maxEdge.toFloat() / maxDim.toFloat()
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
            if (decoded != null) {
                return ensureSoftwareArgb8888(decoded)
            }
        }

        val icoPng = runCatching { extractPngFromIcoBytes(stagedFile.readBytes()) }.getOrNull()
        if (icoPng != null) {
            val icoBmp = BitmapFactory.decodeByteArray(icoPng, 0, icoPng.size)
            if (icoBmp != null) return ensureSoftwareArgb8888(icoBmp)
        }
        return null
    }

    internal fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            bitmap
        }
    }

    private fun ensureSoftwareArgb8888(bitmap: Bitmap): Bitmap {
        val needsCopy = bitmap.config == Bitmap.Config.HARDWARE ||
            bitmap.config == null
        if (!needsCopy) return bitmap
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return bitmap
        if (copy !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return copy
    }

    /**
     * Extracts the largest embedded PNG payload from a Windows `.ico` container so `.ico`
     * files can also be inspected or converted back into JPG/PNG/WEBP cleanly.
     */
    internal fun extractPngFromIcoBytes(bytes: ByteArray): ByteArray? {
        if (bytes.size < 22) return null
        val reserved = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        val type = (bytes[2].toInt() and 0xFF) or ((bytes[3].toInt() and 0xFF) shl 8)
        val count = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8)
        if (reserved != 0 || type != 1 || count <= 0) return null

        var bestPayload: ByteArray? = null
        val maxEntries = minOf(count, (bytes.size - 6) / 16)
        for (i in 0 until maxEntries) {
            val entryOff = 6 + i * 16
            val bytesInRes = readLeInt(bytes, entryOff + 8)
            val imageOffset = readLeInt(bytes, entryOff + 12)
            if (bytesInRes <= 8 || imageOffset < 6 || imageOffset + bytesInRes > bytes.size) continue
            val isPng = bytes[imageOffset] == 0x89.toByte() &&
                bytes[imageOffset + 1] == 'P'.code.toByte() &&
                bytes[imageOffset + 2] == 'N'.code.toByte() &&
                bytes[imageOffset + 3] == 'G'.code.toByte()
            if (isPng && (bestPayload == null || bytesInRes > bestPayload.size)) {
                bestPayload = bytes.copyOfRange(imageOffset, imageOffset + bytesInRes)
            }
        }
        return bestPayload
    }

    private fun readLeInt(src: ByteArray, pos: Int): Int =
        (src[pos].toInt() and 0xFF) or
            ((src[pos + 1].toInt() and 0xFF) shl 8) or
            ((src[pos + 2].toInt() and 0xFF) shl 16) or
            ((src[pos + 3].toInt() and 0xFF) shl 24)

    private fun scaleDownBitmapIfNeeded(bitmap: Bitmap, maxEdgePx: Int?): Bitmap {
        val target = maxEdgePx?.takeIf { it > 0 } ?: return bitmap
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= target) return bitmap
        val ratio = target.toFloat() / maxSide.toFloat()
        val outW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val outH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return bitmap.scale(outW, outH, true)
    }

    private fun flattenAlphaIfNeeded(bitmap: Bitmap, flattenToWhite: Boolean): Bitmap {
        if (!flattenToWhite || !bitmap.hasAlpha()) return bitmap
        val out = createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return out
    }

    private fun writeFormattedToFile(
        bitmap: Bitmap,
        fmt: ImageOutputFormat,
        quality: Int,
        outFile: File,
        webpLossless: Boolean = false,
        preserveTransparency: Boolean = true
    ) {
        val soft = ensureSoftwareArgb8888(bitmap)
        val targetSupportsAlpha = fmt == ImageOutputFormat.PNG ||
            fmt == ImageOutputFormat.WEBP ||
            fmt == ImageOutputFormat.ICO
        val prepared = flattenAlphaIfNeeded(
            soft,
            flattenToWhite = !targetSupportsAlpha || !preserveTransparency
        )
        val effectiveQuality = if (
            fmt == ImageOutputFormat.WEBP && webpLossless && Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        ) {
            100
        } else {
            quality
        }
        try {
            when (fmt) {
                ImageOutputFormat.ICO -> writeIcoFile(prepared, outFile)
                ImageOutputFormat.BMP -> AtomicFileOperations.atomicWrite(outFile) { fos ->
                    val bos = BufferedOutputStream(fos)
                    writeBmpToStream(prepared, bos)
                    bos.flush()
                }
                else -> {
                    val compressFmt = resolveCompressFormat(fmt, webpLossless = webpLossless)
                    AtomicFileOperations.atomicWrite(outFile) { fos ->
                        val ok = prepared.compress(compressFmt, effectiveQuality, fos)
                        if (!ok) {
                            throw IllegalStateException("Failed to encode image as ${fmt.ext.uppercase()}")
                        }
                    }
                }
            }
        } finally {
            if (prepared !== soft && !prepared.isRecycled) prepared.recycle()
            if (soft !== bitmap && !soft.isRecycled) soft.recycle()
        }
    }

    private fun writeBmpToStream(bitmap: Bitmap, out: OutputStream) {
        val w = bitmap.width
        val h = bitmap.height
        val rowBytes = ((w * 3 + 3) / 4) * 4
        val imageSize = rowBytes * h
        val fileSize = 54 + imageSize
        val header = ByteArray(54)
        header[0] = 'B'.code.toByte()
        header[1] = 'M'.code.toByte()
        writeLeInt(header, 2, fileSize)
        writeLeInt(header, 10, 54)
        writeLeInt(header, 14, 40)
        writeLeInt(header, 18, w)
        writeLeInt(header, 22, h)
        header[26] = 1
        header[28] = 24
        writeLeInt(header, 34, imageSize)
        out.write(header)

        // Stream row-by-row using single-row buffers to avoid double IntArray(w*h)+ByteArray peak
        val rowPixels = IntArray(w)
        val rowBuf = ByteArray(rowBytes)
        for (y in h - 1 downTo 0) {
            bitmap.getPixels(rowPixels, 0, w, 0, y, w, 1)
            var offset = 0
            for (x in 0 until w) {
                val px = rowPixels[x]
                rowBuf[offset++] = (px and 0xFF).toByte()          // B
                rowBuf[offset++] = ((px ushr 8) and 0xFF).toByte()  // G
                rowBuf[offset++] = ((px ushr 16) and 0xFF).toByte() // R
            }
            while (offset < rowBytes) {
                rowBuf[offset++] = 0
            }
            out.write(rowBuf)
        }
    }

    @Suppress("unused")
    private fun encodeBmpBytes(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val rowBytes = ((w * 3 + 3) / 4) * 4
        val fileSize = 54 + rowBytes * h
        return ByteArrayOutputStream(fileSize).use { baos ->
            writeBmpToStream(bitmap, baos)
            baos.toByteArray()
        }
    }

    private fun writeLeInt(dst: ByteArray, pos: Int, v: Int) {
        dst[pos] = (v and 0xFF).toByte()
        dst[pos + 1] = ((v ushr 8) and 0xFF).toByte()
        dst[pos + 2] = ((v ushr 16) and 0xFF).toByte()
        dst[pos + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun resolveCompressFormat(
        fmt: ImageOutputFormat,
        webpLossless: Boolean = false
    ): Bitmap.CompressFormat = when (fmt) {
        ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
        ImageOutputFormat.JPG, ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ImageOutputFormat.WEBP -> resolveWebpCompressFormat(lossless = webpLossless)
        ImageOutputFormat.ICO, ImageOutputFormat.BMP -> Bitmap.CompressFormat.PNG
    }

    private fun resolveLossyFormat(fmt: ImageOutputFormat): Bitmap.CompressFormat =
        if (fmt == ImageOutputFormat.WEBP) resolveCompressFormat(ImageOutputFormat.WEBP)
        else Bitmap.CompressFormat.JPEG

    private fun fmtExt(fmt: Bitmap.CompressFormat): String = when (fmt) {
        Bitmap.CompressFormat.JPEG -> "jpg"
        Bitmap.CompressFormat.PNG -> "png"
        else -> "webp"
    }

    private fun encodeBitmap(bitmap: Bitmap, fmt: Bitmap.CompressFormat, quality: Int): ByteArray {
        val encBitmap = ensureSoftwareArgb8888(bitmap)
        return try {
            ByteArrayOutputStream().use { baos ->
                val ok = encBitmap.compress(fmt, quality, baos)
                if (!ok) {
                    throw IllegalStateException("Failed to compress image as ${fmtExt(fmt).uppercase()}")
                }
                baos.toByteArray()
            }
        } finally {
            if (encBitmap !== bitmap && !encBitmap.isRecycled) encBitmap.recycle()
        }
    }

    private fun createOutputImageFile(context: Context, base: String, ext: String): File {
        val outDir = ToolOutputs.directory(context)
        return uniquePhotoFile(outDir, "${base}_${System.currentTimeMillis() % 100000}.$ext")
    }

    private fun writeOutputImage(context: Context, base: String, ext: String, bytes: ByteArray): File {
        val outFile = createOutputImageFile(context, base, ext)
        AtomicFileOperations.atomicWriteBytes(outFile, bytes)
        ToolOutputs.record(context, outFile)
        return outFile
    }
}
