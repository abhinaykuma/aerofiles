package com.expressive.files.data

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.FormulaEvaluator
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.File
import java.io.FileInputStream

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
data class SpreadsheetData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val sheetNames: List<String> = emptyList(),
    val activeSheetIndex: Int = 0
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

    suspend fun loadSpreadsheet(
        filePath: String,
        sheetIndex: Int? = null
    ): Result<SpreadsheetData> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(filePath)
                if (file.name.endsWith(".csv", ignoreCase = true)) {
                    val lines = file.readLines().take(1500)
                    val parsed = lines.map { line -> parseCsvRow(line) }
                    val headers = parsed.firstOrNull() ?: emptyList()
                    val rows = if (parsed.size > 1) parsed.drop(1) else emptyList()
                    return@runCatching SpreadsheetData(headers, rows, listOf("CSV"), 0)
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
                        val sheetCount = wb.numberOfSheets.coerceAtLeast(1)
                        val sheetNames = (0 until wb.numberOfSheets).map { idx ->
                            wb.getSheetName(idx).ifBlank { "Sheet ${idx + 1}" }
                        }
                        val targetIdx = (sheetIndex ?: wb.activeSheetIndex).coerceIn(0, sheetCount - 1)
                        val sheet = wb.getSheetAt(targetIdx)
                        // Evaluate formulas so newly edited cells recalculate totals/marks even when
                        // the sender's editor didn't rewrite cached <v> XML values.
                        val evaluator = runCatching { wb.creationHelper.createFormulaEvaluator() }.getOrNull()
                        val allRows = mutableListOf<List<String>>()
                        val maxRow = sheet.lastRowNum.coerceAtMost(1500)
                        var maxCols = 0
                        for (r in 0..maxRow) {
                            val row = sheet.getRow(r) ?: continue
                            val lastCell = row.lastCellNum.toInt().coerceAtMost(64).coerceAtLeast(0)
                            maxCols = maxOf(maxCols, lastCell)
                            val values = (0 until lastCell).map { c ->
                                val cell = row.getCell(c)
                                formatCellSafe(cell, formatter, evaluator)
                            }
                            allRows += values
                        }
                        val normalized = allRows.map { r ->
                            if (r.size < maxCols) r + List(maxCols - r.size) { "" } else r
                        }
                        val headers = normalized.firstOrNull() ?: emptyList()
                        val rows = if (normalized.size > 1) normalized.drop(1) else emptyList()
                        SpreadsheetData(
                            headers = headers,
                            rows = rows,
                            sheetNames = sheetNames,
                            activeSheetIndex = targetIdx
                        )
                    }
                }
            }
        }

    private fun formatCellSafe(
        cell: Cell?,
        formatter: DataFormatter,
        evaluator: FormulaEvaluator?
    ): String {
        if (cell == null) return ""
        if (evaluator != null) {
            val evaluated = runCatching { formatter.formatCellValue(cell, evaluator) }.getOrNull()
            if (evaluated != null) return evaluated
        }
        return runCatching { formatter.formatCellValue(cell) }.getOrDefault("")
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
