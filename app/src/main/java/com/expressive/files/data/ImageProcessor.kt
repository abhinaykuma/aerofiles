package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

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
            val original = BitmapFactory.decodeFile(srcFile.absolutePath)
                ?: throw IllegalStateException("Unable to decode image")

            var working = original
            if (squareCrop) {
                val side = minOf(working.width, working.height)
                val x = (working.width - side) / 2
                val y = (working.height - side) / 2
                working = Bitmap.createBitmap(working, x, y, side, side)
            }

            if (maxDimension > 0 && (working.width > maxDimension || working.height > maxDimension)) {
                val scale = maxDimension.toFloat() / maxOf(working.width, working.height).toFloat()
                val targetW = (working.width * scale).toInt().coerceAtLeast(1)
                val targetH = (working.height * scale).toInt().coerceAtLeast(1)
                working = Bitmap.createScaledBitmap(working, targetW, targetH, true)
            } else if (watermarkText.isNotBlank() && working == original) {
                working = original.copy(Bitmap.Config.ARGB_8888, true)
            }

            if (watermarkText.isNotBlank()) {
                val mutable = if (working.isMutable) working else working.copy(Bitmap.Config.ARGB_8888, true)
                val canvas = Canvas(mutable)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(190, 255, 255, 255)
                    textSize = (mutable.width * 0.045f).coerceIn(24f, 96f)
                    setShadowLayer(6f, 2f, 2f, Color.argb(160, 0, 0, 0))
                }
                val padding = mutable.width * 0.04f
                canvas.drawText(watermarkText, padding, mutable.height - padding, paint)
                working = mutable
            }

            val outName = "${srcFile.nameWithoutExtension}_edited.${outputFormat.ext}"
            val outFile = File(srcFile.parentFile, outName)

            if (outputFormat == ImageOutputFormat.ICO) {
                writeIcoFile(working, outFile)
            } else if (outputFormat == ImageOutputFormat.BMP) {
                FileOutputStream(outFile).use { fos -> fos.write(encodeBmpBytes(working)) }
            } else {
                val compressFmt = when (outputFormat) {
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
                FileOutputStream(outFile).use { fos ->
                    working.compress(compressFmt, 92, fos)
                }
            }
            outFile
        }
    }

    private fun writeIcoFile(bitmap: Bitmap, outFile: File) {
        val iconBmp = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
        val pngBytes = ByteArrayOutputStream().use { baos ->
            iconBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            baos.toByteArray()
        }
        FileOutputStream(outFile).use { fos ->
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
                if (!src.exists()) return@forEachIndexed
                val ext = src.extension.let { if (it.isBlank()) "" else ".$it" }
                val dest = File(src.parentFile, "${cleanPrefix}_${startIndex + idx}$ext")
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
                val (bytes, name) = readSourceBytesAndName(context, sourceUriOrPath)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ImageSourceInfo(
                    sourceUriOrPath = sourceUriOrPath,
                    displayName = name,
                    width = opts.outWidth.coerceAtLeast(1),
                    height = opts.outHeight.coerceAtLeast(1),
                    sizeBytes = bytes.size.toLong()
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
            val (rawBytes, baseName) = readSourceBytesAndName(context, sourceUriOrPath)
            val originalBytes = rawBytes.size.toLong()
            val targetBytes = (targetKb.coerceAtLeast(5)) * 1024L
            var working = decodeOrientedBitmap(rawBytes)
                ?: throw IllegalStateException("Unable to decode image")

            val fmt = resolveLossyFormat(outputFormat)
            var bestBytes: ByteArray? = null
            var attempts = 0
            while (attempts < 8) {
                var low = 12
                var high = 96
                var localBest: ByteArray? = null
                while (low <= high) {
                    val mid = (low + high) / 2
                    val encoded = encodeBitmap(working, fmt, mid)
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
                val minAt10 = encodeBitmap(working, fmt, 10)
                bestBytes = minAt10
                if (minAt10.size <= targetBytes || working.width <= 120 || working.height <= 120) {
                    break
                }
                val nextW = (working.width * 0.80f).toInt().coerceAtLeast(96)
                val nextH = (working.height * 0.80f).toInt().coerceAtLeast(96)
                val scaled = Bitmap.createScaledBitmap(working, nextW, nextH, true)
                if (scaled != working) working.recycle()
                working = scaled
                attempts++
            }

            val finalBytes = bestBytes ?: encodeBitmap(working, fmt, 80)
            val chosenExt = if (outputFormat == ImageOutputFormat.JPEG) "jpeg" else fmtExt(fmt)
            val outFile = writeOutputImage(context, "${baseName}_${targetKb}kb", chosenExt, finalBytes)
            CompressedImageResult(
                outputFile = outFile,
                originalBytes = originalBytes,
                outputBytes = outFile.length(),
                width = working.width,
                height = working.height
            )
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
            val (rawBytes, baseName) = readSourceBytesAndName(context, sourceUriOrPath)
            val originalBytes = rawBytes.size.toLong()
            val original = decodeOrientedBitmap(rawBytes)
                ?: throw IllegalStateException("Unable to decode image")
            val factor = (scalePercent.coerceIn(10, 100) / 100f)
            val targetW = (original.width * factor).toInt().coerceAtLeast(16)
            val targetH = (original.height * factor).toInt().coerceAtLeast(16)
            val scaled = if (targetW == original.width && targetH == original.height) {
                original
            } else {
                Bitmap.createScaledBitmap(original, targetW, targetH, true).also { original.recycle() }
            }
            val encoded = encodeForFormat(scaled, outputFormat, quality.coerceIn(10, 100))
            val outFile = writeOutputImage(context, "${baseName}_${scalePercent}pct", outputFormat.ext, encoded)
            CompressedImageResult(
                outputFile = outFile,
                originalBytes = originalBytes,
                outputBytes = outFile.length(),
                width = scaled.width,
                height = scaled.height
            )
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
            val (rawBytes, baseName) = readSourceBytesAndName(context, sourceUriOrPath)
            val originalBytes = rawBytes.size.toLong()
            val original = decodeOrientedBitmap(rawBytes)
                ?: throw IllegalStateException("Unable to decode image")
            val safeW = targetWidth.coerceIn(16, 8192)
            val safeH = targetHeight.coerceIn(16, 8192)
            val resized = Bitmap.createScaledBitmap(original, safeW, safeH, true)
            if (resized != original) original.recycle()
            val encoded = encodeForFormat(resized, outputFormat, quality.coerceIn(10, 100))
            val outFile = writeOutputImage(context, "${baseName}_${safeW}x${safeH}", outputFormat.ext, encoded)
            CompressedImageResult(
                outputFile = outFile,
                originalBytes = originalBytes,
                outputBytes = outFile.length(),
                width = safeW,
                height = safeH
            )
        }
    }

    suspend fun convertPhotoFormat(
        context: Context,
        sourceUriOrPath: String,
        outputFormat: ImageOutputFormat,
        quality: Int = 94
    ): Result<CompressedImageResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (rawBytes, baseName) = readSourceBytesAndName(context, sourceUriOrPath)
            val originalBytes = rawBytes.size.toLong()
            val original = decodeOrientedBitmap(rawBytes)
                ?: throw IllegalStateException("Unable to decode image")
            val encoded = encodeForFormat(original, outputFormat, quality.coerceIn(15, 100))
            val outFile = writeOutputImage(context, "${baseName}_converted", outputFormat.ext, encoded)
            val w = original.width
            val h = original.height
            original.recycle()
            CompressedImageResult(
                outputFile = outFile,
                originalBytes = originalBytes,
                outputBytes = outFile.length(),
                width = w,
                height = h
            )
        }
    }

    private fun readSourceBytesAndName(context: Context, sourceUriOrPath: String): Pair<ByteArray, String> {
        return if (sourceUriOrPath.startsWith("content://")) {
            val uri = Uri.parse(sourceUriOrPath)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Cannot read selected image")
            val rawName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "image"
            bytes to rawName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "image" }
        } else {
            val f = File(sourceUriOrPath)
            if (!f.exists()) throw IllegalStateException("Image file not found")
            f.readBytes() to f.nameWithoutExtension
        }
    }

    private fun decodeOrientedBitmap(rawBytes: ByteArray): Bitmap? {
        val base = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val orientation = runCatching {
            ExifInterface(rawBytes.inputStream()).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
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
        if (rotated != base) base.recycle()
        return rotated
    }

    private fun encodeForFormat(bitmap: Bitmap, fmt: ImageOutputFormat, quality: Int): ByteArray = when (fmt) {
        ImageOutputFormat.BMP -> encodeBmpBytes(bitmap)
        ImageOutputFormat.ICO -> encodeIcoBytes(bitmap)
        else -> encodeBitmap(bitmap, resolveCompressFormat(fmt), quality)
    }

    private fun encodeIcoBytes(bitmap: Bitmap): ByteArray {
        val iconBmp = Bitmap.createScaledBitmap(bitmap, 256, 256, true)
        val pngBytes = encodeBitmap(iconBmp, Bitmap.CompressFormat.PNG, 100)
        if (iconBmp != bitmap) iconBmp.recycle()
        return ByteArrayOutputStream().use { fos ->
            val header = ByteArray(22)
            header[2] = 1
            header[4] = 1
            header[6] = 0
            header[7] = 0
            header[10] = 1
            header[12] = 32
            val size = pngBytes.size
            header[14] = (size and 0xFF).toByte()
            header[15] = ((size shr 8) and 0xFF).toByte()
            header[16] = ((size shr 16) and 0xFF).toByte()
            header[17] = ((size shr 24) and 0xFF).toByte()
            header[18] = 22
            fos.write(header)
            fos.write(pngBytes)
            fos.toByteArray()
        }
    }

    private fun encodeBmpBytes(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val rowBytes = ((w * 3 + 3) / 4) * 4
        val imageSize = rowBytes * h
        val fileSize = 54 + imageSize
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = ByteArray(fileSize)
        out[0] = 'B'.code.toByte()
        out[1] = 'M'.code.toByte()
        writeLeInt(out, 2, fileSize)
        writeLeInt(out, 10, 54)
        writeLeInt(out, 14, 40)
        writeLeInt(out, 18, w)
        writeLeInt(out, 22, h)
        out[26] = 1
        out[28] = 24
        writeLeInt(out, 34, imageSize)
        var offset = 54
        for (y in h - 1 downTo 0) {
            val rowStart = y * w
            for (x in 0 until w) {
                val px = pixels[rowStart + x]
                out[offset++] = (px and 0xFF).toByte()         // B
                out[offset++] = ((px ushr 8) and 0xFF).toByte() // G
                out[offset++] = ((px ushr 16) and 0xFF).toByte()// R
            }
            val pad = rowBytes - w * 3
            repeat(pad) { out[offset++] = 0 }
        }
        return out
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

    private fun writeOutputImage(context: Context, base: String, ext: String, bytes: ByteArray): File {
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val outDir = File(pictures, "AeroFiles").apply { mkdirs() }
        val outFile = File(outDir, "${base}_${System.currentTimeMillis() % 100000}.$ext")
        FileOutputStream(outFile).use { it.write(bytes) }
        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
        return outFile
    }
}
