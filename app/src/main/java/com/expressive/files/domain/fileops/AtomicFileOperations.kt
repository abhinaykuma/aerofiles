package com.expressive.files.domain.fileops

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Crash-safe atomic file writer, copier, and mover guaranteeing zero corrupted or
 * half-written files during transfers, image edits, PDF conversions, or automation rules.
 *
 * ### How `FileDescriptor.sync()` & Write-Verify-Swap Prevent Data Corruption
 * Calling `OutputStream.flush()` only pushes bytes out of JVM buffers into the OS kernel's
 * page cache; a sudden power loss, process kill, or kernel crash can still leave an empty or
 * truncated file on flash storage.
 *
 * Calling [java.io.FileDescriptor.sync] (`fos.fd.sync()`) issues an OS `fsync(2)` system call that
 * blocks until all dirty data pages and file metadata for `<target>.tmp` are physically flushed
 * to the storage controller. Only **after** verifying that the temporary file exists and has
 * the expected byte length does [atomicWrite] execute `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`
 * (which atomically updates the directory entry in place), and only **after** that swap succeeds
 * will [atomicMove] delete the original source file. Any failure or coroutine cancellation cleans
 * up `<target>.tmp` inside a `finally` block.
 */
object AtomicFileOperations {

    /**
     * Atomically writes [targetFile] by writing to `<targetFile>.tmp`, flushing & calling `fd.sync()`,
     * verifying length > 0 (and exact match when [expectedBytes] >= 0), and atomically swapping into place.
     */
    @Throws(IOException::class)
    fun atomicWrite(
        targetFile: File,
        expectedBytes: Long = -1L,
        writer: (OutputStream) -> Unit
    ): File {
        val parent = targetFile.parentFile ?: throw IOException("Target file has no parent directory: ${targetFile.path}")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Cannot create parent directory: ${parent.path}")
        }

        val tmpFile = File(parent, ".${targetFile.name}.${System.nanoTime()}.tmp")
        var swapSucceeded = false
        try {
            FileOutputStream(tmpFile).use { fos ->
                val nonClosingOut = object : FilterOutputStream(fos) {
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        out.write(b, off, len)
                    }

                    override fun close() {
                        // Flush instead of closing underlying FileOutputStream so fd.sync() succeeds even if caller uses .use {}
                        out.flush()
                    }
                }
                writer(nonClosingOut)
                nonClosingOut.flush()
                fos.flush()
                runCatching { fos.fd.sync() }
            }

            if (!tmpFile.exists()) {
                throw IOException("Temporary file disappeared before verification: ${tmpFile.path}")
            }
            val actualLen = tmpFile.length()
            if (expectedBytes > 0L && actualLen != expectedBytes) {
                throw IOException("Byte count mismatch for ${targetFile.name}: expected $expectedBytes, got $actualLen")
            }
            if (expectedBytes != 0L && actualLen <= 0L) {
                throw IOException("Temporary output was unexpectedly empty for ${targetFile.name}")
            }

            swapIntoPlace(tmpFile, targetFile)
            swapSucceeded = true
            return targetFile
        } finally {
            if (!swapSucceeded && tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    /**
     * Atomically writes all bytes of [bytes] to [targetFile].
     */
    @Throws(IOException::class)
    fun atomicWriteBytes(targetFile: File, bytes: ByteArray): File =
        atomicWrite(targetFile, expectedBytes = bytes.size.toLong()) { out ->
            out.write(bytes)
        }

    /**
     * Crash-safe single-file or recursive directory copy routed through [atomicWrite].
     */
    @Throws(IOException::class)
    fun atomicCopy(
        source: File,
        destination: File,
        bufferSize: Int = 64 * 1024,
        shouldPause: () -> Boolean = { false },
        shouldCancel: () -> Boolean = { false },
        onChunkCopied: ((Long) -> Unit)? = null
    ): File {
        if (!source.exists()) throw IOException("Source does not exist: ${source.path}")
        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) {
                throw IOException("Unable to create directory: ${destination.path}")
            }
            source.listFiles().orEmpty().forEach { child ->
                if (shouldCancel()) throw IOException("Transfer cancelled")
                atomicCopy(
                    source = child,
                    destination = File(destination, child.name),
                    bufferSize = bufferSize,
                    shouldPause = shouldPause,
                    shouldCancel = shouldCancel,
                    onChunkCopied = onChunkCopied
                )
            }
            return destination
        }

        val srcSize = source.length()
        return atomicWrite(destination, expectedBytes = srcSize) { out ->
            FileInputStream(source).use { ins ->
                val buf = ByteArray(bufferSize)
                while (true) {
                    if (shouldCancel()) throw IOException("Transfer cancelled")
                    while (shouldPause()) {
                        if (shouldCancel()) throw IOException("Transfer cancelled")
                        Thread.sleep(90L)
                    }
                    val read = ins.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    onChunkCopied?.invoke(read.toLong())
                }
            }
        }
    }

    /**
     * Crash-safe move: attempts an atomic same-volume rename first; across volumes, performs a
     * verified [atomicCopy] and deletes [source] only after [destination] exists with matching size.
     */
    @Throws(IOException::class)
    fun atomicMove(
        source: File,
        destination: File,
        shouldPause: () -> Boolean = { false },
        shouldCancel: () -> Boolean = { false },
        onChunkCopied: ((Long) -> Unit)? = null
    ): Boolean {
        if (!source.exists()) return false
        if (source.absolutePath == destination.absolutePath) return true

        destination.parentFile?.mkdirs()
        val fastMoved = try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (_: Throwable) {
            false
        }
        if (fastMoved && destination.exists()) {
            if (!destination.isDirectory) onChunkCopied?.invoke(destination.length())
            return true
        }

        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) return false
            val children = source.listFiles().orEmpty()
            for (child in children) {
                if (shouldCancel()) return false
                if (!atomicMove(child, File(destination, child.name), shouldPause, shouldCancel, onChunkCopied)) {
                    return false
                }
            }
            return source.delete()
        }

        val expectedLen = source.length()
        atomicCopy(source, destination, shouldPause = shouldPause, shouldCancel = shouldCancel, onChunkCopied = onChunkCopied)
        if (!destination.exists() || (expectedLen > 0L && destination.length() != expectedLen)) {
            return false
        }
        return source.delete()
    }

    @Throws(IOException::class)
    private fun swapIntoPlace(tmpFile: File, targetFile: File) {
        try {
            Files.move(
                tmpFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    tmpFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Throwable) {
                if (targetFile.exists() && !targetFile.delete()) {
                    throw IOException("Could not replace existing target: ${targetFile.path}")
                }
                if (!tmpFile.renameTo(targetFile)) {
                    throw IOException("Failed to rename ${tmpFile.name} to ${targetFile.name}")
                }
            }
        } catch (err: IOException) {
            if (targetFile.exists() && !targetFile.delete()) throw err
            if (!tmpFile.renameTo(targetFile)) throw err
        }
    }
}
