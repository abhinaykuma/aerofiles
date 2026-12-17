package com.expressive.files.data

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

class ToolsProcessorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractPngFromIcoBytes_extractsLargestPngEntry() {
        val smallPng = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3, 4, 5, 6)
        val largePng = byteArrayOf(
            0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
            10, 11, 12, 13, 14, 15, 16, 17, 18, 19
        )
        val headerAndDirsSize = 6 + 2 * 16
        val firstOffset = headerAndDirsSize
        val secondOffset = firstOffset + smallPng.size

        val ico = ByteArrayOutputStream().apply {
            // ICONDIR: reserved=0, type=1, count=2
            write(byteArrayOf(0, 0, 1, 0, 2, 0))
            // Entry 0 (16x16 smallPng)
            write(byteArrayOf(16, 16, 0, 0, 1, 0, 32, 0))
            writeLeInt(this, smallPng.size)
            writeLeInt(this, firstOffset)
            // Entry 1 (0 -> 256x256 largePng)
            write(byteArrayOf(0, 0, 0, 0, 1, 0, 32, 0))
            writeLeInt(this, largePng.size)
            writeLeInt(this, secondOffset)
            write(smallPng)
            write(largePng)
        }.toByteArray()

        val extracted = ImageProcessor.extractPngFromIcoBytes(ico)
        assertNotNull(extracted)
        assertArrayEquals(largePng, extracted)
        assertNull(ImageProcessor.extractPngFromIcoBytes(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun selectWritableDir_skipsRegularFileAndPicksWritableFallbackDir() {
        val blockedByFile = tempFolder.newFile("not_a_dir")
        val writableFallback = tempFolder.newFolder("app_fallback")

        val chosen = ImageProcessor.selectWritableDir(listOf(blockedByFile, writableFallback))
        assertEquals(writableFallback.absolutePath, chosen?.absolutePath)
        assertTrue(ImageProcessor.isDirectoryWritable(writableFallback))
        assertFalse(ImageProcessor.isDirectoryWritable(blockedByFile))
    }

    @Test
    fun shouldPreservePngAlpha_keepsPngWhenAlphaPresentAndAllowsJpegForOpaqueDownscale() {
        assertTrue(DocsProcessor.shouldPreservePngAlpha(preferPng = true, hasAlpha = true, scale = 0.5f))
        assertTrue(DocsProcessor.shouldPreservePngAlpha(preferPng = true, hasAlpha = false, scale = 1.0f))
        assertFalse(DocsProcessor.shouldPreservePngAlpha(preferPng = true, hasAlpha = false, scale = 0.75f))
        assertFalse(DocsProcessor.shouldPreservePngAlpha(preferPng = false, hasAlpha = true, scale = 0.5f))
    }

    @Test
    fun docsRoundTrip_convertsDocxToXlsxAndPptxAndTxtCleanly() {
        val srcDocx = tempFolder.newFile("quarterly_report.docx")
        XWPFDocument().use { doc ->
            doc.createParagraph().createRun().setText("AeroFiles Q4 Report")
            val tbl = doc.createTable(2, 2)
            tbl.getRow(0)?.getCell(0)?.text = "Metric"
            tbl.getRow(0)?.getCell(1)?.text = "Value"
            tbl.getRow(1)?.getCell(0)?.text = "Latency < 5ms & Stable"
            tbl.getRow(1)?.getCell(1)?.text = "99.9%"
            FileOutputStream(srcDocx).use { doc.write(it) }
        }

        val sections = DocsProcessor.extractStructuredSections(srcDocx, "docx", srcDocx.name)
        assertEquals(1, sections.size)
        assertTrue(sections[0].lines.any { it.contains("AeroFiles Q4 Report") })
        assertTrue(sections[0].rows.any { row -> row.any { it.contains("99.9%") } })

        val outXlsx = tempFolder.newFile("converted.xlsx")
        DocsProcessor.writeXlsx(sections, outXlsx)
        FileInputStream(outXlsx).use { fis ->
            XSSFWorkbook(fis).use { wb ->
                assertEquals(1, wb.numberOfSheets)
                val sheet = wb.getSheetAt(0)
                assertEquals("Metric", sheet.getRow(0).getCell(0).stringCellValue)
                assertEquals("99.9%", sheet.getRow(1).getCell(1).stringCellValue)
            }
        }

        val outPptx = tempFolder.newFile("converted.pptx")
        DocsProcessor.writePptx(sections, outPptx)
        ZipFile(outPptx).use { zip ->
            val slideEntry = zip.getEntry("ppt/slides/slide1.xml")
            assertNotNull(slideEntry)
            val xml = zip.getInputStream(slideEntry).bufferedReader().readText()
            assertTrue(xml.contains("Latency &lt; 5ms &amp; Stable"))
            // Ensure XML parses cleanly with strict standard DOM parser
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xml.byteInputStream())
            assertTrue(doc.documentElement.textContent.contains("Latency < 5ms & Stable"))
        }

        val outTxt = tempFolder.newFile("converted.txt")
        DocsProcessor.writeTxt(sections, outTxt)
        val txt = outTxt.readText()
        assertTrue(txt.contains("AeroFiles Q4 Report"))
        assertTrue(txt.contains("99.9%"))
    }

    @Test
    fun detectExtensionFromMagic_identifiesPdfOoxmlHtmlAndText() {
        val pdfFile = tempFolder.newFile("no_ext_pdf").apply { writeText("%PDF-1.7\n%...") }
        val htmlFile = tempFolder.newFile("no_ext_html").apply { writeText("<!DOCTYPE html><html><body>Hi</body></html>") }
        val txtFile = tempFolder.newFile("no_ext_txt").apply { writeText("Plain notes file") }
        val pptxFile = tempFolder.newFile("no_ext_pptx").also { f ->
            ZipOutputStream(FileOutputStream(f)).use { zos ->
                zos.putNextEntry(ZipEntry("ppt/presentation.xml"))
                zos.write("<p:presentation/>".toByteArray())
                zos.closeEntry()
            }
        }

        assertEquals("pdf", PdfToolsProcessor.detectExtensionFromMagic(pdfFile))
        assertEquals("html", PdfToolsProcessor.detectExtensionFromMagic(htmlFile))
        assertEquals("txt", PdfToolsProcessor.detectExtensionFromMagic(txtFile))
        assertEquals("pptx", PdfToolsProcessor.detectExtensionFromMagic(pptxFile))
    }

    @Test
    fun pdfPasswordLockAndUnlock_roundTripsWith128BitProtection() {
        val lockedPdf = tempFolder.newFile("locked.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            val ap = AccessPermission()
            val policy = StandardProtectionPolicy("aero-secret", "aero-secret", ap).apply {
                encryptionKeyLength = 128
                permissions = ap
            }
            doc.protect(policy)
            doc.save(lockedPdf)
        }

        val wrongPassFailed = runCatching {
            PDDocument.load(lockedPdf, "wrong").use { }
        }.exceptionOrNull()
        assertTrue(wrongPassFailed is InvalidPasswordException)

        val unlockedPdf = tempFolder.newFile("unlocked.pdf")
        PDDocument.load(lockedPdf, "aero-secret").use { doc ->
            assertTrue(doc.isEncrypted)
            doc.isAllSecurityToBeRemoved = true
            doc.save(unlockedPdf)
        }

        PDDocument.load(unlockedPdf).use { doc ->
            assertFalse(doc.isEncrypted)
            assertEquals(1, doc.numberOfPages)
        }
    }

    private fun writeLeInt(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
