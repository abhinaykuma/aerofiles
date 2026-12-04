package com.expressive.files.platform

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri

/**
 * Pure FOSS-flavor scanner bridge with zero Google Play Services / GMS dependencies.
 * Images picked from device storage are combined cleanly into multi-page PDFs via PDFBox.
 */
object DocumentScanPlatform {

    fun createOcrRecognizer(): Any? = null

    suspend fun recognizeBitmap(recognizer: Any?, bitmap: Bitmap): OcrPageResult? = null

    fun startDocumentScan(
        activity: Activity,
        onIntentSender: (IntentSender) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        onFailure(UnsupportedOperationException("Use multi-image picker in FOSS build"))
    }

    fun parseScanResult(data: Intent?): Pair<List<Uri>, Uri?> = emptyList<Uri>() to null
}
