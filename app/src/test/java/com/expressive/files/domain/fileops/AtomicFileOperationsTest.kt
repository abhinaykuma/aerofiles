package com.expressive.files.domain.fileops

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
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
                zos.write("AeroFiles-v2.8".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }

        assertTrue(target.exists())
        ZipFile(target).use { zip ->
            val entry = zip.getEntry("hello.txt")
            val content = zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
            assertEquals("AeroFiles-v2.8", content)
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
    fun atomicWrite_and_atomicMove_supportEmptyZeroByteFilesCleanly() {
        val srcDir = tempFolder.newFolder("empty_src")
        val dstDir = tempFolder.newFolder("empty_dst")
        val src = File(srcDir, "empty.txt").apply { createNewFile() }
        val dst = File(dstDir, "empty.txt")

        val moved = AtomicFileOperations.atomicMove(src, dst)
        assertTrue(moved)
        assertFalse(src.exists())
        assertTrue(dst.exists())
        assertEquals(0L, dst.length())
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

    @Test
    fun interruptedTransfer_cancelsCleanlyWithoutCorruptingExistingTargetOrLosingSource() {
        val srcDir = tempFolder.newFolder("interrupt_src")
        val dstDir = tempFolder.newFolder("interrupt_dst")
        val src = File(srcDir, "large_backup.bin")
        val dst = File(dstDir, "large_backup.bin")

        val sourceBytes = ByteArray(256 * 1024) { (it % 199).toByte() }
        val existingDestBytes = "SAFE_EXISTING_CONTENT".toByteArray(Charsets.UTF_8)
        src.writeBytes(sourceBytes)
        dst.writeBytes(existingDestBytes)

        val cancelled = AtomicBoolean(false)
        var copiedChunks = 0
        var threw = false
        try {
            AtomicFileOperations.atomicCopy(
                source = src,
                destination = dst,
                bufferSize = 16 * 1024,
                shouldCancel = { cancelled.get() },
                onChunkCopied = {
                    copiedChunks++
                    if (copiedChunks >= 2) cancelled.set(true)
                }
            )
        } catch (_: IOException) {
            threw = true
        }

        assertTrue(threw)
        assertTrue(src.exists())
        assertArrayEquals(sourceBytes, src.readBytes())
        assertTrue(dst.exists())
        assertArrayEquals(existingDestBytes, dst.readBytes())
        val leftoverTmp = dstDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue("Expected zero .tmp leftovers after cancellation", leftoverTmp.isEmpty())
    }

    @Test
    fun uniqueChild_handlesStandardDotfilesMultiDotAndLongNameCollisions() {
        val dir = tempFolder.newFolder("collisions")

        // Standard file collisions
        File(dir, "report.pdf").createNewFile()
        val firstCollision = AtomicFileOperations.uniqueChild(dir, "report.pdf")
        assertEquals("report (1).pdf", firstCollision.name)
        firstCollision.createNewFile()
        val secondCollision = AtomicFileOperations.uniqueChild(dir, "report.pdf")
        assertEquals("report (2).pdf", secondCollision.name)

        // Dotfile collision keeps hidden leading dot instead of " (1).env"
        File(dir, ".env").createNewFile()
        val dotCollision = AtomicFileOperations.uniqueChild(dir, ".env")
        assertEquals(".env (1)", dotCollision.name)

        // Multi-dot filename
        File(dir, "archive.tar.gz").createNewFile()
        val multiDotCollision = AtomicFileOperations.uniqueChild(dir, "archive.tar.gz")
        assertEquals("archive.tar (1).gz", multiDotCollision.name)

        // Extensionless file
        File(dir, "README").createNewFile()
        val noExtCollision = AtomicFileOperations.uniqueChild(dir, "README")
        assertEquals("README (1)", noExtCollision.name)

        // Very long UTF-8 filename (245+ bytes) stays within filesystem byte limits
        val longName = "a".repeat(235) + ".txt"
        File(dir, longName).createNewFile()
        val longCollision = AtomicFileOperations.uniqueChild(dir, longName)
        assertTrue(longCollision.name.endsWith(".txt"))
        assertTrue(longCollision.name.toByteArray(Charsets.UTF_8).size <= 240)
        assertNotEquals(longName, longCollision.name)
    }

    @Test
    fun specialCharactersAndSafNames_sanitizesTraversalAndPreservesValidUnicode() {
        // Unicode, spaces, symbols preserved cleanly across atomicWrite + atomicMove
        val dir = tempFolder.newFolder("special_chars")
        val specialName = "Résumé #2026 [Final] & Notes (v1) 🚀.pdf"
        val target = File(dir, specialName)
        AtomicFileOperations.atomicWriteBytes(target, "unicode-ok".toByteArray(Charsets.UTF_8))
        assertTrue(target.exists())
        assertEquals("unicode-ok", target.readText())

        // Colliding with special characters file
        val next = AtomicFileOperations.uniqueChild(dir, specialName)
        assertEquals("Résumé #2026 [Final] & Notes (v1) 🚀 (1).pdf", next.name)

        // External SAF DISPLAY_NAME sanitization strips traversal + illegal characters
        assertEquals("evil_name_1_.pdf", AtomicFileOperations.sanitizeExternalFileName("../../dir\\evil:name*1?.pdf"))
        assertEquals("file", AtomicFileOperations.sanitizeExternalFileName(".."))
        assertEquals("doc.txt", AtomicFileOperations.sanitizeExternalFileName("/storage/emulated/0/Download/doc.txt"))

        // User rename / mkdir validation rejects relative/traversal names
        for (invalid in listOf("", "   ", ".", "..", "foo/bar", "foo\\bar", "bad\u0000name")) {
            val failed = runCatching { AtomicFileOperations.validateSingleSegmentName(invalid) }.isFailure
            assertTrue("Expected failure for invalid segment: '$invalid'", failed)
        }
        assertEquals("Valid Folder #1", AtomicFileOperations.validateSingleSegmentName("  Valid Folder #1  "))
    }

    @Test
    fun isSameOrDescendant_preventsRecursiveSelfCopyOrMove() {
        val parent = tempFolder.newFolder("loop_root")
        val child = File(parent, "sub/deep").apply { mkdirs() }
        File(parent, "data.txt").writeText("hello")

        assertTrue(AtomicFileOperations.isSameOrDescendant(parent, parent))
        assertTrue(AtomicFileOperations.isSameOrDescendant(parent, child))

        var threwCopy = false
        try {
            AtomicFileOperations.atomicCopy(parent, child)
        } catch (_: IOException) {
            threwCopy = true
        }
        assertTrue(threwCopy)

        var threwMove = false
        try {
            AtomicFileOperations.atomicMove(parent, child)
        } catch (_: IOException) {
            threwMove = true
        }
        assertTrue(threwMove)
    }
}
