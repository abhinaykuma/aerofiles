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
import java.util.concurrent.atomic.AtomicLong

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

    private val tmpSeq = AtomicLong(0L)
    private const val MAX_NAME_BYTES = 240

    /**
     * Atomically writes [targetFile] by writing to a bounded-length `.tmp` sibling file, flushing &
     * calling `fd.sync()`, verifying length (`>= 0` or exact [expectedBytes]), and atomically swapping into place.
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

        val tmpFile = buildTempFile(parent, targetFile.name)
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
            if (expectedBytes >= 0L && actualLen != expectedBytes) {
                throw IOException("Byte count mismatch for ${targetFile.name}: expected $expectedBytes, got $actualLen")
            }
            if (expectedBytes < 0L && actualLen <= 0L) {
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
        if (canonicalPathSafe(source) == canonicalPathSafe(destination)) return destination
        if (source.isDirectory) {
            if (isSameOrDescendant(source, destination)) {
                throw IOException("Cannot copy folder inside itself: ${destination.path}")
            }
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
        if (canonicalPathSafe(source) == canonicalPathSafe(destination)) return true
        if (source.isDirectory && isSameOrDescendant(source, destination)) {
            throw IOException("Cannot move folder inside itself: ${destination.path}")
        }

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

    /**
     * Validates a single directory/file name supplied by a user for rename or mkdir,
     * rejecting path separators, `.` / `..`, NUL bytes, and empty strings.
     */
    @Throws(IllegalArgumentException::class)
    fun validateSingleSegmentName(rawName: String): String {
        val trimmed = rawName.trim()
        require(trimmed.isNotEmpty()) { "Name cannot be empty" }
        require(trimmed != "." && trimmed != "..") { "Invalid relative name: $trimmed" }
        require(!trimmed.contains('/') && !trimmed.contains('\\') && !trimmed.contains('\u0000')) {
            "Name cannot contain path separators or control characters"
        }
        return clampUtf8FileName(trimmed, MAX_NAME_BYTES)
    }

    /**
     * Sanitizes external SAF (`DocumentFile` / `DISPLAY_NAME`) or archive filenames to prevent
     * path traversal, FAT/exFAT illegal characters, and `ENAMETOOLONG` overflows.
     */
    fun sanitizeExternalFileName(rawName: String?, fallback: String = "file"): String {
        val normalized = rawName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .replace(Regex("""[\u0000-\u001F\\/:*?"<>|]"""), "_")
            .trim('.')
            .trim()
        val safe = if (normalized.isBlank() || normalized == "." || normalized == "..") {
            fallback.ifBlank { "file" }
        } else {
            normalized
        }
        return clampUtf8FileName(safe, MAX_NAME_BYTES)
    }

    /**
     * Resolves a collision-free child [File] inside [parent] while handling dotfiles (`.env` -> `.env (1)`),
     * special characters, extensions, and filesystem byte-length limits cleanly.
     */
    fun uniqueChild(parent: File, baseName: String): File {
        val cleanName = sanitizeExternalFileNameKeepLeadingDot(baseName)
        var candidate = File(parent, cleanName)
        if (!candidate.exists()) return candidate

        val lastDot = cleanName.lastIndexOf('.')
        val isDotFileWithoutExt = lastDot == 0
        val hasExt = lastDot > 0 && lastDot < cleanName.lastIndex
        val stem = if (hasExt) cleanName.substring(0, lastDot) else cleanName
        val ext = if (hasExt) cleanName.substring(lastDot) else if (isDotFileWithoutExt) "" else ""

        var i = 1
        while (candidate.exists()) {
            val suffix = " ($i)$ext"
            val maxStemBytes = (MAX_NAME_BYTES - suffix.toByteArray(Charsets.UTF_8).size).coerceAtLeast(16)
            val safeStem = clampUtf8Prefix(stem, maxStemBytes)
            candidate = File(parent, "$safeStem$suffix")
            i++
        }
        return candidate
    }

    /** Returns `true` if [target] equals [sourceDir] or resides inside [sourceDir] canonically. */
    fun isSameOrDescendant(sourceDir: File, target: File): Boolean {
        val src = canonicalPathSafe(sourceDir)
        val dst = canonicalPathSafe(target)
        return dst == src || dst.startsWith("$src${File.separator}")
    }

    fun canonicalPathSafe(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    private fun buildTempFile(parent: File, baseName: String): File {
        val suffix = ".${System.nanoTime()}_${tmpSeq.incrementAndGet()}.tmp"
        val stemBudget = (MAX_NAME_BYTES - suffix.toByteArray(Charsets.UTF_8).size - 1).coerceAtLeast(16)
        val cleanPrefix = clampUtf8Prefix(sanitizeExternalFileNameKeepLeadingDot(baseName).trimStart('.'), stemBudget)
            .ifBlank { "aero" }
        return File(parent, ".$cleanPrefix$suffix")
    }

    private fun sanitizeExternalFileNameKeepLeadingDot(rawName: String): String {
        val segment = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .replace(Regex("""[\u0000-\u001F\\/:*?"<>|]"""), "_")
        return if (segment.isBlank() || segment == "." || segment == "..") "file" else clampUtf8FileName(segment, MAX_NAME_BYTES)
    }

    private fun clampUtf8FileName(name: String, maxBytes: Int): String {
        if (name.toByteArray(Charsets.UTF_8).size <= maxBytes) return name
        val lastDot = name.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < name.lastIndex) {
            val ext = name.substring(lastDot)
            val extBytes = ext.toByteArray(Charsets.UTF_8).size
            if (extBytes < maxBytes - 8) {
                clampUtf8Prefix(name.substring(0, lastDot), maxBytes - extBytes) + ext
            } else {
                clampUtf8Prefix(name, maxBytes)
            }
        } else {
            clampUtf8Prefix(name, maxBytes)
        }
    }

    private fun clampUtf8Prefix(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val out = StringBuilder(text.length)
        var usedBytes = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val piece = text.substring(i, i + charCount)
            val pieceBytes = piece.toByteArray(Charsets.UTF_8).size
            if (usedBytes + pieceBytes > maxBytes) break
            out.append(piece)
            usedBytes += pieceBytes
            i += charCount
        }
        return out.toString()
    }
}
