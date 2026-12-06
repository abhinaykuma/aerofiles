package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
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

/**
 * Real Image Processing pipeline:
 * - EXIF/GPS metadata stripping via AndroidX ExifInterface
 * - Resize & center-crop
 * - Format conversion (PNG / JPG / WEBP / ICO)
 * - Text watermark overlay
 * - Batch pattern renaming
 */
object ImageProcessor {

    suspend fun stripExifMetadata(filePath: String): Result<Unit> = withContext(Dispatchers.IO) {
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
        }
    }

    suspend fun processAndSave(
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
                    val scaled = Bitmap.createScaledBitmap(cur, targetW, targetH, true)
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
                val parentDir = srcFile.parentFile?.takeIf { it.exists() && it.canWrite() }
                    ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AeroFiles").apply { mkdirs() }
                val outFile = File(parentDir, outName)

                writeFormattedToFile(cur, outputFormat, 92, outFile)
                outFile
            } finally {
                if (!working.isRecycled) working.recycle()
            }
        }
    }

    private fun writeIcoFile(bitmap: Bitmap, outFile: File) {
        val iconBmp = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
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
        filePaths: List<String>,
        patternPrefix: String,
        startIndex: Int = 1
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPrefix = patternPrefix.trim().ifBlank { "Item" }
            var renamed = 0
            filePaths.forEachIndexed { idx, path ->
                val src = File(path)
                val parent = src.parentFile ?: return@forEachIndexed
                if (!src.exists()) return@forEachIndexed
                val ext = src.extension.let { if (it.isBlank()) "" else ".$it" }
                val dest = File(parent, "${cleanPrefix}_${startIndex + idx}$ext")
                if (!dest.exists() && src.renameTo(dest)) {
                    renamed++
                }
            }
            renamed
        }
    }

    suspend fun inspectImageSource(context: Context, sourceUriOrPath: String): Result<ImageSourceInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (sizeBytes, name) = getSourceSizeAndName(context, sourceUriOrPath)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openSourceStream(context, sourceUriOrPath)?.use { ins ->
                    BitmapFactory.decodeStream(ins, null, opts)
                } ?: throw IllegalStateException("Cannot read selected image")
                ImageSourceInfo(
                    sourceUriOrPath = sourceUriOrPath,
                    displayName = name,
                    width = opts.outWidth.coerceAtLeast(1),
                    height = opts.outHeight.coerceAtLeast(1),
                    sizeBytes = sizeBytes
                )
            }
        }

    suspend fun compressToTargetKb(
        context: Context,
        sourceUriOrPath: String,
        targetKb: Int,
        outputFormat: ImageOutputFormat = ImageOutputFormat.JPG
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (originalBytes, baseName) = getSourceSizeAndName(context, sourceUriOrPath)
            val targetBytes = (targetKb.coerceAtLeast(5)) * 1024L
            var working: Bitmap = decodeOrientedBitmapFromSource(context, sourceUriOrPath)
                ?: throw IllegalStateException("Unable to decode image")

            try {
                var cur = working
                val fmt = resolveLossyFormat(outputFormat)
                var bestBytes: ByteArray? = null
                var attempts = 0
                while (attempts < 8) {
                    var low = 12
                    var high = 96
                    var localBest: ByteArray? = null
                    while (low <= high) {
                        val mid = (low + high) / 2
                        val encoded = encodeBitmap(cur, fmt, mid)
                        if (encoded.size <= targetBytes) {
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
                    if (minAt10.size <= targetBytes || cur.width <= 120 || cur.height <= 120) {
                        break
                    }
                    val nextW = (cur.width * 0.80f).toInt().coerceAtLeast(96)
                    val nextH = (cur.height * 0.80f).toInt().coerceAtLeast(96)
                    val scaled = Bitmap.createScaledBitmap(cur, nextW, nextH, true)
                    if (scaled !== cur) cur.recycle()
                    cur = scaled
                    working = cur
                    attempts++
                }

                val finalBytes = bestBytes ?: encodeBitmap(cur, fmt, 80)
                val chosenExt = if (outputFormat == ImageOutputFormat.JPEG) "jpeg" else fmtExt(fmt)
                val outFile = writeOutputImage(context, "${baseName}_${targetKb}kb", chosenExt, finalBytes)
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
            val (originalBytes, baseName) = getSourceSizeAndName(context, sourceUriOrPath)
            val original = decodeOrientedBitmapFromSource(context, sourceUriOrPath)
                ?: throw IllegalStateException("Unable to decode image")
            var scaled: Bitmap? = null
            try {
                val factor = (scalePercent.coerceIn(10, 100) / 100f)
                val targetW = (original.width * factor).toInt().coerceAtLeast(16)
                val targetH = (original.height * factor).toInt().coerceAtLeast(16)
                scaled = if (targetW == original.width && targetH == original.height) {
                    original
                } else {
                    Bitmap.createScaledBitmap(original, targetW, targetH, true).also {
                        if (!original.isRecycled) original.recycle()
                    }
                }
                val outFile = createOutputImageFile("${baseName}_${scalePercent}pct", outputFormat.ext)
                writeFormattedToFile(scaled, outputFormat, quality.coerceIn(10, 100), outFile)
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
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
            val (originalBytes, baseName) = getSourceSizeAndName(context, sourceUriOrPath)
            val original = decodeOrientedBitmapFromSource(context, sourceUriOrPath)
                ?: throw IllegalStateException("Unable to decode image")
            var resized: Bitmap? = null
            try {
                val safeW = targetWidth.coerceIn(16, 8192)
                val safeH = targetHeight.coerceIn(16, 8192)
                resized = Bitmap.createScaledBitmap(original, safeW, safeH, true)
                if (resized !== original && !original.isRecycled) original.recycle()
                val outFile = createOutputImageFile("${baseName}_${safeW}x${safeH}", outputFormat.ext)
                writeFormattedToFile(resized, outputFormat, quality.coerceIn(10, 100), outFile)
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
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
        }
    }

    suspend fun convertPhotoFormat(
        context: Context,
        sourceUriOrPath: String,
        outputFormat: ImageOutputFormat,
        quality: Int = 94
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (originalBytes, baseName) = getSourceSizeAndName(context, sourceUriOrPath)
            val original = decodeOrientedBitmapFromSource(context, sourceUriOrPath)
                ?: throw IllegalStateException("Unable to decode image")
            try {
                val outFile = createOutputImageFile("${baseName}_converted", outputFormat.ext)
                writeFormattedToFile(original, outputFormat, quality.coerceIn(15, 100), outFile)
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                CompressedImageResult(
                    outputFile = outFile,
                    originalBytes = originalBytes,
                    outputBytes = outFile.length(),
                    width = original.width,
                    height = original.height
                )
            } finally {
                if (!original.isRecycled) original.recycle()
            }
        }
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
            val (_, baseName) = getSourceSizeAndName(context, sourcePathOrUri)
            var working: Bitmap = decodeOrientedBitmapFromSource(context, sourcePathOrUri, maxEdge = 3200)
                ?: throw IllegalStateException("Unable to decode image")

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
                    val outBmp = Bitmap.createBitmap(cur.width, cur.height, Bitmap.Config.ARGB_8888)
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

                val srcFile = if (!sourcePathOrUri.startsWith("content://")) File(sourcePathOrUri) else null
                val outFile = if (overwriteOriginal && srcFile != null && srcFile.exists() && srcFile.canWrite()) {
                    writeFormattedToFile(cur, outputFormat, 94, srcFile)
                    MediaScannerConnection.scanFile(context, arrayOf(srcFile.absolutePath), null, null)
                    srcFile
                } else {
                    val parentDir = srcFile?.parentFile?.takeIf { it.exists() && it.canWrite() }
                        ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AeroFiles").apply { mkdirs() }
                    val candidate = uniquePhotoFile(parentDir, "${baseName}_edited.${outputFormat.ext}")
                    writeFormattedToFile(cur, outputFormat, 94, candidate)
                    MediaScannerConnection.scanFile(context, arrayOf(candidate.absolutePath), null, null)
                    candidate
                }
                outFile
            } finally {
                if (!working.isRecycled) working.recycle()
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

    private fun openSourceStream(context: Context, sourceUriOrPath: String): InputStream? {
        return if (sourceUriOrPath.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(sourceUriOrPath))
        } else {
            val f = File(sourceUriOrPath)
            if (f.exists() && f.canRead()) FileInputStream(f) else null
        }
    }

    private fun getSourceSizeAndName(context: Context, sourceUriOrPath: String): Pair<Long, String> {
        return if (sourceUriOrPath.startsWith("content://")) {
            val uri = Uri.parse(sourceUriOrPath)
            var displayName: String? = null
            var sizeBytes = -1L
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
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
            if (sizeBytes < 0L) {
                sizeBytes = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
            }
            if (sizeBytes < 0L) {
                sizeBytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val r = ins.read(buf)
                            if (r <= 0) break
                            total += r
                        }
                        total
                    } ?: 0L
                }.getOrDefault(0L)
            }
            val rawName = (displayName ?: uri.lastPathSegment?.substringAfterLast('/'))
                ?.substringBeforeLast('.') ?: "image"
            sizeBytes.coerceAtLeast(0L) to rawName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "image" }
        } else {
            val f = File(sourceUriOrPath)
            if (!f.exists()) throw IllegalStateException("Image file not found")
            f.length() to f.nameWithoutExtension
        }
    }

    private fun decodeOrientedBitmapFromSource(
        context: Context,
        sourceUriOrPath: String,
        maxEdge: Int = 3072
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openSourceStream(context, sourceUriOrPath)?.use { ins ->
            BitmapFactory.decodeStream(ins, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > maxEdge) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val base = openSourceStream(context, sourceUriOrPath)?.use { ins ->
            BitmapFactory.decodeStream(ins, null, opts)
        } ?: return null

        val orientation = runCatching {
            openSourceStream(context, sourceUriOrPath)?.use { ins ->
                ExifInterface(ins).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return base
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
        if (rotated !== base && !base.isRecycled) base.recycle()
        return rotated
    }

    private fun writeFormattedToFile(
        bitmap: Bitmap,
        fmt: ImageOutputFormat,
        quality: Int,
        outFile: File
    ) {
        when (fmt) {
            ImageOutputFormat.ICO -> writeIcoFile(bitmap, outFile)
            ImageOutputFormat.BMP -> AtomicFileOperations.atomicWrite(outFile) { fos ->
                val bos = BufferedOutputStream(fos)
                writeBmpToStream(bitmap, bos)
                bos.flush()
            }
            else -> {
                val compressFmt = resolveCompressFormat(fmt)
                AtomicFileOperations.atomicWrite(outFile) { fos ->
                    bitmap.compress(compressFmt, quality, fos)
                }
            }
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

    private fun resolveCompressFormat(fmt: ImageOutputFormat): Bitmap.CompressFormat = when (fmt) {
        ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
        ImageOutputFormat.JPG, ImageOutputFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ImageOutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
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
        return ByteArrayOutputStream().use { baos ->
            bitmap.compress(fmt, quality, baos)
            baos.toByteArray()
        }
    }

    private fun createOutputImageFile(base: String, ext: String): File {
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val outDir = File(pictures, "AeroFiles").apply { mkdirs() }
        return uniquePhotoFile(outDir, "${base}_${System.currentTimeMillis() % 100000}.$ext")
    }

    private fun writeOutputImage(context: Context, base: String, ext: String, bytes: ByteArray): File {
        val outFile = createOutputImageFile(base, ext)
        AtomicFileOperations.atomicWriteBytes(outFile, bytes)
        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
        return outFile
    }
}
