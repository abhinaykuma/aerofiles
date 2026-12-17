package com.expressive.files.domain.transfer

import com.expressive.files.data.ArchiveRepositoryDelegate
import com.expressive.files.data.TransferConflictAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FilterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TransferConflictAndCancellationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveConflictDecision_handlesReplaceSkipKeepBothAndIfNewer() {
        val srcDir = tempFolder.newFolder("conflict_src")
        val dstDir = tempFolder.newFolder("conflict_dst")

        val existing = File(dstDir, "report.pdf").apply {
            writeText("old")
            setLastModified(2_000_000L)
        }
        val newerSrc = File(srcDir, "report.pdf").apply {
            writeText("new")
            setLastModified(3_000_000L)
        }
        val olderSrc = File(srcDir, "older_report.pdf").apply {
            writeText("older")
            setLastModified(1_000_000L)
        }

        val replaceDecision = TransferQueueManager.resolveConflictDecision(
            srcFile = newerSrc,
            existingTarget = existing,
            action = TransferConflictAction.REPLACE,
            fallbackParent = dstDir
        )
        assertEquals(ConflictDecision.Proceed(existing), replaceDecision)

        val skipDecision = TransferQueueManager.resolveConflictDecision(
            srcFile = newerSrc,
            existingTarget = existing,
            action = TransferConflictAction.SKIP,
            fallbackParent = dstDir
        )
        assertEquals(ConflictDecision.Skip, skipDecision)

        val keepBothDecision = TransferQueueManager.resolveConflictDecision(
            srcFile = newerSrc,
            existingTarget = existing,
            action = TransferConflictAction.KEEP_BOTH,
            fallbackParent = dstDir
        )
        assertTrue(keepBothDecision is ConflictDecision.Proceed)
        assertEquals("report (1).pdf", (keepBothDecision as ConflictDecision.Proceed).targetFile.name)

        val olderSkipped = TransferQueueManager.resolveConflictDecision(
            srcFile = olderSrc,
            existingTarget = existing,
            action = TransferConflictAction.OVERWRITE_IF_NEWER,
            fallbackParent = dstDir
        )
        assertEquals(ConflictDecision.Skip, olderSkipped)

        val newerOverwrites = TransferQueueManager.resolveConflictDecision(
            srcFile = newerSrc,
            existingTarget = existing,
            action = TransferConflictAction.OVERWRITE_IF_NEWER,
            fallbackParent = dstDir
        )
        assertEquals(ConflictDecision.Proceed(existing), newerOverwrites)
    }

    @Test
    fun midTransferArchiveCancellation_deletesPartialFilesAndTempArtifactsCleanly() = runBlocking {
        val archiveFile = tempFolder.newFile("bundle.zip")
        ZipOutputStream(archiveFile.outputStream()).use { zos ->
            repeat(5) { idx ->
                zos.putNextEntry(ZipEntry("folder/file_$idx.bin"))
                zos.write(ByteArray(32 * 1024) { (it + idx).toByte() })
                zos.closeEntry()
            }
        }
        val extractParent = tempFolder.newFolder("extract_out")

        val delegate = ArchiveRepositoryDelegate(
            openStreamForPathOrUri = { path ->
                val raw = File(path).inputStream()
                object : FilterInputStream(raw) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        Thread.sleep(25L)
                        return super.read(b, off, len)
                    }
                }
            },
            resolveContentDisplayName = { null },
            withResolvedReadablePath = { path, _, block -> block(path) },
            scanMedia = {}
        )

        val job = async(Dispatchers.IO) {
            delegate.extractArchive(archiveFile.absolutePath, extractParent.absolutePath)
        }
        delay(60L)
        job.cancel(CancellationException("User cancelled extraction"))
        try {
            job.await()
        } catch (_: CancellationException) {
            // Expected cancellation
        }

        val leftovers = extractParent.walkTopDown().filter { it != extractParent }.toList()
        assertTrue(
            "Expected zero partial extracted folders or .tmp files after cancellation, found: ${leftovers.map { it.name }}",
            leftovers.isEmpty()
        )
    }
}
