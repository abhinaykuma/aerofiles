package com.expressive.files.data

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@Immutable
data class WordParagraphBlock(
    val index: Int,
    val text: String,
    val isHeading: Boolean = false,
    val isBullet: Boolean = false,
    val alignment: String = "LEFT",
    val fontSizeSp: Int = 15,
    val colorHex: String = "000000"
)

@Immutable
data class PptSlideData(
    val slideNumber: Int,
    val title: String,
    val bodyLines: List<String>
)

@Immutable
data class SpreadsheetData(
    val headers: List<String>,
    val rows: List<List<String>>
)

/**
 * Office document reader & lightweight editor powered by Apache POI (poi-ooxml) + CSV.
 */
object OfficeDocumentEngine {

    private fun configureStaxForAndroid() {
        runCatching {
            System.setProperty("org.apache.poi.javax.xml.stream.XMLInputFactory", "com.fasterxml.aalto.stax.InputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLOutputFactory", "com.fasterxml.aalto.stax.OutputFactoryImpl")
            System.setProperty("org.apache.poi.javax.xml.stream.XMLEventFactory", "com.fasterxml.aalto.stax.EventFactoryImpl")
        }
    }

    suspend fun loadWordParagraphs(filePath: String): Result<List<WordParagraphBlock>> =
        withContext(Dispatchers.IO) {
            runCatching {
                configureStaxForAndroid()
                val file = File(filePath)
                if (!file.name.endsWith(".docx", ignoreCase = true)) {
                    throw IllegalStateException("Inline Word editor supports .docx (tap Open With for .doc)")
                }
                FileInputStream(file).use { fis ->
                    XWPFDocument(fis).use { doc ->
                        doc.paragraphs.mapIndexed { idx, p ->
                            val run = p.runs.firstOrNull()
                            val size = run?.fontSizeAsDouble?.toInt()?.coerceIn(11, 32) ?: 15
                            val color = run?.color ?: "000000"
                            val style = p.style ?: ""
                            WordParagraphBlock(
                                index = idx,
                                text = p.text,
                                isHeading = style.contains("Heading", ignoreCase = true) || size >= 20,
                                isBullet = p.numID != null,
                                alignment = p.alignment.name,
                                fontSizeSp = size,
                                colorHex = color
                            )
                        }
                    }
                }
            }
        }

    suspend fun saveWordParagraphs(
        filePath: String,
        blocks: List<WordParagraphBlock>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            configureStaxForAndroid()
            val file = File(filePath)
            val doc = if (file.exists() && file.name.endsWith(".docx", ignoreCase = true)) {
                FileInputStream(file).use { XWPFDocument(it) }
            } else {
                XWPFDocument()
            }
            doc.use { document ->
                while (document.paragraphs.isNotEmpty()) {
                    document.removeBodyElement(0)
                }
                blocks.forEach { block ->
                    val p = document.createParagraph()
                    p.alignment = runCatching { ParagraphAlignment.valueOf(block.alignment) }
                        .getOrDefault(ParagraphAlignment.LEFT)
                    val run = p.createRun()
                    val prefix = if (block.isBullet && !block.text.startsWith("• ")) "• " else ""
                    run.setText(prefix + block.text)
                    run.fontSize = if (block.isHeading) block.fontSizeSp.coerceAtLeast(20) else block.fontSizeSp
                    run.isBold = block.isHeading
                    run.color = block.colorHex
                }
                FileOutputStream(file).use { fos -> document.write(fos) }
            }
        }
    }

    suspend fun loadPptSlides(filePath: String): Result<List<PptSlideData>> =
        withContext(Dispatchers.IO) {
            runCatching {
                configureStaxForAndroid()
                val file = File(filePath)
                if (!file.name.endsWith(".pptx", ignoreCase = true)) {
                    throw IllegalStateException("Inline Slide editor supports .pptx (tap Open With for .ppt)")
                }
                FileInputStream(file).use { fis ->
                    XMLSlideShow(fis).use { ppt ->
                        ppt.slides.mapIndexed { idx, slide ->
                            val texts = slide.shapes
                                .filterIsInstance<XSLFTextShape>()
                                .mapNotNull { shape -> shape.text?.trim()?.takeIf { it.isNotEmpty() } }
                            PptSlideData(
                                slideNumber = idx + 1,
                                title = texts.firstOrNull() ?: "Slide ${idx + 1}",
                                bodyLines = if (texts.size > 1) texts.drop(1) else emptyList()
                            )
                        }
                    }
                }
            }
        }

    suspend fun updatePptSlideText(
        filePath: String,
        slideIndex: Int,
        newTitle: String,
        newBodyText: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            configureStaxForAndroid()
            val file = File(filePath)
            FileInputStream(file).use { fis ->
                XMLSlideShow(fis).use { ppt ->
                    val slide = ppt.slides.getOrNull(slideIndex)
                        ?: throw IllegalStateException("Slide not found")
                    val textShapes = slide.shapes.filterIsInstance<XSLFTextShape>()
                    if (textShapes.isNotEmpty()) {
                        textShapes[0].text = newTitle
                        if (textShapes.size > 1) {
                            textShapes[1].text = newBodyText
                        } else if (newBodyText.isNotBlank()) {
                            val box = slide.createTextBox()
                            box.text = newBodyText
                        }
                    } else {
                        val box = slide.createTextBox()
                        box.text = "$newTitle\n$newBodyText".trim()
                    }
                    FileOutputStream(file).use { fos -> ppt.write(fos) }
                }
            }
        }
    }

    suspend fun loadSpreadsheet(filePath: String): Result<SpreadsheetData> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(filePath)
                if (file.name.endsWith(".csv", ignoreCase = true)) {
                    val lines = file.readLines().take(200)
                    val parsed = lines.map { line -> parseCsvRow(line) }
                    val headers = parsed.firstOrNull() ?: emptyList()
                    val rows = if (parsed.size > 1) parsed.drop(1) else emptyList()
                    return@runCatching SpreadsheetData(headers, rows)
                }
                configureStaxForAndroid()
                val formatter = DataFormatter()
                FileInputStream(file).use { fis ->
                    val workbook = if (file.name.endsWith(".xls", ignoreCase = true) &&
                        !com.expressive.files.ui.components.WordDocumentParser.isZipHeader(file)
                    ) {
                        HSSFWorkbook(fis)
                    } else {
                        WorkbookFactory.create(fis)
                    }
                    workbook.use { wb ->
                        val sheet = wb.getSheetAt(0)
                        val allRows = mutableListOf<List<String>>()
                        val maxRow = sheet.lastRowNum.coerceAtMost(200)
                        var maxCols = 0
                        for (r in 0..maxRow) {
                            val row = sheet.getRow(r) ?: continue
                            val lastCell = row.lastCellNum.toInt().coerceAtMost(24).coerceAtLeast(0)
                            maxCols = maxOf(maxCols, lastCell)
                            val values = (0 until lastCell).map { c ->
                                val cell = row.getCell(c)
                                if (cell == null) "" else formatter.formatCellValue(cell)
                            }
                            allRows += values
                        }
                        val normalized = allRows.map { r ->
                            if (r.size < maxCols) r + List(maxCols - r.size) { "" } else r
                        }
                        val headers = normalized.firstOrNull() ?: emptyList()
                        val rows = if (normalized.size > 1) normalized.drop(1) else emptyList()
                        SpreadsheetData(headers, rows)
                    }
                }
            }
        }

    private fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result += sb.toString().trim()
                    sb.clear()
                }
                else -> sb.append(ch)
            }
        }
        result += sb.toString().trim()
        return result
    }
}
