package com.expressive.files.platform

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Full-flavor scanner & OCR bridge powered by ML Kit Play Services.
 */
object DocumentScanPlatform {

    fun createOcrRecognizer(): Any =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognizeBitmap(recognizer: Any?, bitmap: Bitmap): OcrPageResult? {
        val client = (recognizer as? TextRecognizer) ?: return null
        val text: Text = suspendCancellableCoroutine { cont ->
            val img = InputImage.fromBitmap(bitmap, 0)
            client.process(img)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
        val lines = buildList {
            text.textBlocks.forEach { block ->
                block.lines.forEach { line ->
                    val box = line.boundingBox
                    val value = line.text
                    if (value.isNotBlank() && box != null) {
                        add(OcrLineBox(value, box.left, box.top, box.right, box.bottom))
                    }
                }
            }
        }
        return OcrPageResult(fullText = text.text.trim(), lines = lines)
    }

    fun startDocumentScan(
        activity: Activity,
        onIntentSender: (IntentSender) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(20)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG
            )
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(activity)
            .addOnSuccessListener { intentSender -> onIntentSender(intentSender) }
            .addOnFailureListener { err -> onFailure(err) }
    }

    fun parseScanResult(data: Intent?): Pair<List<Uri>, Uri?> {
        val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(data)
        val pages = scanResult?.pages?.mapNotNull { it.imageUri }.orEmpty()
        val pdfUri = scanResult?.pdf?.uri
        return pages to pdfUri
    }
}
