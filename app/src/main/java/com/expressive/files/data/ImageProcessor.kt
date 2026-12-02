package com.expressive.files.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class ImageOutputFormat(val ext: String) {
    PNG("png"),
    JPG("jpg"),
    WEBP("webp"),
    ICO("ico")
}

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
            } else {
                val compressFmt = when (outputFormat) {
                    ImageOutputFormat.PNG -> Bitmap.CompressFormat.PNG
                    ImageOutputFormat.JPG -> Bitmap.CompressFormat.JPEG
                    ImageOutputFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    ImageOutputFormat.ICO -> Bitmap.CompressFormat.PNG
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
}
