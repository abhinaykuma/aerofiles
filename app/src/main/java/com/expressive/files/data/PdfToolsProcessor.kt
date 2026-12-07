package com.expressive.files.data

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.webkit.MimeTypeMap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.exifinterface.media.ExifInterface
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlin.coroutines.resume

/**
 * Split mode for [PdfToolsProcessor.splitPdf].
 */
sealed interface PdfSplitMode {
    /** Splits the PDF into chunks of [n] pages each (must be >= 1). */
    data class EveryNPages(val n: Int) : PdfSplitMode

    /** Extracts a single 1-based inclusive page range [[startPage], [endPage]]. */
    data class Range(val startPage: Int, val endPage: Int) : PdfSplitMode

    /** Extracts every page into its own single-page PDF file. */
    data object AllSinglePages : PdfSplitMode
}

internal data class PagePlacement(
    val pageWidth: Float,
    val pageHeight: Float,
    val dx: Float,
    val dy: Float,
    val drawWidth: Float,
    val drawHeight: Float
)

internal data class ResolvedDocSource(
    val file: File,
    val displayName: String,
    val ext: String,
    val isTemp: Boolean
)

/**
 * Pure on-device PDF utility engine (works identically on both `full` and `foss` flavors with zero GMS/MLKit):
 * - Multi-image to PDF (EXIF-aware, downsampled, aspect-fit, zero OOM)
 * - HTML / `.html` / `.htm` to PDF (Android WebView with safe StaticLayout fallback)
 * - Split PDF (EveryNPages, 1-based Range, AllSinglePages)
 * - Merge 2+ ordered PDFs (PDFMergerUtility + setupTempFileOnly)
 * - Print PDF (Android PrintManager + leak-free streaming PrintDocumentAdapter)
 */
object PdfToolsProcessor {

    private const val PASSWORD_PROTECTED_MSG = "PDF is password protected — unlock it first"
    private const val A4_WIDTH_PT = 595f
    private const val A4_HEIGHT_PT = 842f

    @Volatile
    private var pdfBoxReady = false

    private fun ensurePdfBox(context: Context) {
        if (!pdfBoxReady) {
            synchronized(this) {
                if (!pdfBoxReady) {
                    runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
                    pdfBoxReady = true
                }
            }
        }
    }

    /**
     * Combines one or more image URIs into a single aspect-preserving PDF in `Documents/AeroFiles`.
     * Decodes, EXIF-rotates, writes, and recycles one image at a time to prevent OOM.
     */
    suspend fun imagesToPdf(
        context: Context,
        sourceUris: List<Uri>,
        outputName: String = "Images_PDF",
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (sourceUris.isEmpty()) {
                throw IllegalArgumentException("Select at least one image")
            }
            ensurePdfBox(context)
            val outFile = createUniqueOutputPdfFile(outputName, "Images_PDF")
            var addedPages = 0

            PDDocument().use { pdfDoc ->
                sourceUris.forEachIndexed { index, uri ->
                    val bmp = decodeDownsampledBitmapWithExif(context, uri, maxDim = 2048)
                    if (bmp != null) {
                        try {
                            drawAspectFitImagePage(
                                pdfDoc = pdfDoc,
                                bmp = bmp,
                                jpegQuality = 0.88f,
                                marginPt = 16f
                            )
                            addedPages++
                        } finally {
                            bmp.recycle()
                        }
                    }
                    onProgress((index + 1).toFloat() / sourceUris.size.toFloat())
                }

                if (addedPages == 0) {
                    throw IllegalStateException("No readable images could be decoded")
                }

                AtomicFileOperations.atomicWrite(outFile) { out -> pdfDoc.save(out) }
            }

            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
            outFile
        }
    }

    /**
     * Converts an `.html`/`.htm` URI or raw HTML string to a multi-page A4 PDF in `Documents/AeroFiles`.
     * Uses Android [WebView] when available and falls back cleanly to [Html.fromHtml] + paginated [StaticLayout].
     */
    suspend fun htmlToPdf(
        context: Context,
        sourceUri: Uri? = null,
        rawHtml: String? = null,
        outputName: String = "WebPage_PDF"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val (htmlContent, baseUrl) = resolveHtmlInput(context, sourceUri, rawHtml)
            if (htmlContent.isBlank()) {
                throw IllegalStateException("HTML content is empty")
            }

            val outFile = createUniqueOutputPdfFile(outputName, "WebPage_PDF")
            val renderedWithWebView = renderHtmlWithWebViewToPdf(
                context = context,
                html = htmlContent,
                baseUrl = baseUrl,
                outFile = outFile
            )
            if (!renderedWithWebView) {
                renderHtmlFallbackToPdf(html = htmlContent, outFile = outFile)
            }

            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
            outFile
        }
    }

    /**
     * Returns the total page count of a readable, unencrypted PDF URI.
     */
    suspend fun getPdfPageCount(
        context: Context,
        sourceUri: Uri
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBox(context)
            val resolved = resolveUriToReadableFile(context, sourceUri.toString(), "aeropdf_cnt_")
            try {
                try {
                    PDDocument.load(resolved.file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                        doc.numberOfPages
                    }
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException(PASSWORD_PROTECTED_MSG)
                }
            } finally {
                if (resolved.isTemp) resolved.file.delete()
            }
        }
    }

    /**
     * Splits a PDF into one or more PDFs inside `Documents/AeroFiles/<outputDirName>`.
     */
    suspend fun splitPdf(
        context: Context,
        sourceUri: Uri,
        mode: PdfSplitMode,
        outputDirName: String = "Split_PDF"
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBox(context)
            val resolved = resolveUriToReadableFile(context, sourceUri.toString(), "aeropdf_split_")
            val createdFiles = mutableListOf<File>()

            try {
                val baseName = sanitizeBaseName(resolved.displayName.substringBeforeLast('.'), "split")
                val safeDirName = sanitizeBaseName(outputDirName, "Split_PDF")
                val outDir = File(aeroFilesDir(), safeDirName).apply { mkdirs() }

                val srcDoc = try {
                    PDDocument.load(resolved.file, MemoryUsageSetting.setupTempFileOnly())
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException(PASSWORD_PROTECTED_MSG)
                }

                srcDoc.use { doc ->
                    val totalPages = doc.numberOfPages
                    if (totalPages <= 0) {
                        throw IllegalStateException("PDF contains no pages")
                    }

                    val ranges: List<IntRange> = when (mode) {
                        is PdfSplitMode.EveryNPages -> {
                            if (mode.n < 1) {
                                throw IllegalArgumentException("Pages per file must be at least 1")
                            }
                            (1..totalPages).chunked(mode.n).map { chunk -> chunk.first()..chunk.last() }
                        }
                        is PdfSplitMode.Range -> {
                            if (mode.startPage < 1 || mode.endPage > totalPages || mode.startPage > mode.endPage) {
                                throw IllegalArgumentException(
                                    "Invalid page range ${mode.startPage}–${mode.endPage} for $totalPages-page PDF"
                                )
                            }
                            listOf(mode.startPage..mode.endPage)
                        }
                        PdfSplitMode.AllSinglePages -> {
                            (1..totalPages).map { it..it }
                        }
                    }

                    ranges.forEachIndexed { idx, range ->
                        val start = range.first
                        val end = range.last
                        val suffix = if (start == end) "page_$start" else "part_${idx + 1}_p${start}-${end}"
                        val targetFile = uniqueFileInDir(outDir, "${baseName}_$suffix", "pdf")

                        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { chunkDoc ->
                            for (pageNum in start..end) {
                                chunkDoc.importPage(doc.getPage(pageNum - 1))
                            }
                            AtomicFileOperations.atomicWrite(targetFile) { out -> chunkDoc.save(out) }
                        }
                        createdFiles += targetFile
                    }
                }
            } finally {
                if (resolved.isTemp) resolved.file.delete()
            }

            if (createdFiles.isNotEmpty()) {
                MediaScannerConnection.scanFile(
                    context,
                    createdFiles.map { it.absolutePath }.toTypedArray(),
                    null,
                    null
                )
            }
            createdFiles.toList()
        }
    }

    /**
     * Merges two or more ordered PDF URIs into a single PDF in `Documents/AeroFiles`.
     */
    suspend fun mergePdfs(
        context: Context,
        sourceUris: List<Uri>,
        outputName: String = "Merged_PDF"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (sourceUris.size < 2) {
                throw IllegalArgumentException("Select at least 2 PDF files to merge")
            }
            ensurePdfBox(context)
            val resolvedSources = mutableListOf<ResolvedDocSource>()

            try {
                sourceUris.forEachIndexed { idx, uri ->
                    val res = resolveUriToReadableFile(context, uri.toString(), "aeropdf_m${idx}_")
                    resolvedSources += res
                    // Validate each input PDF up front so encrypted PDFs yield a clear error
                    try {
                        PDDocument.load(res.file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                            if (doc.numberOfPages <= 0) {
                                throw IllegalStateException("\"${res.displayName}\" has no pages")
                            }
                        }
                    } catch (_: InvalidPasswordException) {
                        throw IllegalStateException("$PASSWORD_PROTECTED_MSG (${res.displayName})")
                    }
                }

                val outFile = createUniqueOutputPdfFile(outputName, "Merged_PDF")
                val merger = PDFMergerUtility().apply {
                    resolvedSources.forEach { addSource(it.file) }
                }

                try {
                    AtomicFileOperations.atomicWrite(outFile) { out ->
                        merger.destinationStream = out
                        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                    }
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException(PASSWORD_PROTECTED_MSG)
                }

                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                outFile
            } finally {
                resolvedSources.forEach { if (it.isTemp) it.file.delete() }
            }
        }
    }

    /**
     * Launches the Android system Print dialog for [sourceUri] via [PrintManager] and a streaming
     * [PrintDocumentAdapter] that holds only `applicationContext` and cleans up its IO scope in `onFinish`.
     */
    suspend fun printPdf(
        activity: Activity,
        sourceUri: Uri,
        jobName: String = "AeroFiles Document"
    ): Result<Unit> = runCatching {
        val appContext = activity.applicationContext
        val readable = withContext(Dispatchers.IO) {
            runCatching {
                openUriInputStream(appContext, sourceUri)?.use { ins ->
                    val buf = ByteArray(5)
                    ins.read(buf) > 0
                } ?: false
            }.getOrDefault(false)
        }
        if (!readable) {
            throw IllegalStateException("Cannot read PDF file for printing")
        }

        val safeJobName = jobName.trim().ifBlank { "AeroFiles Document" }
        withContext(Dispatchers.Main) {
            if (activity.isFinishing || activity.isDestroyed) {
                throw IllegalStateException("Activity is no longer active")
            }
            val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: throw IllegalStateException("Print service is unavailable on this device")
            val adapter = StreamingPdfPrintAdapter(
                appContext = appContext,
                sourceUri = sourceUri,
                jobName = safeJobName
            )
            printManager.print(safeJobName, adapter, null)
        }
    }

    private class StreamingPdfPrintAdapter(
        private val appContext: Context,
        private val sourceUri: Uri,
        private val jobName: String
    ) : PrintDocumentAdapter() {

        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }

            ioScope.launch {
                val pageCount = detectPageCount(appContext, sourceUri)
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return@launch
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount)
                    .build()
                callback?.onLayoutFinished(info, true)
            }
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?
        ) {
            if (destination == null) {
                callback?.onWriteFailed("Invalid print destination")
                return
            }
            if (cancellationSignal?.isCanceled == true) {
                runCatching { destination.close() }
                callback?.onWriteCancelled()
                return
            }

            ioScope.launch {
                try {
                    val input = openUriInputStream(appContext, sourceUri)
                        ?: throw IllegalStateException("Cannot open PDF stream for printing")
                    input.use { ins ->
                        ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                if (cancellationSignal?.isCanceled == true) {
                                    callback?.onWriteCancelled()
                                    return@launch
                                }
                                val read = ins.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                            }
                            out.flush()
                        }
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (t: Throwable) {
                    runCatching { destination.close() }
                    callback?.onWriteFailed(t.message ?: "Failed to stream PDF to print spooler")
                }
            }
        }

        override fun onFinish() {
            ioScope.cancel()
        }

        private fun detectPageCount(context: Context, uri: Uri): Int {
            val fromPfd = runCatching {
                openUriFileDescriptor(context, uri)?.use { pfd ->
                    PdfRenderer(pfd).use { renderer -> renderer.pageCount }
                }
            }.getOrNull()
            if (fromPfd != null && fromPfd > 0) return fromPfd
            return PrintDocumentInfo.PAGE_COUNT_UNKNOWN
        }
    }

    private fun resolveHtmlInput(
        context: Context,
        sourceUri: Uri?,
        rawHtml: String?
    ): Pair<String, String?> {
        if (!rawHtml.isNullOrBlank()) {
            return rawHtml to null
        }
        if (sourceUri == null) {
            throw IllegalArgumentException("Provide an HTML file or HTML content")
        }
        val maxBytes = 8 * 1024 * 1024
        val bytes = openUriInputStream(context, sourceUri)?.use { ins ->
            val buf = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (total < maxBytes) {
                val n = ins.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        } ?: throw IllegalStateException("Cannot read HTML file")

        val rawUriPath = sourceUri.path
        val baseUrl = if (sourceUri.scheme == "file" && !rawUriPath.isNullOrBlank()) {
            File(rawUriPath).parentFile?.toURI()?.toString()
        } else {
            null
        }
        return String(bytes, Charsets.UTF_8) to baseUrl
    }

    private suspend fun renderHtmlWithWebViewToPdf(
        context: Context,
        html: String,
        baseUrl: String?,
        outFile: File
    ): Boolean {
        val renderWidthPx = 794
        val renderHeightPx = 1123
        val pdfWidthPt = A4_WIDTH_PT.toInt()
        val pdfHeightPt = A4_HEIGHT_PT.toInt()
        val marginPt = 16f
        val scale = (A4_WIDTH_PT - marginPt * 2f) / renderWidthPx.toFloat()

        val strippedPlain = Html.fromHtml(
            html.replace(Regex("(?is)<(style|script)\\b[^>]*>.*?</\\1>"), ""),
            Html.FROM_HTML_MODE_LEGACY
        ).toString().trim()

        val pdfDoc = PdfDocument()
        var pagesRendered = 0

        val webViewSucceeded = withContext(Dispatchers.Main) {
            var webView: WebView? = null
            try {
                webView = WebView(context.applicationContext).apply {
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.useWideViewPort = false
                    settings.loadWithOverviewMode = false
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    setBackgroundColor(Color.WHITE)
                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    measure(
                        View.MeasureSpec.makeMeasureSpec(renderWidthPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(renderHeightPx, View.MeasureSpec.EXACTLY)
                    )
                    layout(0, 0, renderWidthPx, renderHeightPx)
                }

                val activeWebView = webView
                val loaded = withTimeoutOrNull(8_000L) {
                    suspendCancellableCoroutine { cont ->
                        val resumed = AtomicBoolean(false)
                        fun finishLoad(ok: Boolean) {
                            if (resumed.compareAndSet(false, true) && cont.isActive) {
                                cont.resume(ok)
                            }
                        }

                        activeWebView.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                val target = view ?: run {
                                    finishLoad(false)
                                    return
                                }
                                target.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        target.postDelayed({ finishLoad(true) }, 140L)
                                    }
                                })
                            }
                        }
                        activeWebView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
                    }
                } ?: false

                if (!loaded) return@withContext false

                @Suppress("DEPRECATION")
                val contentHeightPx = (activeWebView.contentHeight * activeWebView.scale)
                    .toInt()
                    .coerceAtLeast(0)
                if (contentHeightPx <= 0) return@withContext false

                val totalLayoutH = contentHeightPx.coerceIn(renderHeightPx, renderHeightPx * 50)
                activeWebView.measure(
                    View.MeasureSpec.makeMeasureSpec(renderWidthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(totalLayoutH, View.MeasureSpec.EXACTLY)
                )
                activeWebView.layout(0, 0, renderWidthPx, totalLayoutH)

                // Verify offscreen WebView actually painted pixels (some headless/OEM ROMs skip offscreen draw)
                if (strippedPlain.isNotEmpty() && !hasNonWhiteContent(activeWebView, renderWidthPx, renderHeightPx)) {
                    return@withContext false
                }

                val pageCount = ((totalLayoutH + renderHeightPx - 1) / renderHeightPx).coerceIn(1, 50)
                for (p in 0 until pageCount) {
                    val sliceTop = p * renderHeightPx
                    val sliceBottom = minOf(totalLayoutH, (p + 1) * renderHeightPx)
                    val pageInfo = PdfDocument.PageInfo.Builder(pdfWidthPt, pdfHeightPt, p + 1).create()
                    val pdfPage = pdfDoc.startPage(pageInfo)
                    val canvas = pdfPage.canvas
                    canvas.drawColor(Color.WHITE)
                    canvas.save()
                    canvas.translate(marginPt, marginPt)
                    canvas.scale(scale, scale)
                    canvas.translate(0f, -sliceTop.toFloat())
                    canvas.clipRect(0, sliceTop, renderWidthPx, sliceBottom)
                    activeWebView.draw(canvas)
                    canvas.restore()
                    pdfDoc.finishPage(pdfPage)
                    pagesRendered++
                }
                pagesRendered > 0
            } catch (_: Throwable) {
                false
            } finally {
                webView?.let { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.clearHistory()
                        wv.removeAllViews()
                        wv.destroy()
                    }
                }
            }
        }

        return try {
            if (webViewSucceeded && pagesRendered > 0) {
                AtomicFileOperations.atomicWrite(outFile) { fos -> pdfDoc.writeTo(fos) }
                true
            } else {
                false
            }
        } finally {
            pdfDoc.close()
        }
    }

    private fun hasNonWhiteContent(webView: WebView, widthPx: Int, heightPx: Int): Boolean {
        val probeW = (widthPx / 4).coerceAtLeast(64)
        val probeH = (heightPx / 4).coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(probeW, probeH, Bitmap.Config.ARGB_8888)
        return try {
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            c.scale(probeW.toFloat() / widthPx.toFloat(), probeH.toFloat() / heightPx.toFloat())
            webView.scrollTo(0, 0)
            webView.draw(c)
            val pixels = IntArray(probeW * probeH)
            bmp.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
            pixels.any { (it and 0x00FFFFFF) != 0x00FFFFFF }
        } catch (_: Throwable) {
            false
        } finally {
            bmp.recycle()
        }
    }

    private fun renderHtmlFallbackToPdf(html: String, outFile: File) {
        val cleanedHtml = html
            .replace(Regex("(?is)<(style|script)\\b[^>]*>.*?</\\1>"), "")
        val spanned = Html.fromHtml(cleanedHtml, Html.FROM_HTML_MODE_LEGACY)

        val pageWidth = A4_WIDTH_PT.toInt()
        val pageHeight = A4_HEIGHT_PT.toInt()
        val margin = 40f
        val contentWidth = (pageWidth - margin * 2).toInt()
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D222B")
            textSize = 11.5f
        }

        val layout = StaticLayout.Builder.obtain(spanned, 0, spanned.length, paint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.18f)
            .build()

        val doc = PdfDocument()
        try {
            var lineIdx = 0
            var pageNum = 1
            if (layout.lineCount == 0) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
                page.canvas.drawColor(Color.WHITE)
                doc.finishPage(page)
            } else {
                while (lineIdx < layout.lineCount) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum++).create())
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    val startTop = layout.getLineTop(lineIdx)
                    val maxBottom = startTop + (pageHeight - margin * 2f)
                    var endLine = lineIdx
                    while (endLine < layout.lineCount) {
                        val lineBottom = layout.getLineBottom(endLine)
                        if (lineBottom > maxBottom && endLine > lineIdx) break
                        endLine++
                    }
                    val sliceHeight = (layout.getLineBottom(endLine - 1) - startTop).toFloat()
                    canvas.save()
                    canvas.translate(margin, margin - startTop)
                    canvas.clipRect(0f, startTop.toFloat(), contentWidth.toFloat(), startTop + sliceHeight)
                    layout.draw(canvas)
                    canvas.restore()
                    doc.finishPage(page)
                    lineIdx = endLine
                }
            }
            AtomicFileOperations.atomicWrite(outFile) { fos -> doc.writeTo(fos) }
        } finally {
            doc.close()
        }
    }

    internal fun drawAspectFitImagePage(
        pdfDoc: PDDocument,
        bmp: Bitmap,
        jpegQuality: Float = 0.88f,
        marginPt: Float = 0f,
        extraDraw: ((PDPageContentStream, PagePlacement) -> Unit)? = null
    ): PagePlacement {
        val isLandscape = bmp.width > bmp.height
        val pageW = if (isLandscape) A4_HEIGHT_PT else A4_WIDTH_PT
        val pageH = if (isLandscape) A4_WIDTH_PT else A4_HEIGHT_PT
        val availW = (pageW - marginPt * 2f).coerceAtLeast(1f)
        val availH = (pageH - marginPt * 2f).coerceAtLeast(1f)
        val scale = minOf(availW / bmp.width.coerceAtLeast(1), availH / bmp.height.coerceAtLeast(1))
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val dx = (pageW - drawW) / 2f
        val dy = (pageH - drawH) / 2f

        val placement = PagePlacement(pageW, pageH, dx, dy, drawW, drawH)
        val page = PDPage(PDRectangle(pageW, pageH))
        pdfDoc.addPage(page)

        val pdImage = JPEGFactory.createFromImage(pdfDoc, bmp, jpegQuality)
        PDPageContentStream(pdfDoc, page).use { cs ->
            cs.drawImage(pdImage, dx, dy, drawW, drawH)
            extraDraw?.invoke(cs, placement)
        }
        return placement
    }

    internal fun decodeDownsampledBitmapWithExif(
        context: Context,
        uri: Uri,
        maxDim: Int = 2048
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriInputStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }

        val orientation = runCatching {
            openUriInputStream(context, uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBmp = openUriInputStream(context, uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        return applyExifOrientation(rawBmp, orientation)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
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

    internal fun resolveUriToReadableFile(
        context: Context,
        sourceUriOrPath: String,
        tempPrefix: String = "aerodocs_"
    ): ResolvedDocSource {
        if (!sourceUriOrPath.startsWith("content://") && !sourceUriOrPath.startsWith("file://")) {
            val f = File(sourceUriOrPath)
            if (!f.exists()) throw IllegalStateException("Selected document file not found")
            return ResolvedDocSource(f, f.name, f.extension.lowercase(), false)
        }

        val uri = Uri.parse(sourceUriOrPath)
        val uriFilePath = uri.path
        if (uri.scheme == "file" && !uriFilePath.isNullOrBlank()) {
            val f = File(uriFilePath)
            if (!f.exists()) throw IllegalStateException("Selected document file not found")
            return ResolvedDocSource(f, f.name, f.extension.lowercase(), false)
        }

        var queriedName: String? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) queriedName = c.getString(0)
            }
        }

        val rawName = queriedName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        var ext = rawName?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.isNotBlank() && it != rawName.lowercase() }
            ?: ""

        if (ext.isBlank()) {
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            ext = extensionFromMime(mime).orEmpty()
        }

        val tempFile = File.createTempFile(tempPrefix, if (ext.isNotBlank()) ".$ext" else ".tmp", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Cannot read selected document")

            if (ext.isBlank()) {
                ext = detectExtensionFromMagic(tempFile)
            }

            val finalName = when {
                rawName != null && rawName.contains('.') -> rawName
                rawName != null && ext.isNotBlank() -> "$rawName.$ext"
                rawName != null -> rawName
                ext.isNotBlank() -> "document.$ext"
                else -> "document"
            }

            return ResolvedDocSource(tempFile, finalName, ext, true)
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun extensionFromMime(mimeType: String?): String? {
        if (mimeType.isNullOrBlank()) return null
        return when (mimeType.lowercase()) {
            "application/pdf" -> "pdf"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/msword" -> "doc"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "application/vnd.ms-powerpoint" -> "ppt"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.ms-excel" -> "xls"
            "text/csv", "text/comma-separated-values" -> "csv"
            "text/html", "application/xhtml+xml" -> "html"
            "text/plain" -> "txt"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.lowercase()
        }
    }

    private fun detectExtensionFromMagic(file: File): String {
        val header = ByteArray(64)
        val read = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (read <= 0) return "txt"

        if (read >= 4 && header[0] == '%'.code.toByte() && header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() && header[3] == 'F'.code.toByte()
        ) {
            return "pdf"
        }
        if (read >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) {
            val ooxml = runCatching {
                ZipFile(file).use { zip ->
                    when {
                        zip.getEntry("word/document.xml") != null -> "docx"
                        zip.getEntry("ppt/presentation.xml") != null -> "pptx"
                        zip.getEntry("xl/workbook.xml") != null -> "xlsx"
                        else -> "zip"
                    }
                }
            }.getOrNull()
            if (ooxml != null) return ooxml
        }
        if (read >= 4 &&
            header[0] == 0xD0.toByte() && header[1] == 0xCF.toByte() &&
            header[2] == 0x11.toByte() && header[3] == 0xE0.toByte()
        ) {
            return "doc"
        }
        val textHead = String(header, 0, read, Charsets.UTF_8).trimStart()
        if (textHead.startsWith("<!doctype html", true) || textHead.startsWith("<html", true)) {
            return "html"
        }
        return "txt"
    }

    private fun openUriInputStream(context: Context, uri: Uri): InputStream? = when (uri.scheme) {
        null, "" -> FileInputStream(File(uri.toString()))
        "file" -> uri.path?.let { FileInputStream(File(it)) }
        else -> context.contentResolver.openInputStream(uri)
    }

    private fun openUriFileDescriptor(context: Context, uri: Uri): ParcelFileDescriptor? = when (uri.scheme) {
        null, "" -> ParcelFileDescriptor.open(File(uri.toString()), ParcelFileDescriptor.MODE_READ_ONLY)
        "file" -> uri.path?.let { ParcelFileDescriptor.open(File(it), ParcelFileDescriptor.MODE_READ_ONLY) }
        else -> context.contentResolver.openFileDescriptor(uri, "r")
    }

    private fun aeroFilesDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            .let { File(it, "AeroFiles") }
            .apply { mkdirs() }

    private fun sanitizeBaseName(raw: String, fallback: String): String {
        val stripped = raw.trim().replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
        return stripped.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').ifBlank { fallback }
    }

    private fun createUniqueOutputPdfFile(outputName: String, fallbackBase: String): File {
        val dir = aeroFilesDir()
        val base = sanitizeBaseName(outputName, fallbackBase)
        return uniqueFileInDir(dir, base, "pdf")
    }

    private fun uniqueFileInDir(dir: File, baseName: String, ext: String): File {
        var candidate = File(dir, "$baseName.$ext")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_$idx.$ext")
            idx++
        }
        return candidate
    }
}
