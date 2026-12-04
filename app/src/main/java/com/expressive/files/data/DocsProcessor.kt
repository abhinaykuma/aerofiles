package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.expressive.files.ui.components.PowerPointParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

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

private data class DocSection(
    val heading: String,
    val lines: List<String>,
    val rows: List<List<String>> = emptyList()
)

/**
 * Production on-device Documents Engine:
 * - Docs Converter: PDF <-> Word (.docx), PPT (.pptx), Excel (.xlsx), TXT
 * - Docs Compressor: PDF, Excel (.xlsx), PPT (.pptx) to target KB size
 * - PDF Password Manager: Add password encryption & verify+remove PDF password
 */
object DocsProcessor {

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
                val (tempFile, displayName, ext, isTemp) = resolveToReadableFile(context, sourceUriOrPath)
                try {
                    val size = tempFile.length()
                    val summary = when (ext) {
                        "pdf" -> {
                            runCatching {
                                ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                    PdfRenderer(pfd).use { r -> "${r.pageCount} page(s)" }
                                }
                            }.getOrElse { "Encrypted or protected PDF" }
                        }
                        "pptx", "ppt" -> {
                            runCatching {
                                val deck = PowerPointParser.parsePresentation(tempFile.absolutePath)
                                "${deck.slides.size} slide(s)"
                            }.getOrElse { "Presentation" }
                        }
                        "xlsx", "xls", "csv" -> "Spreadsheet"
                        "docx", "doc" -> "Word document"
                        else -> "Text document"
                    }
                    DocSourceInfo(
                        sourceUriOrPath = sourceUriOrPath,
                        displayName = displayName,
                        ext = ext,
                        sizeBytes = size,
                        summaryLabel = summary
                    )
                } finally {
                    if (isTemp) tempFile.delete()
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
            val (srcFile, displayName, srcExt, isTemp) = resolveToReadableFile(context, sourceUriOrPath)
            val origBytes = srcFile.length()
            val baseName = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "doc" }

            try {
                val sections = extractStructuredSections(context, srcFile, srcExt, displayName)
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
                    detailLabel = "${srcExt.uppercase()} → ${targetFormat.label} (${sections.size} section(s))"
                )
            } finally {
                if (isTemp) srcFile.delete()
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
            val (srcFile, displayName, ext, isTemp) = resolveToReadableFile(context, sourceUriOrPath)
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
                    "pptx", "xlsx" -> compressOoxmlZipToTarget(srcFile, outFile, targetBytes)
                }

                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Target ${targetKb} KB • Saved ${formatFileSize((origBytes - outFile.length()).coerceAtLeast(0L))}"
                )
            } finally {
                if (isTemp) srcFile.delete()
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
            val (srcFile, displayName, ext, isTemp) = resolveToReadableFile(context, sourceUriOrPath)
            if (ext != "pdf") throw IllegalStateException("Select a PDF file to lock")
            val origBytes = srcFile.length()
            val baseName = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "document" }

            try {
                val outFile = createOutputDocFile("${baseName}_locked", "pdf")
                val doc = try {
                    PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly())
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
                    pdf.save(outFile)
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Protected with 128-bit PDF password encryption"
                )
            } finally {
                if (isTemp) srcFile.delete()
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
            val (srcFile, displayName, ext, isTemp) = resolveToReadableFile(context, sourceUriOrPath)
            if (ext != "pdf") throw IllegalStateException("Select a PDF file to unlock")
            val origBytes = srcFile.length()
            val baseName = displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "document" }

            try {
                val outFile = createOutputDocFile("${baseName}_unlocked", "pdf")
                val doc = try {
                    PDDocument.load(srcFile, password, MemoryUsageSetting.setupTempFileOnly())
                } catch (_: InvalidPasswordException) {
                    throw IllegalStateException("Incorrect PDF password. Please check and try again.")
                }
                doc.use { pdf ->
                    pdf.isAllSecurityToBeRemoved = true
                    pdf.save(outFile)
                }
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), null, null)
                DocProcessResult(
                    outputFile = outFile,
                    originalBytes = origBytes,
                    outputBytes = outFile.length(),
                    detailLabel = "Password protection removed permanently"
                )
            } finally {
                if (isTemp) srcFile.delete()
            }
        }
    }

    /**
     * Built-in Document Scanner OCR:
     * Runs on-device ML Kit Text Recognition on each scanned page, overlays an invisible
     * searchable text layer onto the PDF (RenderingMode.NEITHER), and exports the extracted text.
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

            val pageBitmaps = mutableListOf<Bitmap>()
            pageImageUris.forEach { uri ->
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { pageBitmaps += it }
                }
            }
            if (pageBitmaps.isEmpty() && fallbackPdfUri != null) {
                context.contentResolver.openFileDescriptor(fallbackPdfUri, "r")?.use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        for (i in 0 until renderer.pageCount.coerceAtMost(20)) {
                            renderer.openPage(i).use { p ->
                                val bmp = Bitmap.createBitmap(
                                    (p.width * 2).coerceAtMost(1800),
                                    (p.height * 2).coerceAtMost(2400),
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                pageBitmaps += bmp
                            }
                        }
                    }
                }
            }

            if (pageBitmaps.isEmpty()) {
                throw IllegalStateException("No scanned pages found")
            }

            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val ocrTextBuilder = StringBuilder()

            PDDocument().use { pdfDoc ->
                pageBitmaps.forEachIndexed { idx, bmp ->
                    val recognized: Text? = runCatching { recognizeBitmapText(recognizer, bmp) }.getOrNull()
                    val pageText = recognized?.text?.trim().orEmpty()
                    if (pageText.isNotEmpty()) {
                        if (ocrTextBuilder.isNotEmpty()) ocrTextBuilder.append("\n\n--- Page ${idx + 1} ---\n")
                        ocrTextBuilder.append(pageText)
                    }

                    val pageRect = PDRectangle(595f, (595f * bmp.height / bmp.width.coerceAtLeast(1)).coerceIn(400f, 920f))
                    val page = PDPage(pageRect)
                    pdfDoc.addPage(page)

                    val pdImage = JPEGFactory.createFromImage(pdfDoc, bmp, 0.88f)
                    PDPageContentStream(pdfDoc, page).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, pageRect.width, pageRect.height)

                        // Embed invisible searchable text layer directly aligned with OCR line coordinates
                        if (recognized != null && recognized.textBlocks.isNotEmpty()) {
                            val sx = pageRect.width / bmp.width.coerceAtLeast(1).toFloat()
                            val sy = pageRect.height / bmp.height.coerceAtLeast(1).toFloat()
                            cs.setRenderingMode(RenderingMode.NEITHER)
                            recognized.textBlocks.forEach { block ->
                                block.lines.forEach { line ->
                                    val safeStr = sanitizeWinAnsi(line.text)
                                    val box = line.boundingBox
                                    if (safeStr.isNotBlank() && box != null) {
                                        val xPt = (box.left * sx).coerceIn(4f, pageRect.width - 20f)
                                        val yPt = (pageRect.height - box.bottom * sy).coerceIn(8f, pageRect.height - 8f)
                                        val fontSz = (box.height() * sy).coerceIn(7f, 24f)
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
                    }
                    bmp.recycle()
                }
                pdfDoc.save(outPdf)
            }

            val fullText = ocrTextBuilder.toString().trim()
            if (fullText.isNotEmpty()) {
                val txtOut = File(outDir, "${outPdf.nameWithoutExtension}.txt")
                txtOut.writeText(fullText, Charsets.UTF_8)
                MediaScannerConnection.scanFile(context, arrayOf(outPdf.absolutePath, txtOut.absolutePath), null, null)
            } else {
                MediaScannerConnection.scanFile(context, arrayOf(outPdf.absolutePath), null, null)
            }

            outPdf to fullText
        }
    }

    private suspend fun recognizeBitmapText(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): Text = suspendCancellableCoroutine { cont ->
        val img = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(img)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { err ->
                if (cont.isActive) cont.resumeWithException(err)
            }
    }

    private fun sanitizeWinAnsi(input: String): String =
        input.map { ch -> if (ch.code in 32..126) ch else ' ' }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun compressPdfToTarget(context: Context, srcFile: File, outFile: File, targetBytes: Long) {
        // Attempt 1: Lossless PDFBox re-save (removes redundant unused structures cleanly)
        val losslessAttempt = runCatching {
            PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                doc.documentInformation.title = doc.documentInformation.title ?: ""
                doc.save(outFile)
            }
            outFile.length() <= targetBytes
        }.getOrDefault(false)
        if (losslessAttempt) return

        // Attempt 2: Rasterize & adaptive JPEG scale + quality compression to satisfy exact Target KB
        ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val pageCount = renderer.pageCount.coerceAtLeast(1)
                val scales = listOf(1.0f, 0.78f, 0.60f, 0.45f, 0.34f, 0.26f)
                val qualities = listOf(82, 65, 48, 34, 24)
                var bestBytes: ByteArray? = null

                for (scale in scales) {
                    var foundWithinBudget = false
                    for (q in qualities) {
                        val doc = PdfDocument()
                        for (i in 0 until pageCount) {
                            renderer.openPage(i).use { page ->
                                val w = (page.width * scale).toInt().coerceIn(220, 1400)
                                val h = (page.height * scale).toInt().coerceIn(280, 1900)
                                val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                rawBmp.eraseColor(Color.WHITE)
                                page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val jpgBytes = ByteArrayOutputStream().use { baos ->
                                    rawBmp.compress(Bitmap.CompressFormat.JPEG, q, baos)
                                    baos.toByteArray()
                                }
                                rawBmp.recycle()

                                val jpgBmp = BitmapFactory.decodeByteArray(jpgBytes, 0, jpgBytes.size)
                                val pdfPage = doc.startPage(PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create())
                                if (jpgBmp != null) {
                                    pdfPage.canvas.drawBitmap(
                                        jpgBmp,
                                        null,
                                        android.graphics.Rect(0, 0, page.width, page.height),
                                        Paint(Paint.FILTER_BITMAP_FLAG)
                                    )
                                    jpgBmp.recycle()
                                }
                                doc.finishPage(pdfPage)
                            }
                        }
                        val candidate = ByteArrayOutputStream().use { baos ->
                            doc.writeTo(baos)
                            doc.close()
                            baos.toByteArray()
                        }
                        if (bestBytes == null || candidate.size < bestBytes.size) {
                            bestBytes = candidate
                        }
                        if (candidate.size <= targetBytes) {
                            bestBytes = candidate
                            foundWithinBudget = true
                            break
                        }
                    }
                    if (foundWithinBudget) break
                }

                FileOutputStream(outFile).use { it.write(bestBytes ?: srcFile.readBytes()) }
            }
        }
    }

    private fun compressOoxmlZipToTarget(srcFile: File, outFile: File, targetBytes: Long) {
        val passes = listOf(
            1.0f to 80,
            0.75f to 65,
            0.55f to 48,
            0.40f to 34
        )
        var bestBytes: ByteArray? = null

        ZipFile(srcFile).use { zip ->
            val entries = zip.entries().toList()
            for ((imgScale, jpegQuality) in passes) {
                val candidate = ByteArrayOutputStream().use { baos ->
                    ZipOutputStream(baos).use { zos ->
                        zos.setLevel(Deflater.BEST_COMPRESSION)
                        for (entry in entries) {
                            val name = entry.name
                            if (name.startsWith("docProps/thumbnail", ignoreCase = true)) continue
                            val data = zip.getInputStream(entry).use { it.readBytes() }
                            val lower = name.lowercase()
                            val isCompressibleMedia = (lower.startsWith("ppt/media/") || lower.startsWith("xl/media/")) &&
                                (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp"))
                            val finalData = if (isCompressibleMedia) {
                                reencodeMediaBytes(data, lower.endsWith(".png"), imgScale, jpegQuality)
                            } else {
                                data
                            }
                            zos.putNextEntry(ZipEntry(name))
                            zos.write(finalData)
                            zos.closeEntry()
                        }
                    }
                    baos.toByteArray()
                }
                if (bestBytes == null || candidate.size < bestBytes.size) {
                    bestBytes = candidate
                }
                if (candidate.size <= targetBytes) break
            }
        }
        FileOutputStream(outFile).use { it.write(bestBytes ?: srcFile.readBytes()) }
    }

    private fun reencodeMediaBytes(raw: ByteArray, preferPngIfSmall: Boolean, scale: Float, quality: Int): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return raw
        val targetW = (bmp.width * scale).toInt().coerceAtLeast(48)
        val targetH = (bmp.height * scale).toInt().coerceAtLeast(48)
        val working = if (targetW < bmp.width || targetH < bmp.height) {
            Bitmap.createScaledBitmap(bmp, targetW, targetH, true).also { bmp.recycle() }
        } else {
            bmp
        }
        val encoded = ByteArrayOutputStream().use { baos ->
            val fmt = if (preferPngIfSmall && scale >= 0.99f) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            working.compress(fmt, quality, baos)
            baos.toByteArray()
        }
        working.recycle()
        return if (encoded.size < raw.size) encoded else raw
    }

    private fun extractStructuredSections(
        context: Context,
        srcFile: File,
        ext: String,
        displayName: String
    ): List<DocSection> {
        return when (ext) {
            "pdf" -> {
                PDDocument.load(srcFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val stripper = PDFTextStripper()
                    val pages = doc.numberOfPages.coerceAtMost(60)
                    (1..pages).mapNotNull { pageIdx ->
                        stripper.startPage = pageIdx
                        stripper.endPage = pageIdx
                        val raw = stripper.getText(doc).orEmpty()
                        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        val rows = lines.map { line ->
                            if (line.contains('\t')) line.split('\t').map { it.trim() }
                            else line.split(Regex("\\s{2,}")).map { it.trim() }
                        }
                        if (lines.isEmpty()) null else DocSection("Page $pageIdx", lines, rows)
                    }
                }
            }
            "docx" -> {
                FileInputStream(srcFile).use { fis ->
                    XWPFDocument(fis).use { doc ->
                        val lines = doc.paragraphs.mapNotNull { p -> p.text?.trim()?.takeIf { it.isNotEmpty() } }
                        val tableRows = doc.tables.flatMap { tbl ->
                            tbl.rows.map { r -> r.tableCells.map { it.text.trim() } }
                        }
                        listOf(
                            DocSection(
                                heading = displayName.substringBeforeLast('.'),
                                lines = lines,
                                rows = if (tableRows.isNotEmpty()) tableRows else lines.map { listOf(it) }
                            )
                        )
                    }
                }
            }
            "doc" -> {
                FileInputStream(srcFile).use { fis ->
                    HWPFDocument(fis).use { doc ->
                        val extractor = WordExtractor(doc)
                        val lines = extractor.paragraphText.map { it.trim() }.filter { it.isNotEmpty() }
                        listOf(DocSection(displayName.substringBeforeLast('.'), lines, lines.map { listOf(it) }))
                    }
                }
            }
            "pptx", "ppt" -> {
                val deck = PowerPointParser.parsePresentation(srcFile.absolutePath)
                deck.slides.map { s ->
                    val body = s.bodyBlocks.map { it.text.trim() }.filter { it.isNotEmpty() }
                    val allLines = body + s.tables.flatten().map { row -> row.joinToString(" | ") }
                    val rows = listOf(listOf(s.title)) + body.map { listOf(it) } + s.tables.flatten()
                    DocSection(
                        heading = s.title.ifBlank { "Slide ${s.index}" },
                        lines = allLines,
                        rows = rows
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
                            val maxR = sheet.lastRowNum.coerceAtMost(350)
                            for (r in 0..maxR) {
                                val row = sheet.getRow(r) ?: continue
                                val lastC = row.lastCellNum.toInt().coerceAtMost(24).coerceAtLeast(0)
                                val vals = (0 until lastC).map { c ->
                                    row.getCell(c)?.let { formatter.formatCellValue(it).trim() } ?: ""
                                }
                                if (vals.any { it.isNotEmpty() }) rows += vals
                            }
                            if (rows.isEmpty()) null
                            else DocSection(
                                heading = sheet.sheetName.ifBlank { "Sheet ${sIdx + 1}" },
                                lines = rows.map { r -> r.filter { it.isNotEmpty() }.joinToString("  |  ") },
                                rows = rows
                            )
                        }
                    }
                }
            }
            "csv" -> {
                val rows = srcFile.readLines().take(400).filter { it.isNotBlank() }.map { line ->
                    line.split(',').map { it.trim().removeSurrounding("\"") }
                }
                listOf(DocSection(displayName.substringBeforeLast('.'), rows.map { it.joinToString("  |  ") }, rows))
            }
            else -> {
                val lines = srcFile.readLines().take(1200)
                listOf(
                    DocSection(
                        heading = displayName.substringBeforeLast('.'),
                        lines = lines.filter { it.isNotBlank() },
                        rows = lines.filter { it.isNotBlank() }.map { line ->
                            if (line.contains('\t')) line.split('\t')
                            else if (line.contains(',')) line.split(',')
                            else listOf(line)
                        }
                    )
                )
            }
        }
    }

    private fun writeTxt(sections: List<DocSection>, outFile: File) {
        val text = buildString {
            sections.forEachIndexed { idx, s ->
                if (idx > 0) appendLine()
                appendLine("=== ${s.heading} ===")
                s.lines.forEach { appendLine(it) }
            }
        }
        outFile.writeText(text, Charsets.UTF_8)
    }

    private fun writePdf(sections: List<DocSection>, outFile: File) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 44f
        val contentWidth = (pageWidth - margin * 2).toInt()

        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#182032")
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#242936")
            textSize = 11f
        }

        val doc = PdfDocument()
        var pageNum = 1
        var currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = currentPage.canvas
        var y = margin

        fun newPage() {
            doc.finishPage(currentPage)
            pageNum++
            currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = currentPage.canvas
            y = margin
        }

        fun drawTextBlock(text: String, paint: TextPaint, extraAfter: Float) {
            if (text.isBlank()) return
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.15f)
                .build()
            if (y + layout.height > pageHeight - margin) {
                newPage()
            }
            canvas.save()
            canvas.translate(margin, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + extraAfter
        }

        sections.forEachIndexed { idx, section ->
            if (idx > 0 && y > pageHeight * 0.72f) newPage()
            drawTextBlock(section.heading, headingPaint, 8f)
            section.lines.forEach { line ->
                drawTextBlock(line, bodyPaint, 5f)
            }
            y += 10f
        }

        doc.finishPage(currentPage)
        FileOutputStream(outFile).use { fos -> doc.writeTo(fos) }
        doc.close()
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

                sec.lines.forEach { line ->
                    val p = docx.createParagraph()
                    val r = p.createRun()
                    r.setText(line)
                    r.fontSize = 11
                }
            }
            FileOutputStream(outFile).use { fos -> docx.write(fos) }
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
            FileOutputStream(outFile).use { fos -> wb.write(fos) }
        }
    }

    /**
     * Pure OOXML ZIP+XML PPTX generator (zero java.awt dependencies so it never crashes on Android).
     */
    private fun writePptx(sections: List<DocSection>, outFile: File) {
        // Split very long sections cleanly into readable 10-line slides
        val slides = mutableListOf<Pair<String, List<String>>>()
        sections.forEach { sec ->
            val chunks = if (sec.lines.isEmpty()) listOf(emptyList()) else sec.lines.chunked(10)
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

        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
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

    private data class ResolvedDocFile(
        val file: File,
        val displayName: String,
        val ext: String,
        val isTemp: Boolean
    )

    private fun resolveToReadableFile(context: Context, sourceUriOrPath: String): ResolvedDocFile {
        if (!sourceUriOrPath.startsWith("content://")) {
            val f = File(sourceUriOrPath)
            if (!f.exists()) throw IllegalStateException("Selected document file not found")
            return ResolvedDocFile(f, f.name, f.extension.lowercase(), false)
        }

        val uri = Uri.parse(sourceUriOrPath)
        var resolvedName: String? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) resolvedName = c.getString(0)
            }
        }
        val displayName = resolvedName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val tempFile = File.createTempFile("aerodocs_", ".${ext.ifBlank { "tmp" }}", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot read selected document")

        return ResolvedDocFile(tempFile, displayName, ext, true)
    }

    private fun createOutputDocFile(base: String, ext: String): File {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val outDir = File(docsDir, "AeroFiles").apply { mkdirs() }
        return File(outDir, "${base}_${System.currentTimeMillis() % 100000}.$ext")
    }
}
