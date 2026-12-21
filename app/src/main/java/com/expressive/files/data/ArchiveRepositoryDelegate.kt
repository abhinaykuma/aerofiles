package com.expressive.files.data

import androidx.core.net.toUri
import android.net.Uri
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.CoroutineContext

/**
 * Isolated archive inspection, ZIP creation, and path-traversal-guarded extraction delegate
 * supporting `.zip`, `.tar`, `.tar.gz`, `.tgz`, `.gz`, and `.7z`.
 *
 * Uses crash-safe `.tmp` writes via [AtomicFileOperations.atomicWrite] and checks cooperative
 * coroutine cancellation (`ensureActive()`) so cancelling mid-operation leaves zero partial files.
 */
internal class ArchiveRepositoryDelegate(
    private val openStreamForPathOrUri: (String) -> InputStream?,
    private val resolveContentDisplayName: (Uri) -> String?,
    private val withResolvedReadablePath: (String, String, (String) -> Unit) -> Unit,
    private val scanMedia: (List<String>) -> Unit
) {
    suspend fun compressToZip(
        sourcePaths: List<String>,
        destDirPath: String,
        archiveName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val destDir = File(destDirPath)
            val finalName = if (archiveName.endsWith(".zip", ignoreCase = true)) archiveName else "$archiveName.zip"
            val zipFile = AtomicFileOperations.uniqueChild(destDir, finalName)
            AtomicFileOperations.atomicWrite(zipFile) { rawOut ->
                ZipArchiveOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                    for (path in sourcePaths) {
                        coroutineContext.ensureActive()
                        val src = File(path)
                        if (src.exists()) addZipEntryRecursive(zos, src, src.name, coroutineContext)
                    }
                }
            }
            scanMedia(listOf(zipFile.absolutePath))
            Result.success(zipFile)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun addZipEntryRecursive(
        zos: ZipArchiveOutputStream,
        file: File,
        entryName: String,
        ctx: CoroutineContext
    ) {
        ctx.ensureActive()
        if (file.isDirectory) {
            val entry = ZipArchiveEntry("$entryName/")
            zos.putArchiveEntry(entry)
            zos.closeArchiveEntry()
            file.listFiles().orEmpty().forEach { child ->
                addZipEntryRecursive(zos, child, "$entryName/${child.name}", ctx)
            }
        } else {
            val entry = ZipArchiveEntry(file, entryName)
            zos.putArchiveEntry(entry)
            FileInputStream(file).use { input ->
                copyCancellable(input, zos, ctx)
            }
            zos.closeArchiveEntry()
        }
    }

    suspend fun listArchiveEntries(archivePath: String): List<ArchiveEntryInfo> = withContext(Dispatchers.IO) {
        val isContentUri = archivePath.startsWith("content://")
        val displayName = if (isContentUri) {
            resolveContentDisplayName(archivePath.toUri()) ?: ""
        } else {
            File(archivePath).name
        }
        val lower = displayName.lowercase()
        val entries = mutableListOf<ArchiveEntryInfo>()
        runCatching {
            when {
                lower.endsWith(".zip") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        ZipArchiveInputStream(BufferedInputStream(raw)).use { zis ->
                            var e = zis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = zis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(raw))).use { tis ->
                            var e = tis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        TarArchiveInputStream(BufferedInputStream(raw)).use { tis ->
                            var e = tis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".gz") -> {
                    val file = if (!isContentUri) File(archivePath) else null
                    val size = file?.length() ?: 0L
                    val innerName = displayName.substringBeforeLast('.', displayName)
                    entries += ArchiveEntryInfo(innerName, false, size, formatFileSize(size))
                }
                lower.endsWith(".7z") -> {
                    withResolvedReadablePath(archivePath, "7z") { localPath ->
                        SevenZFile.Builder().setFile(File(localPath)).get().use { sz ->
                            var e: SevenZArchiveEntry? = sz.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = sz.nextEntry
                            }
                        }
                    }
                }
            }
        }
        entries
    }

    suspend fun extractArchive(archivePath: String, destParentPath: String): Result<File> = withContext(Dispatchers.IO) {
        var destDir: File? = null
        var completed = false
        try {
            val isContentUri = archivePath.startsWith("content://")
            val displayName = if (isContentUri) {
                resolveContentDisplayName(archivePath.toUri()) ?: "Archive"
            } else {
                File(archivePath).name
            }
            val lower = displayName.lowercase()
            val folderName = displayName.substringBeforeLast('.').substringBeforeLast(".tar").ifBlank { "Extracted" }
            val createdDest = AtomicFileOperations.uniqueChild(File(destParentPath), folderName).apply { mkdirs() }
            destDir = createdDest
            val canonicalDest = createdDest.canonicalPath
            val canonicalPrefix = if (canonicalDest.endsWith(File.separator)) {
                canonicalDest
            } else {
                "$canonicalDest${File.separator}"
            }

            fun safeOut(name: String, directory: Boolean = false): File {
                val out = File(createdDest, name)
                val canonicalOut = out.canonicalPath
                val isRoot = canonicalOut == canonicalDest
                if ((isRoot && !directory) || (!isRoot && !canonicalOut.startsWith(canonicalPrefix))) {
                    throw SecurityException("Blocked unsafe archive entry: $name")
                }
                return out
            }

            when {
                lower.endsWith(".zip") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        ZipArchiveInputStream(BufferedInputStream(ins)).use { zis ->
                            var e = zis.nextEntry
                            while (e != null) {
                                coroutineContext.ensureActive()
                                val out = safeOut(e.name, e.isDirectory)
                                if (e.isDirectory) {
                                    out.mkdirs()
                                } else {
                                    AtomicFileOperations.atomicWrite(out, allowEmpty = true) { fos ->
                                        copyCancellable(zis, fos, coroutineContext)
                                    }
                                }
                                e = zis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(ins))).use { tis ->
                            var e = tis.nextEntry
                            while (e != null) {
                                coroutineContext.ensureActive()
                                val out = safeOut(e.name, e.isDirectory)
                                if (e.isDirectory) {
                                    out.mkdirs()
                                } else {
                                    AtomicFileOperations.atomicWrite(out, allowEmpty = true) { fos ->
                                        copyCancellable(tis, fos, coroutineContext)
                                    }
                                }
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        TarArchiveInputStream(BufferedInputStream(ins)).use { tis ->
                            var e = tis.nextEntry
                            while (e != null) {
                                coroutineContext.ensureActive()
                                val out = safeOut(e.name, e.isDirectory)
                                if (e.isDirectory) {
                                    out.mkdirs()
                                } else {
                                    AtomicFileOperations.atomicWrite(out, allowEmpty = true) { fos ->
                                        copyCancellable(tis, fos, coroutineContext)
                                    }
                                }
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".gz") -> {
                    val out = safeOut(displayName.substringBeforeLast('.', "decompressed").ifBlank { "decompressed" })
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        GzipCompressorInputStream(BufferedInputStream(ins)).use { gis ->
                            AtomicFileOperations.atomicWrite(out, allowEmpty = true) { fos ->
                                copyCancellable(gis, fos, coroutineContext)
                            }
                        }
                    }
                }
                lower.endsWith(".7z") -> {
                    withResolvedReadablePath(archivePath, "7z") { localPath ->
                        SevenZFile.Builder().setFile(File(localPath)).get().use { sz ->
                            var e = sz.nextEntry
                            val buf = ByteArray(16 * 1024)
                            while (e != null) {
                                coroutineContext.ensureActive()
                                val out = safeOut(e.name, e.isDirectory)
                                if (e.isDirectory) {
                                    out.mkdirs()
                                } else {
                                    AtomicFileOperations.atomicWrite(out, allowEmpty = true) { fos ->
                                        var read = sz.read(buf)
                                        while (read > 0) {
                                            coroutineContext.ensureActive()
                                            fos.write(buf, 0, read)
                                            read = sz.read(buf)
                                        }
                                    }
                                }
                                e = sz.nextEntry
                            }
                        }
                    }
                }
                else -> throw IllegalStateException("Extraction supported for .zip, .tar, .tar.gz, .gz, .7z")
            }
            completed = true
            scanMedia(createdDest.walkTopDown().map { it.absolutePath }.toList())
            Result.success(createdDest)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (!completed) {
                runCatching { destDir?.deleteRecursively() }
            }
        }
    }

    private fun copyCancellable(input: InputStream, output: OutputStream, ctx: CoroutineContext) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            ctx.ensureActive()
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
        }
    }
}
