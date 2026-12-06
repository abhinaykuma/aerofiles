package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.platform.DocumentScanPlatform
import com.expressive.files.platform.OcrPageResult
import com.expressive.files.ui.components.PowerPointParser
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.hwpf.usermodel.TableIterator
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs

enum class DocFormat(val ext: String, val label: String) {
    PDF("pdf", "PDF"),
    DOCX("docx", "Word"),
    PPTX("pptx", "PPT"),
    XLSX("xlsx", "Excel"),
    TXT("txt", "TXT")
}

data class DocSourceInfo(
    val sourceUriOrPath: String,
    val displayName: String,
    val ext: String,
    val sizeBytes: Long,
    val summaryLabel: String
)

data class DocProcessResult(
    val outputFile: File,
    val originalBytes: Long,
    val outputBytes: Long,
    val detailLabel: String
)

private sealed interface DocBlock {
    data class Paragraph(val text: String) : DocBlock
    data class Table(val rows: List<List<String>>, val hasHeader: Boolean = true) : DocBlock
}

private data class DocSection(
    val heading: String,
    val lines: List<String>,
    val rows: List<List<String>> = emptyList(),
    val blocks: List<DocBlock> = emptyList(),
    val preferLandscape: Boolean = false,
    val startOnNewPage: Boolean = false,
    val preserveBlankLines: Boolean = false
)

/**
 * Production on-device Documents Engine:
 * - Docs Converter: PDF <-> Word (.docx), PPT (.pptx), Excel (.xlsx), TXT
 * - Docs Compressor: PDF, Excel (.xlsx), PPT (.pptx) to target KB size
 * - PDF Password Manager: Add password encryption & verify+remove PDF password
 */
object DocsProcessor {

    private const val PASSWORD_PROTECTED_MSG = "PDF is password protected — unlock it first"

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

    private fun configureStax() {
        runCatching {
            System.setProperty("org.apache.poi.javax.xml.stream.XMLInputFactory", "com.fasterxml.aalto.stax.InputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLOutputFactory", "com.fasterxml.aalto.stax.OutputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLEventFactory", "com.fasterxml.aalto.stax.EventFactoryImpl")
        }
    }

    suspend fun inspectDocSource(context: Context, sourceUriOrPath: String): Result<DocSourceInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolved = resolveToReadableFile(context, sourceUriOrPath)
                try {
                    val size = resolved.file.length()
                    val summary = when (resolved.ext) {
                        "pdf" -> {
                            runCatching {
                                ParcelFileDescriptor.open(resolved.file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                    PdfRenderer(pfd).use { r -> "${r.pageCount} page(s)" }
                                }
                            }.getOrElse { "Encrypted or protected PDF" }
                        }
                        "pptx", "ppt" -> {
                            runCatching {
                                val deck = PowerPointParser.parsePresentation(
                                    filePath = resolved.file.absolutePath,
                                    decodeImages = false
                                )
                                "${deck.slides.size} slide(s)"
                            }.getOrElse { "Presentation" }
                        }
                        "xlsx", "xls", "csv" -> "Spreadsheet"
                        "docx", "doc" -> "Word document"
                        "html", "htm" -> "HTML document"
                        else -> "Text document"
                    }
                    DocSourceInfo(
                        sourceUriOrPath = sourceUriOrPath,
                        displayName = resolved.displayName,
                        ext = resolved.ext,
                        sizeBytes = size,
                        summaryLabel = summary
                    )
                } finally {
                    if (resolved.isTemp) resolved.file.delete()
                }
            }
        }

    suspend fun convertDocument(
        context: Context,
        sourceUriOrPath: String,
        targetFormat: DocFormat
    ): Result<DocProcessResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBox(context)
            configureStax()
            val resolved = resolveToReadableFile(context, sourceUriOrPath)
            val srcFile = resolved.file
            val displayName = resolved.displayName
            val srcExt = resolved.ext
            val origBytes = srcFile.length()
            val baseName = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "doc" }

            try {
                val sections = extractStructuredSections(srcFile, srcExt, displayName)
                if (sections.isEmpty()) {
                    throw IllegalStateException("No readable content extracted from document")
                }

                val outFile = createOutputDocFile(baseName + "_converted", targetFormat.ext)
                when (targetFormat) {
                    DocFormat.TXT -> writeTxt(sections, outFile)
                    DocFormat.PDF -> writePdf(sections, outFile)
                    DocFormat.DOCX -> writeDocx(sections, outFile)
                    DocFormat.PPTX -> writePptx(sections, outFile)
                    DocFormat.XLSX -> writeXlsx(sections, outFile)
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "${srcExt.uppercase().ifBlank { "DOC" }} → ${targetFormat.label} (${sections.size} section(s))"
                )
            } finally {
                if (resolved.isTemp) srcFile.delete()
            }
        }
    }

    suspend fun compressDocumentToTargetKb(
        context: Context,
        sourceUriOrPath: String,
        targetKb: Int
    ): Result<DocProcessResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBox(context)
            val resolved = resolveToReadableFile(context, sourceUriOrPath)
            val srcFile = resolved.file
            val displayName = resolved.displayName
            val ext = resolved.ext
            val origBytes = srcFile.length()
            val targetBytes = targetKb.coerceAtLeast(15) * 1024L
            val baseName = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "doc" }

            try {
                val outExt = when (ext) {
                    "pdf" -> "pdf"
                    "pptx" -> "pptx"
                    "xlsx" -> "xlsx"
                    else -> throw IllegalStateException("Docs Compressor supports PDF, PPTX, and XLSX files")
                }
                val outFile = createOutputDocFile("${baseName}_${targetKb}kb", outExt)

                when (outExt) {
                    "pdf" -> compressPdfToTarget(context, srcFile, outFile, targetBytes)
                    "pptx", "xlsx" -> compressOoxmlZipToTarget(context, srcFile, outFile, targetBytes)
                }

                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Target ${targetKb} KB • Saved ${formatFileSize((origBytes - outFile.length()).coerceAtLeast(0L))}"
                )
            } finally {
                if (resolved.isTemp) srcFile.delete()
            }
        }
    }

    suspend fun protectPdfWithPassword(
        context: Context,
        sourceUriOrPath: String,
        password: String
    ): Result<DocProcessResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (password.isBlank()) throw IllegalArgumentException("Enter a password")
            ensurePdfBox(context)
            val resolved = resolveToReadableFile(context, sourceUriOrPath)
            if (resolved.ext != "pdf") {
                if (resolved.isTemp) resolved.file.delete()
                throw IllegalStateException("Select a PDF file to lock")
            }
            val origBytes = resolved.file.length()
            val baseName = resolved.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "document" }

            try {
                val outFile = createOutputDocFile("${baseName}_locked", "pdf")
                val doc = try {
                    PDDocument.load(resolved.file, MemoryUsageSetting.setupTempFileOnly())
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException("This PDF is already password-protected. Unlock it first.")
                }
                doc.use { pdf ->
                    val ap = AccessPermission()
                    val policy = StandardProtectionPolicy(password, password, ap).apply {
                        encryptionKeyLength = 128
                        permissions = ap
                    }
                    pdf.protect(policy)
                    AtomicFileOperations.atomicWrite(outFile) { out -> pdf.save(out) }
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Protected with 128-bit PDF password encryption"
                )
            } finally {
                if (resolved.isTemp) resolved.file.delete()
            }
        }
    }

    suspend fun unlockPdfRemovePassword(
        context: Context,
        sourceUriOrPath: String,
        password: String
    ): Result<DocProcessResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (password.isBlank()) throw IllegalArgumentException("Enter the current PDF password")
            ensurePdfBox(context)
            val resolved = resolveToReadableFile(context, sourceUriOrPath)
            if (resolved.ext != "pdf") {
                if (resolved.isTemp) resolved.file.delete()
                throw IllegalStateException("Select a PDF file to unlock")
            }
            val origBytes = resolved.file.length()
            val baseName = resolved.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "document" }

            try {
                val outFile = createOutputDocFile("${baseName}_unlocked", "pdf")
                val doc = try {
                    PDDocument.load(resolved.file, password, MemoryUsageSetting.setupTempFileOnly())
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException("Incorrect PDF password. Please check and try again.")
                }
                doc.use { pdf ->
                    if (!pdf.isEncrypted) {
                        throw IllegalStateException("This PDF is not password protected")
                    }
                    pdf.isAllSecurityToBeRemoved = true
                    AtomicFileOperations.atomicWrite(outFile) { out -> pdf.save(out) }
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Password protection removed permanently"
                )
            } finally {
                if (resolved.isTemp) resolved.file.delete()
            }
        }
    }

    /**
     * Built-in Document Scanner OCR:
     * Streams one page at a time with `inSampleSize` downsampling, EXIF orientation correction,
     * aspect-preserving page placement, `try/finally` bitmap recycling, and clean recognizer disposal.
     */
    suspend fun saveScannedPdfWithOcr(
        context: Context,
        pageImageUris: List<Uri>,
        fallbackPdfUri: Uri?
    ): Result<Pair<File, String>> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBox(context)
            val stamp = System.currentTimeMillis()
            val outDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                .let { File(it, "AeroFiles") }.apply { mkdirs() }
            val outPdf = File(outDir, "Scan_OCR_${stamp % 100000}.pdf")

            val recognizer = runCatching { DocumentScanPlatform.createOcrRecognizer() }.getOrNull()
            val ocrTextBuilder = StringBuilder()
            var renderedPages = 0

            try {
                PDDocument().use { pdfDoc ->
                    suspend fun processSinglePageBitmap(pageIndex: Int, bmp: Bitmap) {
                        val recognized: OcrPageResult? = runCatching {
                            DocumentScanPlatform.recognizeBitmap(recognizer, bmp)
                        }.getOrNull()
                        val pageText = recognized?.fullText?.trim().orEmpty()
                        if (pageText.isNotEmpty()) {
                            if (ocrTextBuilder.isNotEmpty()) ocrTextBuilder.append("\n\n--- Page ${pageIndex + 1} ---\n")
                            ocrTextBuilder.append(pageText)
                        }

                        PdfToolsProcessor.drawAspectFitImagePage(
                            pdfDoc = pdfDoc,
                            bmp = bmp,
                            jpegQuality = 0.88f,
                            marginPt = 0f
                        ) { cs, placement ->
                            if (recognized != null && recognized.lines.isNotEmpty()) {
                                val sx = placement.drawWidth / bmp.width.coerceAtLeast(1).toFloat()
                                val sy = placement.drawHeight / bmp.height.coerceAtLeast(1).toFloat()
                                cs.setRenderingMode(RenderingMode.NEITHER)
                                recognized.lines.forEach { line ->
                                    val safeStr = sanitizeWinAnsi(line.text)
                                    if (safeStr.isNotBlank()) {
                                        val xPt = (placement.dx + line.left * sx).coerceIn(4f, placement.pageWidth - 20f)
                                        val yPt = (placement.dy + placement.drawHeight - line.bottom * sy)
                                            .coerceIn(8f, placement.pageHeight - 8f)
                                        val fontSz = ((line.bottom - line.top) * sy).coerceIn(7f, 24f)
                                        runCatching {
                                            cs.beginText()
                                            cs.setFont(PDType1Font.HELVETICA, fontSz)
                                            cs.newLineAtOffset(xPt, yPt)
                                            cs.showText(safeStr)
                                            cs.endText()
                                        }
                                    }
                                }
                            }
                        }
                        renderedPages++
                    }

                    if (pageImageUris.isNotEmpty()) {
                        pageImageUris.forEach { uri ->
                            val bmp = PdfToolsProcessor.decodeDownsampledBitmapWithExif(context, uri, maxDim = 2048)
                            if (bmp != null) {
                                try {
                                    processSinglePageBitmap(renderedPages, bmp)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }

                    if (renderedPages == 0 && fallbackPdfUri != null) {
                        context.contentResolver.openFileDescriptor(fallbackPdfUri, "r")?.use { pfd ->
                            PdfRenderer(pfd).use { renderer ->
                                for (i in 0 until renderer.pageCount) {
                                    renderer.openPage(i).use { p ->
                                        val targetW = (p.width * 2).coerceIn(1, 1800)
                                        val targetH = (p.height * 2).coerceIn(1, 2400)
                                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                        try {
                                            bmp.eraseColor(Color.WHITE)
                                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                            processSinglePageBitmap(renderedPages, bmp)
                                        } finally {
                                            bmp.recycle()
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (renderedPages == 0) {
                        throw IllegalStateException("No scanned pages found")
                    }

                    AtomicFileOperations.atomicWrite(outPdf) { out -> pdfDoc.save(out) }
                }
            } finally {
                closeOcrRecognizer(recognizer)
            }

            val fullText = ocrTextBuilder.toString().trim()
            if (fullText.isNotEmpty()) {
                val txtOut = File(outDir, "${outPdf.nameWithoutExtension}.txt")
                AtomicFileOperations.atomicWriteBytes(txtOut, fullText.toByteArray(Charsets.UTF_8))
                MediaScannerConnection.scanFile(context, arrayOf(outPdf.absolutePath, txtOut.absolutePath), null, null)
            } else {
                MediaScannerConnection.scanFile(context, arrayOf(outPdf.absolutePath), null, null)
            }

            outPdf to fullText
        }
    }

    private fun closeOcrRecognizer(recognizer: Any?) {
        if (recognizer == null) return
        if (recognizer is Closeable) {
            runCatching { recognizer.close() }
        } else {
            runCatching { recognizer.javaClass.getMethod("close").invoke(recognizer) }
        }
    }

    private fun sanitizeWinAnsi(input: String): String =
        input.map { ch -> if (ch.code in 32..126) ch else ' ' }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun compressPdfToTarget(context: Context, srcFile: File, outFile: File, targetBytes: Long) {
        // Attempt 1: Lossless PDFBox re-save (catches password-protected PDFs cleanly)
        val doc = try {
            PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly())
        } catch (_: InvalidPasswordException) {
            throw IllegalStateException(PASSWORD_PROTECTED_MSG)
        }
        val losslessWithinBudget = doc.use { loaded ->
            runCatching {
                loaded.documentInformation.title = loaded.documentInformation.title ?: ""
                AtomicFileOperations.atomicWrite(outFile) { out -> loaded.save(out) }
                outFile.length() <= targetBytes
            }.getOrDefault(false)
        }
        if (losslessWithinBudget) return

        // Attempt 2: Stream page-by-page rasterized JPEG compression to temp files on disk (zero full-PDF RAM buffer)
        var bestFile: File? = null
        try {
            ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount.coerceAtLeast(1)
                    val scales = listOf(1.0f, 0.78f, 0.60f, 0.45f, 0.34f, 0.26f)
                    val qualities = listOf(82, 65, 48, 34, 24)

                    for (scale in scales) {
                        var foundWithinBudget = false
                        for (q in qualities) {
                            val candidateFile = File.createTempFile("aeropdf_cmp_", ".pdf", context.cacheDir)
                            var keepCandidate = false
                            try {
                                val pdfDoc = PdfDocument()
                                try {
                                    for (i in 0 until pageCount) {
                                        renderer.openPage(i).use { page ->
                                            val w = (page.width * scale).toInt().coerceIn(220, 1400)
                                            val h = (page.height * scale).toInt().coerceIn(280, 1900)
                                            val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                            val jpgFile = File.createTempFile("aeropdf_pg_", ".jpg", context.cacheDir)
                                            try {
                                                rawBmp.eraseColor(Color.WHITE)
                                                page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                                FileOutputStream(jpgFile).use { jOut ->
                                                    rawBmp.compress(Bitmap.CompressFormat.JPEG, q, jOut)
                                                }
                                            } finally {
                                                rawBmp.recycle()
                                            }

                                            val jpgBmp = try {
                                                BitmapFactory.decodeFile(jpgFile.absolutePath)
                                            } finally {
                                                jpgFile.delete()
                                            }
                                            val pdfPage = pdfDoc.startPage(
                                                PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create()
                                            )
                                            try {
                                                if (jpgBmp != null) {
                                                    pdfPage.canvas.drawBitmap(
                                                        jpgBmp,
                                                        null,
                                                        Rect(0, 0, page.width, page.height),
                                                        Paint(Paint.FILTER_BITMAP_FLAG)
                                                    )
                                                }
                                            } finally {
                                                jpgBmp?.recycle()
                                                pdfDoc.finishPage(pdfPage)
                                            }
                                        }
                                    }
                                    FileOutputStream(candidateFile).use { fos -> pdfDoc.writeTo(fos) }
                                } finally {
                                    pdfDoc.close()
                                }

                                val candLen = candidateFile.length()
                                if (candLen > 0 && (bestFile == null || candLen < bestFile!!.length())) {
                                    bestFile?.delete()
                                    bestFile = candidateFile
                                    keepCandidate = true
                                }
                                if (candLen in 1..targetBytes) {
                                    foundWithinBudget = true
                                    break
                                }
                            } finally {
                                if (!keepCandidate) candidateFile.delete()
                            }
                        }
                        if (foundWithinBudget) break
                    }
                }
            }

            val finalSource = bestFile?.takeIf { it.exists() && it.length() > 0L } ?: srcFile
            if (finalSource != outFile) {
                AtomicFileOperations.atomicCopy(finalSource, outFile)
            }
        } catch (se: SecurityException) {
            throw IllegalStateException(PASSWORD_PROTECTED_MSG, se)
        } finally {
            bestFile?.delete()
        }
    }

    private fun compressOoxmlZipToTarget(context: Context, srcFile: File, outFile: File, targetBytes: Long) {
        val passes = listOf(
            1.0f to 80,
            0.75f to 65,
            0.55f to 48,
            0.40f to 34
        )
        var bestFile: File? = null

        try {
            ZipFile(srcFile).use { zip ->
                val entries = zip.entries().toList()
                for ((imgScale, jpegQuality) in passes) {
                    val candidateFile = File.createTempFile("aeroooxml_cmp_", ".zip", context.cacheDir)
                    var keepCandidate = false
                    try {
                        ZipOutputStream(FileOutputStream(candidateFile).buffered()).use { zos ->
                            zos.setLevel(Deflater.BEST_COMPRESSION)
                            for (entry in entries) {
                                val name = entry.name
                                if (name.startsWith("docProps/thumbnail", ignoreCase = true)) continue
                                val lower = name.lowercase()
                                val isCompressibleMedia = (lower.startsWith("ppt/media/") || lower.startsWith("xl/media/")) &&
                                    (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp"))
                                zos.putNextEntry(ZipEntry(name))
                                if (isCompressibleMedia) {
                                    val data = zip.getInputStream(entry).use { it.readBytes() }
                                    val finalData = reencodeMediaBytes(data, lower.endsWith(".png"), imgScale, jpegQuality)
                                    zos.write(finalData)
                                } else {
                                    zip.getInputStream(entry).use { it.copyTo(zos) }
                                }
                                zos.closeEntry()
                            }
                        }
                        val candLen = candidateFile.length()
                        if (candLen > 0 && (bestFile == null || candLen < bestFile!!.length())) {
                            bestFile?.delete()
                            bestFile = candidateFile
                            keepCandidate = true
                        }
                        if (candLen in 1..targetBytes) break
                    } finally {
                        if (!keepCandidate) candidateFile.delete()
                    }
                }
            }
            val finalSource = bestFile?.takeIf { it.exists() && it.length() > 0L } ?: srcFile
            AtomicFileOperations.atomicCopy(finalSource, outFile)
        } finally {
            bestFile?.delete()
        }
    }

    private fun reencodeMediaBytes(raw: ByteArray, preferPngIfSmall: Boolean, scale: Float, quality: Int): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return raw

        var sample = 1
        while (bounds.outWidth / sample > 1920 || bounds.outHeight / sample > 1920) {
            sample *= 2
        }
        val bmp = BitmapFactory.decodeByteArray(
            raw,
            0,
            raw.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return raw

        var working: Bitmap = bmp
        return try {
            val targetW = (bmp.width * scale).toInt().coerceAtLeast(48)
            val targetH = (bmp.height * scale).toInt().coerceAtLeast(48)
            if (targetW < bmp.width || targetH < bmp.height) {
                val scaled = Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                if (scaled !== bmp) bmp.recycle()
                working = scaled
            }
            val encoded = java.io.ByteArrayOutputStream().use { baos ->
                val fmt = if (preferPngIfSmall && scale >= 0.99f) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                working.compress(fmt, quality, baos)
                baos.toByteArray()
            }
            if (encoded.size < raw.size) encoded else raw
        } catch (_: OutOfMemoryError) {
            raw
        } finally {
            if (!working.isRecycled) working.recycle()
        }
    }

    /**
     * Position-aware PDF text stripper that keeps standard reading-order text output while
     * clustering word X/Y coordinates into aligned spreadsheet table rows for PDF -> Excel.
     */
    private class TableAwarePdfStripper : PDFTextStripper() {
        private data class WordSpan(
            var x: Float,
            var endX: Float,
            val y: Float,
            val height: Float,
            val text: StringBuilder
        )

        private val spans = mutableListOf<WordSpan>()

        init {
            sortByPosition = true
        }

        fun resetSpans() {
            spans.clear()
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            super.writeString(text, textPositions)
            if (textPositions.isEmpty()) return

            var current: WordSpan? = null
            for (tp in textPositions) {
                val ch = tp.unicode ?: continue
                if (ch.isEmpty()) continue
                val x = tp.xDirAdj
                val y = tp.yDirAdj
                val w = tp.widthDirAdj.coerceAtLeast(0f)
                val h = tp.heightDir.coerceAtLeast(tp.fontSizeInPt).coerceAtLeast(6f)
                val gapThreshold = maxOf(h * 0.9f, tp.widthOfSpace * 1.8f, 5f)
                val cur = current
                if (cur == null) {
                    current = WordSpan(x, x + w, y, h, StringBuilder(ch))
                } else if (abs(y - cur.y) <= maxOf(3f, h * 0.6f) && (x - cur.endX) <= gapThreshold) {
                    if ((x - cur.endX) > maxOf(1.2f, tp.widthOfSpace * 0.35f) &&
                        !cur.text.endsWith(' ') && !ch.startsWith(' ')
                    ) {
                        cur.text.append(' ')
                    }
                    cur.text.append(ch)
                    cur.endX = maxOf(cur.endX, x + w)
                } else {
                    spans += cur
                    current = WordSpan(x, x + w, y, h, StringBuilder(ch))
                }
            }
            if (current != null) spans += current
        }

        fun extractRows(): List<List<String>> {
            if (spans.isEmpty()) return emptyList()
            val sorted = spans
                .filter { it.text.toString().isNotBlank() }
                .sortedWith(compareBy<WordSpan> { it.y }.thenBy { it.x })
            if (sorted.isEmpty()) return emptyList()

            val visualRows = mutableListOf<MutableList<WordSpan>>()
            for (span in sorted) {
                val lastRow = visualRows.lastOrNull()
                if (lastRow == null) {
                    visualRows += mutableListOf(span)
                } else {
                    val avgY = lastRow.map { it.y }.average().toFloat()
                    val tol = maxOf(3.5f, lastRow.maxOf { it.height } * 0.55f)
                    if (abs(span.y - avgY) <= tol) {
                        lastRow += span
                    } else {
                        visualRows += mutableListOf(span)
                    }
                }
            }

            val mergedRows = visualRows.map { rowSpans ->
                val ordered = rowSpans.sortedBy { it.x }
                val cells = mutableListOf<WordSpan>()
                for (s in ordered) {
                    val prev = cells.lastOrNull()
                    val cellGap = maxOf(s.height * 1.15f, 9f)
                    if (prev != null && (s.x - prev.endX) <= cellGap) {
                        if ((s.x - prev.endX) > 1.5f && !prev.text.endsWith(' ')) {
                            prev.text.append(' ')
                        }
                        prev.text.append(s.text.toString().trim())
                        prev.endX = maxOf(prev.endX, s.endX)
                    } else {
                        cells += WordSpan(s.x, s.endX, s.y, s.height, StringBuilder(s.text.toString().trim()))
                    }
                }
                cells
            }

            val allXs = mergedRows.flatten().map { it.x }.sorted()
            val colAnchors = mutableListOf<Float>()
            for (x in allXs) {
                val last = colAnchors.lastOrNull()
                if (last == null || (x - last) > 16f) {
                    colAnchors += x
                }
            }
            if (colAnchors.size <= 1) {
                return mergedRows.map { row ->
                    row.map { it.text.toString().trim() }.filter { it.isNotEmpty() }
                }.filter { it.isNotEmpty() }
            }

            return mergedRows.mapNotNull { row ->
                val gridRow = MutableList(colAnchors.size) { "" }
                for (cell in row) {
                    val txt = cell.text.toString().trim()
                    if (txt.isEmpty()) continue
                    var bestIdx = 0
                    var bestDist = Float.MAX_VALUE
                    for (i in colAnchors.indices) {
                        val d = abs(cell.x - colAnchors[i])
                        if (d < bestDist) {
                            bestDist = d
                            bestIdx = i
                        }
                    }
                    gridRow[bestIdx] = if (gridRow[bestIdx].isEmpty()) txt else "${gridRow[bestIdx]} $txt"
                }
                while (gridRow.isNotEmpty() && gridRow.last().isEmpty()) {
                    gridRow.removeAt(gridRow.lastIndex)
                }
                if (gridRow.any { it.isNotEmpty() }) gridRow else null
            }
        }
    }

    private fun extractStructuredSections(
        srcFile: File,
        ext: String,
        displayName: String
    ): List<DocSection> {
        return when (ext) {
            "pdf" -> {
                val loaded = try {
                    PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly())
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException(PASSWORD_PROTECTED_MSG)
                }
                loaded.use { doc ->
                    val stripper = TableAwarePdfStripper()
                    val pages = doc.numberOfPages
                    (1..pages).mapNotNull { pageIdx ->
                        stripper.resetSpans()
                        stripper.startPage = pageIdx
                        stripper.endPage = pageIdx
                        val raw = stripper.getText(doc).orEmpty()
                        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        val detectedRows = stripper.extractRows()
                        val fallbackRows = lines.map { line ->
                            when {
                                line.contains('\t') -> line.split('\t').map { it.trim() }
                                else -> line.split(Regex("\\s{2,}")).map { it.trim() }
                            }
                        }
                        val rows = if (detectedRows.isNotEmpty()) detectedRows else fallbackRows
                        if (lines.isEmpty() && rows.isEmpty()) {
                            null
                        } else {
                            DocSection(
                                heading = "Page $pageIdx",
                                lines = lines,
                                rows = rows,
                                blocks = lines.map { DocBlock.Paragraph(it) }
                            )
                        }
                    }
                }
            }
            "docx" -> {
                FileInputStream(srcFile).use { fis ->
                    XWPFDocument(fis).use { doc ->
                        val lines = mutableListOf<String>()
                        val allTableRows = mutableListOf<List<String>>()
                        val blocks = mutableListOf<DocBlock>()

                        for (element in doc.bodyElements) {
                            when (element) {
                                is XWPFParagraph -> {
                                    val txt = element.text?.trim().orEmpty()
                                    if (txt.isNotEmpty()) {
                                        lines += txt
                                        blocks += DocBlock.Paragraph(txt)
                                    }
                                }
                                is XWPFTable -> {
                                    val tblRows = element.rows.map { r ->
                                        r.tableCells.map { c -> c.text.trim().replace(Regex("\\s+"), " ") }
                                    }.filter { row -> row.any { it.isNotEmpty() } }
                                    if (tblRows.isNotEmpty()) {
                                        allTableRows += tblRows
                                        blocks += DocBlock.Table(tblRows, hasHeader = true)
                                        tblRows.forEach { row ->
                                            val joined = row.filter { it.isNotEmpty() }.joinToString("  |  ")
                                            if (joined.isNotEmpty()) lines += joined
                                        }
                                    }
                                }
                            }
                        }

                        if (lines.isEmpty() && allTableRows.isEmpty()) {
                            emptyList()
                        } else {
                            listOf(
                                DocSection(
                                    heading = displayName.substringBeforeLast('.'),
                                    lines = lines,
                                    rows = if (allTableRows.isNotEmpty()) allTableRows else lines.map { listOf(it) },
                                    blocks = blocks
                                )
                            )
                        }
                    }
                }
            }
            "doc" -> {
                FileInputStream(srcFile).use { fis ->
                    HWPFDocument(fis).use { doc ->
                        val lines = mutableListOf<String>()
                        val allTableRows = mutableListOf<List<String>>()
                        val blocks = mutableListOf<DocBlock>()

                        val parsedOrdered = runCatching {
                            val range = doc.range
                            val numParagraphs = range.numParagraphs()
                            val tableIterator = runCatching { TableIterator(range) }.getOrNull()
                            var pendingTable = if (tableIterator != null && tableIterator.hasNext()) tableIterator.next() else null
                            var idx = 0
                            while (idx < numParagraphs) {
                                val p = range.getParagraph(idx)
                                if (pendingTable != null && p.isInTable &&
                                    p.startOffset >= pendingTable.startOffset && p.endOffset <= pendingTable.endOffset
                                ) {
                                    val tblRows = mutableListOf<List<String>>()
                                    for (r in 0 until pendingTable.numRows()) {
                                        val row = pendingTable.getRow(r)
                                        val cells = (0 until row.numCells()).map { c ->
                                            row.getCell(c).text()
                                                .replace("\u0007", "")
                                                .replace('\r', ' ')
                                                .trim()
                                        }
                                        if (cells.any { it.isNotEmpty() }) tblRows += cells
                                    }
                                    if (tblRows.isNotEmpty()) {
                                        allTableRows += tblRows
                                        blocks += DocBlock.Table(tblRows, hasHeader = true)
                                        tblRows.forEach { row ->
                                            val joined = row.filter { it.isNotEmpty() }.joinToString("  |  ")
                                            if (joined.isNotEmpty()) lines += joined
                                        }
                                    }
                                    while (idx < numParagraphs && range.getParagraph(idx).endOffset <= pendingTable.endOffset) {
                                        idx++
                                    }
                                    pendingTable = if (tableIterator != null && tableIterator.hasNext()) tableIterator.next() else null
                                    continue
                                }
                                val clean = p.text().replace("\u0007", "").replace('\r', ' ').trim()
                                if (clean.isNotEmpty()) {
                                    lines += clean
                                    blocks += DocBlock.Paragraph(clean)
                                }
                                idx++
                            }
                            true
                        }.getOrDefault(false)

                        if (!parsedOrdered || (lines.isEmpty() && allTableRows.isEmpty())) {
                            val extractor = WordExtractor(doc)
                            val fallbackLines = extractor.paragraphText.map { it.trim() }.filter { it.isNotEmpty() }
                            listOf(
                                DocSection(
                                    heading = displayName.substringBeforeLast('.'),
                                    lines = fallbackLines,
                                    rows = fallbackLines.map { listOf(it) },
                                    blocks = fallbackLines.map { DocBlock.Paragraph(it) }
                                )
                            )
                        } else {
                            listOf(
                                DocSection(
                                    heading = displayName.substringBeforeLast('.'),
                                    lines = lines,
                                    rows = if (allTableRows.isNotEmpty()) allTableRows else lines.map { listOf(it) },
                                    blocks = blocks
                                )
                            )
                        }
                    }
                }
            }
            "pptx", "ppt" -> {
                val deck = PowerPointParser.parsePresentation(srcFile.absolutePath, decodeImages = false)
                deck.slides.map { s ->
                    val slideBlocks = mutableListOf<DocBlock>()
                    val formattedBullets = s.bodyBlocks.mapNotNull { bullet ->
                        val txt = bullet.text.trim()
                        if (txt.isEmpty()) return@mapNotNull null
                        val indent = "  ".repeat(bullet.level.coerceIn(0, 4))
                        val line = "$indent• $txt"
                        slideBlocks += DocBlock.Paragraph(line)
                        line
                    }
                    s.tables.forEach { tbl ->
                        val cleanTbl = tbl.filter { row -> row.any { it.isNotBlank() } }
                        if (cleanTbl.isNotEmpty()) {
                            slideBlocks += DocBlock.Table(cleanTbl, hasHeader = true)
                        }
                    }
                    if (s.speakerNotes.isNotBlank()) {
                        slideBlocks += DocBlock.Paragraph("Notes: ${s.speakerNotes.trim()}")
                    }
                    val allLines = formattedBullets + s.tables.flatten().map { row -> row.joinToString("  |  ") }
                    val rows = listOf(listOf(s.title)) +
                        s.bodyBlocks.map { listOf(it.text.trim()) }.filter { it[0].isNotEmpty() } +
                        s.tables.flatten()
                    DocSection(
                        heading = s.title.ifBlank { "Slide ${s.index}" },
                        lines = allLines,
                        rows = rows,
                        blocks = slideBlocks,
                        preferLandscape = true,
                        startOnNewPage = true
                    )
                }
            }
            "xlsx", "xls" -> {
                val formatter = DataFormatter()
                FileInputStream(srcFile).use { fis ->
                    val wb = if (ext == "xls") HSSFWorkbook(fis) else WorkbookFactory.create(fis)
                    wb.use { workbook ->
                        (0 until workbook.numberOfSheets).mapNotNull { sIdx ->
                            val sheet = workbook.getSheetAt(sIdx)
                            val rows = mutableListOf<List<String>>()
                            val rowIter = sheet.rowIterator()
                            var visited = 0
                            while (rowIter.hasNext() && visited < 5000) {
                                val row = rowIter.next()
                                val lastC = row.lastCellNum.toInt().coerceIn(0, 64)
                                val vals = (0 until lastC).map { c ->
                                    row.getCell(c)?.let { formatter.formatCellValue(it).trim() } ?: ""
                                }
                                if (vals.any { it.isNotEmpty() }) {
                                    rows += vals
                                    visited++
                                }
                            }
                            if (rows.isEmpty()) {
                                null
                            } else {
                                DocSection(
                                    heading = sheet.sheetName.ifBlank { "Sheet ${sIdx + 1}" },
                                    lines = rows.map { r -> r.filter { it.isNotEmpty() }.joinToString("  |  ") },
                                    rows = rows,
                                    blocks = listOf(DocBlock.Table(rows, hasHeader = true)),
                                    preferLandscape = true,
                                    startOnNewPage = true
                                )
                            }
                        }
                    }
                }
            }
            "csv" -> {
                val rows = mutableListOf<List<String>>()
                srcFile.bufferedReader().useLines { seq ->
                    seq.take(5000).forEach { line ->
                        if (line.isNotBlank()) {
                            rows += parseCsvLine(line)
                        }
                    }
                }
                if (rows.isEmpty()) {
                    emptyList()
                } else {
                    val maxCols = rows.maxOfOrNull { it.size } ?: 1
                    listOf(
                        DocSection(
                            heading = displayName.substringBeforeLast('.'),
                            lines = rows.map { it.joinToString("  |  ") },
                            rows = rows,
                            blocks = listOf(DocBlock.Table(rows, hasHeader = true)),
                            preferLandscape = maxCols >= 4,
                            startOnNewPage = false
                        )
                    )
                }
            }
            else -> {
                val lines = mutableListOf<String>()
                srcFile.bufferedReader().useLines { seq ->
                    seq.take(50000).forEach { line ->
                        lines += line.trimEnd()
                    }
                }
                while (lines.isNotEmpty() && lines.last().isEmpty()) {
                    lines.removeAt(lines.lastIndex)
                }
                val nonBlankRows = lines.filter { it.isNotBlank() }.map { line ->
                    when {
                        line.contains('\t') -> line.split('\t')
                        line.contains(',') -> line.split(',')
                        else -> listOf(line)
                    }
                }
                listOf(
                    DocSection(
                        heading = displayName.substringBeforeLast('.'),
                        lines = lines,
                        rows = nonBlankRows,
                        blocks = lines.map { DocBlock.Paragraph(it) },
                        preserveBlankLines = true
                    )
                )
            }
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val cells = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    cells += sb.toString().trim()
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        cells += sb.toString().trim()
        return cells
    }

    private fun writeTxt(sections: List<DocSection>, outFile: File) {
        val text = buildString {
            sections.forEachIndexed { idx, s ->
                if (idx > 0) appendLine()
                if (sections.size > 1 || !s.preserveBlankLines) {
                    appendLine("=== ${s.heading} ===")
                }
                s.lines.forEach { appendLine(it) }
            }
        }
        AtomicFileOperations.atomicWriteBytes(outFile, text.toByteArray(Charsets.UTF_8))
    }

    private fun writePdf(sections: List<DocSection>, outFile: File) {
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#182032")
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#242936")
            textSize = 11f
        }
        val tableHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#132033")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val tableCellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F2937")
            textSize = 9f
        }
        val headerBgPaint = Paint().apply {
            color = Color.parseColor("#E8EEF8")
            style = Paint.Style.FILL
        }
        val zebraBgPaint = Paint().apply {
            color = Color.parseColor("#F8FAFC")
            style = Paint.Style.FILL
        }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        val accentRulePaint = Paint().apply {
            color = Color.parseColor("#3B82F6")
            style = Paint.Style.FILL
        }

        val doc = PdfDocument()
        try {
            var pageNum = 0
            var isLandscapePage = false
            var pageWidth = 595
            var pageHeight = 842
            var margin = 42f
            var contentWidth = (pageWidth - margin * 2).toInt()
            var currentPage: PdfDocument.Page? = null
            var y = margin

            fun finishCurrentPageIfOpen() {
                currentPage?.let { p ->
                    doc.finishPage(p)
                    currentPage = null
                }
            }

            fun startPage(landscape: Boolean) {
                finishCurrentPageIfOpen()
                isLandscapePage = landscape
                pageWidth = if (landscape) 842 else 595
                pageHeight = if (landscape) 595 else 842
                margin = if (landscape) 34f else 42f
                contentWidth = (pageWidth - margin * 2).toInt()
                pageNum++
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                page.canvas.drawColor(Color.WHITE)
                currentPage = page
                y = margin
            }

            fun ensurePageStarted(landscape: Boolean) {
                if (currentPage == null) {
                    startPage(landscape)
                }
            }

            fun drawStaticLayoutPaginated(
                text: String,
                paint: TextPaint,
                extraAfter: Float,
                preserveBlankLine: Boolean
            ) {
                if (text.isBlank()) {
                    if (preserveBlankLine) {
                        val blankStep = 14f
                        if (y + blankStep > pageHeight - margin) {
                            startPage(isLandscapePage)
                        } else {
                            y += blankStep
                        }
                    }
                    return
                }

                val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(2f, 1.15f)
                    .build()

                var lineIdx = 0
                while (lineIdx < layout.lineCount) {
                    val firstLineHeight = (layout.getLineBottom(lineIdx) - layout.getLineTop(lineIdx)).toFloat()
                    if (y + firstLineHeight > pageHeight - margin && y > margin + 1f) {
                        startPage(isLandscapePage)
                    }
                    val canvas = currentPage!!.canvas
                    val startTop = layout.getLineTop(lineIdx)
                    val available = (pageHeight - margin) - y
                    var endLine = lineIdx
                    while (endLine < layout.lineCount) {
                        val relBottom = (layout.getLineBottom(endLine) - startTop).toFloat()
                        if (relBottom > available && endLine > lineIdx) break
                        endLine++
                    }
                    val sliceHeight = (layout.getLineBottom(endLine - 1) - startTop).toFloat()
                    canvas.save()
                    canvas.translate(margin, y - startTop)
                    canvas.clipRect(0f, startTop.toFloat(), contentWidth.toFloat(), startTop + sliceHeight)
                    layout.draw(canvas)
                    canvas.restore()

                    y += sliceHeight
                    lineIdx = endLine
                    if (lineIdx < layout.lineCount) {
                        startPage(isLandscapePage)
                    }
                }
                y += extraAfter
            }

            fun drawTableSlice(rows: List<List<String>>, colRange: IntRange, hasHeader: Boolean) {
                val sliceCols = colRange.count()
                if (sliceCols <= 0) return

                // Estimate column weights from sample rows
                val colWeights = FloatArray(sliceCols) { 6f }
                rows.take(60).forEach { row ->
                    colRange.forEachIndexed { localIdx, colIdx ->
                        val len = row.getOrNull(colIdx)?.length ?: 0
                        colWeights[localIdx] = maxOf(colWeights[localIdx], len.coerceIn(4, 36).toFloat())
                    }
                }
                val totalWeight = colWeights.sum().coerceAtLeast(1f)
                val availW = contentWidth.toFloat()
                val rawWidths = FloatArray(sliceCols) { i ->
                    (availW * (colWeights[i] / totalWeight)).coerceAtLeast(44f)
                }
                val rawSum = rawWidths.sum().coerceAtLeast(1f)
                val colWidths = FloatArray(sliceCols) { i -> rawWidths[i] * (availW / rawSum) }

                val padX = 5f
                val padY = 4f
                val maxRowSliceHeight = (pageHeight - margin * 2f).coerceAtLeast(80f)

                fun buildRowLayouts(row: List<String>, paint: TextPaint): Pair<List<StaticLayout>, Float> {
                    val layouts = (0 until sliceCols).map { localIdx ->
                        val cellText = row.getOrNull(colRange.first + localIdx).orEmpty()
                        val w = (colWidths[localIdx] - padX * 2f).toInt().coerceAtLeast(14)
                        StaticLayout.Builder.obtain(cellText, 0, cellText.length, paint, w)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setLineSpacing(1f, 1.08f)
                            .build()
                    }
                    val h = (layouts.maxOfOrNull { it.height }?.toFloat() ?: 12f) + padY * 2f
                    return layouts to h.coerceIn(18f, maxRowSliceHeight)
                }

                fun renderRow(
                    rowLayouts: List<StaticLayout>,
                    rowHeight: Float,
                    isHeaderRow: Boolean,
                    isZebra: Boolean
                ) {
                    val canvas = currentPage!!.canvas
                    var cx = margin
                    for (localIdx in 0 until sliceCols) {
                        val cw = colWidths[localIdx]
                        if (isHeaderRow) {
                            canvas.drawRect(cx, y, cx + cw, y + rowHeight, headerBgPaint)
                        } else if (isZebra) {
                            canvas.drawRect(cx, y, cx + cw, y + rowHeight, zebraBgPaint)
                        }
                        canvas.drawRect(cx, y, cx + cw, y + rowHeight, borderPaint)

                        val layout = rowLayouts[localIdx]
                        canvas.save()
                        canvas.clipRect(cx + 1f, y + 1f, cx + cw - 1f, y + rowHeight - 1f)
                        canvas.translate(cx + padX, y + padY)
                        layout.draw(canvas)
                        canvas.restore()
                        cx += cw
                    }
                    y += rowHeight
                }

                val headerPair = if (hasHeader && rows.isNotEmpty()) buildRowLayouts(rows[0], tableHeaderPaint) else null
                rows.forEachIndexed { rIdx, row ->
                    val isHeader = hasHeader && rIdx == 0
                    val paint = if (isHeader) tableHeaderPaint else tableCellPaint
                    val (layouts, rowH) = buildRowLayouts(row, paint)
                    if (y + rowH > pageHeight - margin && y > margin + 1f) {
                        startPage(isLandscapePage)
                        if (!isHeader && headerPair != null) {
                            renderRow(headerPair.first, headerPair.second, isHeaderRow = true, isZebra = false)
                        }
                    }
                    renderRow(layouts, rowH, isHeaderRow = isHeader, isZebra = !isHeader && rIdx % 2 == 0)
                }
                y += 10f
            }

            fun drawTablePaginated(rows: List<List<String>>, hasHeader: Boolean) {
                val maxCols = rows.maxOfOrNull { it.size } ?: 0
                if (maxCols == 0) return
                val maxColsPerBand = if (isLandscapePage) 10 else 6
                if (maxCols <= maxColsPerBand) {
                    drawTableSlice(rows, 0 until maxCols, hasHeader)
                } else {
                    var startCol = 0
                    while (startCol < maxCols) {
                        val endCol = (startCol + maxColsPerBand - 1).coerceAtMost(maxCols - 1)
                        if (startCol > 0) {
                            drawStaticLayoutPaginated(
                                text = "Columns ${startCol + 1}–${endCol + 1}",
                                paint = tableHeaderPaint,
                                extraAfter = 4f,
                                preserveBlankLine = false
                            )
                        }
                        drawTableSlice(rows, startCol..endCol, hasHeader)
                        startCol = endCol + 1
                    }
                }
            }

            sections.forEachIndexed { idx, section ->
                val needsLandscape = section.preferLandscape ||
                    (section.rows.maxOfOrNull { it.size } ?: 0) >= 6

                if (currentPage == null || section.startOnNewPage || needsLandscape != isLandscapePage) {
                    startPage(needsLandscape)
                } else if (idx > 0 && y > pageHeight * 0.75f) {
                    startPage(needsLandscape)
                } else {
                    ensurePageStarted(needsLandscape)
                }

                if (section.startOnNewPage && needsLandscape) {
                    // Subtle top accent bar for slides/sheets
                    currentPage!!.canvas.drawRect(margin, y, pageWidth - margin, y + 3f, accentRulePaint)
                    y += 10f
                }

                drawStaticLayoutPaginated(section.heading, headingPaint, extraAfter = 8f, preserveBlankLine = false)

                val blocksToRender = if (section.blocks.isNotEmpty()) {
                    section.blocks
                } else {
                    buildList {
                        section.lines.forEach { add(DocBlock.Paragraph(it)) }
                        if (section.rows.isNotEmpty()) add(DocBlock.Table(section.rows))
                    }
                }

                blocksToRender.forEach { block ->
                    when (block) {
                        is DocBlock.Paragraph -> {
                            drawStaticLayoutPaginated(
                                text = block.text,
                                paint = bodyPaint,
                                extraAfter = if (section.preserveBlankLines) 2f else 5f,
                                preserveBlankLine = section.preserveBlankLines
                            )
                        }
                        is DocBlock.Table -> {
                            drawTablePaginated(block.rows, block.hasHeader)
                        }
                    }
                }
                y += 10f
            }

            if (currentPage == null) {
                startPage(false)
            }
            finishCurrentPageIfOpen()
            AtomicFileOperations.atomicWrite(outFile) { fos -> doc.writeTo(fos) }
        } finally {
            doc.close()
        }
    }

    private fun writeDocx(sections: List<DocSection>, outFile: File) {
        XWPFDocument().use { docx ->
            sections.forEachIndexed { idx, sec ->
                if (idx > 0) {
                    docx.createParagraph()
                }
                val headP = docx.createParagraph()
                val headRun = headP.createRun()
                headRun.setText(sec.heading)
                headRun.isBold = true
                headRun.fontSize = 15

                if (sec.blocks.isNotEmpty()) {
                    sec.blocks.forEach { block ->
                        when (block) {
                            is DocBlock.Paragraph -> {
                                val p = docx.createParagraph()
                                val r = p.createRun()
                                r.setText(block.text)
                                r.fontSize = 11
                            }
                            is DocBlock.Table -> {
                                val maxCols = block.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                                if (block.rows.isNotEmpty()) {
                                    val tbl = docx.createTable(block.rows.size, maxCols)
                                    block.rows.forEachIndexed { rIdx, rowVals ->
                                        val row = tbl.getRow(rIdx)
                                        for (cIdx in 0 until maxCols) {
                                            row.getCell(cIdx).text = rowVals.getOrNull(cIdx).orEmpty()
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    sec.lines.forEach { line ->
                        val p = docx.createParagraph()
                        val r = p.createRun()
                        r.setText(line)
                        r.fontSize = 11
                    }
                }
            }
            AtomicFileOperations.atomicWrite(outFile) { fos -> docx.write(fos) }
        }
    }

    private fun writeXlsx(sections: List<DocSection>, outFile: File) {
        XSSFWorkbook().use { wb ->
            sections.forEachIndexed { sIdx, sec ->
                val safeName = sec.heading.replace(Regex("[\\\\/?*\\[\\]:]"), "_").take(28).ifBlank { "Sheet_${sIdx + 1}" }
                val finalName = if (wb.getSheet(safeName) != null) "${safeName.take(22)}_${sIdx + 1}" else safeName
                val sheet = wb.createSheet(finalName)
                val dataRows = if (sec.rows.isNotEmpty()) sec.rows else sec.lines.map { listOf(it) }
                dataRows.forEachIndexed { rIdx, rowValues ->
                    val row = sheet.createRow(rIdx)
                    rowValues.forEachIndexed { cIdx, cellVal ->
                        row.createCell(cIdx).setCellValue(cellVal)
                    }
                }
            }
            AtomicFileOperations.atomicWrite(outFile) { fos -> wb.write(fos) }
        }
    }

    /**
     * Pure OOXML ZIP+XML PPTX generator (zero java.awt dependencies so it never crashes on Android).
     */
    private fun writePptx(sections: List<DocSection>, outFile: File) {
        val slides = mutableListOf<Pair<String, List<String>>>()
        sections.forEach { sec ->
            val nonBlank = sec.lines.filter { it.isNotBlank() }
            val chunks = if (nonBlank.isEmpty()) listOf(emptyList()) else nonBlank.chunked(10)
            chunks.forEachIndexed { cIdx, chunk ->
                val title = if (chunks.size > 1) "${sec.heading} (${cIdx + 1})" else sec.heading
                slides += title to chunk
            }
        }
        if (slides.isEmpty()) slides += "Converted Presentation" to listOf("")

        fun xmlEsc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")

        AtomicFileOperations.atomicWrite(outFile) { fos ->
            ZipOutputStream(fos).use { zos ->
                fun putXml(name: String, content: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                val slideOverrides = slides.indices.joinToString("\n") { i ->
                    """<Override PartName="/ppt/slides/slide${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>"""
                }
                putXml(
                    "[Content_Types].xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>
  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>
  $slideOverrides
</Types>"""
                )

                putXml(
                    "_rels/.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""
                )

                val sldIdLst = slides.indices.joinToString("\n") { i ->
                    """<p:sldId id="${256 + i}" r:id="rId${i + 2}"/>"""
                }
                putXml(
                    "ppt/presentation.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>
  <p:sldIdLst>$sldIdLst</p:sldIdLst>
  <p:sldSz cx="12192000" cy="6858000"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""
                )

                val slideRels = slides.indices.joinToString("\n") { i ->
                    """<Relationship Id="rId${i + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${i + 1}.xml"/>"""
                }
                putXml(
                    "ppt/_rels/presentation.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>
  $slideRels
</Relationships>"""
                )

                putXml(
                    "ppt/slideMasters/slideMaster1.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""
                )

                putXml(
                    "ppt/slideMasters/_rels/slideMaster1.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
                )

                putXml(
                    "ppt/slideLayouts/slideLayout1.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""
                )

                putXml(
                    "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""
                )

                slides.forEachIndexed { idx, (title, lines) ->
                    val bodyParas = lines.joinToString("\n") { line ->
                        """<a:p><a:r><a:rPr lang="en-US" sz="1800"/><a:t>${xmlEsc(line)}</a:t></a:r></a:p>"""
                    }
                    putXml(
                        "ppt/slides/slide${idx + 1}.xml",
                        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="685800" y="457200"/><a:ext cx="10820400" cy="1000000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="2800" b="1"/><a:t>${xmlEsc(title)}</a:t></a:r></a:p></p:txBody>
      </p:sp>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="3" name="Content"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="685800" y="1600000"/><a:ext cx="10820400" cy="4800000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
        <p:txBody><a:bodyPr wrap="square"/><a:lstStyle/>$bodyParas</p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:sld>"""
                    )
                    putXml(
                        "ppt/slides/_rels/slide${idx + 1}.xml.rels",
                        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
                    )
                }
            }
        }
    }

    private fun resolveToReadableFile(context: Context, sourceUriOrPath: String): ResolvedDocSource =
        PdfToolsProcessor.resolveUriToReadableFile(context, sourceUriOrPath, "aerodocs_")

    private fun createOutputDocFile(base: String, ext: String): File {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val outDir = File(docsDir, "AeroFiles").apply { mkdirs() }
        return File(outDir, "${base}_${System.currentTimeMillis() % 100000}.$ext")
    }
}
