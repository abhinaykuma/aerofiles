package com.expressive.files.data

import kotlinx.coroutines.test.runTest
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream

class OfficeAndUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun loadSpreadsheet_evaluatesStaleFormulaMarksAndRespectsActiveSheet() = runTest {
        val file = tempFolder.newFile("marks_updated.xls")
        HSSFWorkbook().use { wb ->
            val oldSheet = wb.createSheet("Term 1 Old")
            oldSheet.createRow(0).createCell(0).setCellValue("Student")
            oldSheet.getRow(0).createCell(1).setCellValue("Total")
            oldSheet.createRow(1).createCell(0).setCellValue("Asha")
            oldSheet.getRow(1).createCell(1).setCellValue(50.0)

            val updatedSheet = wb.createSheet("Updated Marks")
            val hdr = updatedSheet.createRow(0)
            hdr.createCell(0).setCellValue("Part A")
            hdr.createCell(1).setCellValue("Part B")
            hdr.createCell(2).setCellValue("Total")

            val row = updatedSheet.createRow(1)
            row.createCell(0).setCellValue(40.0)
            row.createCell(1).setCellValue(55.0)
            val formulaCell = row.createCell(2)
            formulaCell.cellFormula = "SUM(A2:B2)"

            wb.setActiveSheet(1)
            FileOutputStream(file).use { out -> wb.write(out) }
        }

        val activeResult = OfficeDocumentEngine.loadSpreadsheet(file.absolutePath)
        assertTrue(activeResult.isSuccess)
        val activeSheetData = activeResult.getOrThrow()
        assertEquals(listOf("Term 1 Old", "Updated Marks"), activeSheetData.sheetNames)
        assertEquals(1, activeSheetData.activeSheetIndex)
        assertEquals(listOf("40", "55", "95"), activeSheetData.rows.first())

        val firstSheetResult = OfficeDocumentEngine.loadSpreadsheet(file.absolutePath, sheetIndex = 0)
        assertTrue(firstSheetResult.isSuccess)
        assertEquals(0, firstSheetResult.getOrThrow().activeSheetIndex)
        assertEquals(listOf("Asha", "50"), firstSheetResult.getOrThrow().rows.first())
    }

    @Test
    fun formattersAndClassifier_produceConsistentResults() {
        assertEquals("Just now", DateFormatUtils.formatRelativeDate(System.currentTimeMillis()))
        assertEquals("500 KB", DateFormatUtils.formatCompactKbLabel(500))
        assertEquals("2 MB", DateFormatUtils.formatCompactKbLabel(2048))
        assertEquals(FileCategory.IMAGES, FileOpener.resolveCategory("photo_no_ext", "image/jpeg"))
        assertEquals(FileCategory.PDFS, FileOpener.resolveCategory("scan.PDF"))
        assertEquals(FileCategory.EXCEL, FileOpener.resolveCategory("marks.XLSX"))
    }
}
