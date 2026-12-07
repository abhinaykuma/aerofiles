package com.expressive.files.domain.fileops

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class AtomicFileOperationsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun atomicWrite_preservesValidPayloadAndCleansTmp_evenWhenCallerClosesStream() {
        val target = File(tempFolder.root, "nested/output.zip")

        AtomicFileOperations.atomicWrite(target) { os ->
            // Simulates ZipOutputStream.use / PDFMergerUtility closing passed stream before fd.sync()
            ZipOutputStream(os).use { zos ->
                zos.putNextEntry(ZipEntry("hello.txt"))
                zos.write("AeroFiles-v2.6".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }

        assertTrue(target.exists())
        ZipFile(target).use { zip ->
            val entry = zip.getEntry("hello.txt")
            val content = zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
            assertEquals("AeroFiles-v2.6", content)
        }
        val leftoverTmp = target.parentFile?.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue(leftoverTmp.isEmpty())
    }

    @Test
    fun atomicWrite_preservesOriginalTargetOnFailure() {
        val target = tempFolder.newFile("important.pdf")
        val originalBytes = byteArrayOf(1, 2, 3, 4, 5)
        target.writeBytes(originalBytes)

        var threw = false
        try {
            AtomicFileOperations.atomicWrite(target, expectedBytes = 100L) { os ->
                os.write(byteArrayOf(9, 9, 9))
            }
        } catch (_: IOException) {
            threw = true
        }

        assertTrue(threw)
        assertArrayEquals(originalBytes, target.readBytes())
        val leftoverTmp = tempFolder.root.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue(leftoverTmp.isEmpty())
    }

    @Test
    fun atomicMove_movesFileAndDeletesSource() {
        val srcDir = tempFolder.newFolder("src")
        val dstDir = tempFolder.newFolder("dst")
        val src = File(srcDir, "sample.txt").apply { writeText("payload") }
        val dst = File(dstDir, "sample.txt")

        val moved = AtomicFileOperations.atomicMove(src, dst)

        assertTrue(moved)
        assertFalse(src.exists())
        assertTrue(dst.exists())
        assertEquals("payload", dst.readText())
    }
}
