package com.expressive.files.data

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.FormulaError
import org.apache.poi.ss.usermodel.FormulaEvaluator
import org.apache.poi.ss.usermodel.Sheet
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
    val activeSheetIndex: Int = 0,
    val usedCachedFormulaFallback: Boolean = false
)

/**
 * Office document reader powered by Apache POI (poi-ooxml) + CSV.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object OfficeDocumentEngine {

    const val MAX_FORMULA_EVAL_FILE_BYTES: Long = 5L * 1024L * 1024L
    const val MAX_FORMULA_EVAL_CELLS: Int = 10_000

    private val excelDispatcher = Dispatchers.IO.limitedParallelism(2)

    fun shouldEvaluateFormulas(fileSizeBytes: Long, populatedCells: Int): Boolean =
        fileSizeBytes <= MAX_FORMULA_EVAL_FILE_BYTES && populatedCells <= MAX_FORMULA_EVAL_CELLS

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
        withContext(excelDispatcher) {
            try {
                coroutineContext.ensureActive()
                val file = File(filePath)
                if (file.name.endsWith(".csv", ignoreCase = true)) {
                    val parsed = file.bufferedReader().useLines { lines ->
                        lines.take(1500).map { parseCsvRow(it) }.toList()
                    }
                    val headers = parsed.firstOrNull() ?: emptyList()
                    val rows = if (parsed.size > 1) parsed.drop(1) else emptyList()
                    return@withContext Result.success(SpreadsheetData(headers, rows, listOf("CSV"), 0))
                }
                val fileSizeBytes = file.length()
                configureStaxForAndroid()
                val formatter = DataFormatter()
                coroutineContext.ensureActive()
                val workbook = if (file.name.endsWith(".xls", ignoreCase = true) &&
                    !com.expressive.files.ui.components.WordDocumentParser.isZipHeader(file)
                ) {
                    FileInputStream(file).use { HSSFWorkbook(it) }
                } else {
                    WorkbookFactory.create(file, null, true)
                }
                workbook.use { wb ->
                    coroutineContext.ensureActive()
                    val sheetCount = wb.numberOfSheets.coerceAtLeast(1)
                    val sheetNames = (0 until wb.numberOfSheets).map { idx ->
                        wb.getSheetName(idx).ifBlank { "Sheet ${idx + 1}" }
                    }
                    val targetIdx = (sheetIndex ?: wb.activeSheetIndex).coerceIn(0, sheetCount - 1)
                    val sheet = wb.getSheetAt(targetIdx)
                    val populatedCells = countPopulatedCellsUpToLimit(sheet, MAX_FORMULA_EVAL_CELLS + 1)
                    val evaluateFormulas = shouldEvaluateFormulas(fileSizeBytes, populatedCells)
                    // Evaluate formulas only under 5 MB and 10,000 populated cells; larger workbooks
                    // fall back cleanly to cached formula values without risking OOM/ANR.
                    val evaluator = if (evaluateFormulas) {
                        runCatching { wb.creationHelper.createFormulaEvaluator() }.getOrNull()
                    } else {
                        null
                    }
                    val allRows = mutableListOf<List<String>>()
                    val maxRow = sheet.lastRowNum.coerceAtMost(1500)
                    var maxCols = 0
                    for (r in 0..maxRow) {
                        coroutineContext.ensureActive()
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
                    Result.success(
                        SpreadsheetData(
                            headers = headers,
                            rows = rows,
                            sheetNames = sheetNames,
                            activeSheetIndex = targetIdx,
                            usedCachedFormulaFallback = !evaluateFormulas
                        )
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private fun countPopulatedCellsUpToLimit(sheet: Sheet, stopAfter: Int): Int {
        var total = 0
        val iter = sheet.rowIterator()
        while (iter.hasNext()) {
            total += iter.next().physicalNumberOfCells
            if (total >= stopAfter) return total
        }
        return total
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
        if (cell.cellType == CellType.FORMULA) {
            return formatCachedFormulaValue(cell, formatter)
        }
        return runCatching { formatter.formatCellValue(cell) }.getOrDefault("")
    }

    private fun formatCachedFormulaValue(cell: Cell, formatter: DataFormatter): String = runCatching {
        when (cell.cachedFormulaResultType) {
            CellType.NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    DateFormatUtils.formatShortDate(cell.dateCellValue.time)
                } else {
                    val style = cell.cellStyle
                    formatter.formatRawCellContents(
                        cell.numericCellValue,
                        style?.dataFormat?.toInt() ?: 0,
                        style?.dataFormatString ?: "General"
                    )
                }
            }
            CellType.STRING -> cell.stringCellValue.orEmpty()
            CellType.BOOLEAN -> cell.booleanCellValue.toString()
            CellType.ERROR -> runCatching { FormulaError.forInt(cell.errorCellValue.toInt()).string }.getOrDefault("#ERR")
            else -> ""
        }
    }.getOrDefault("")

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
