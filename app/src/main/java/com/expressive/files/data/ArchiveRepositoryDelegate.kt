package com.expressive.files.data

import android.net.Uri
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.Dispatchers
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
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Isolated archive inspection, ZIP creation, and path-traversal-guarded extraction delegate
 * supporting `.zip`, `.tar`, `.tar.gz`, `.tgz`, `.gz`, and `.7z`.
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
        runCatching {
            val destDir = File(destDirPath)
            val finalName = if (archiveName.endsWith(".zip", ignoreCase = true)) archiveName else "$archiveName.zip"
            val zipFile = AtomicFileOperations.uniqueChild(destDir, finalName)
            ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                for (path in sourcePaths) {
                    val src = File(path)
                    if (src.exists()) addZipEntryRecursive(zos, src, src.name)
                }
            }
            scanMedia(listOf(zipFile.absolutePath))
            zipFile
        }
    }

    private fun addZipEntryRecursive(zos: ZipArchiveOutputStream, file: File, entryName: String) {
        if (file.isDirectory) {
            val entry = ZipArchiveEntry("$entryName/")
            zos.putArchiveEntry(entry)
            zos.closeArchiveEntry()
            file.listFiles().orEmpty().forEach { child ->
                addZipEntryRecursive(zos, child, "$entryName/${child.name}")
            }
        } else {
            val entry = ZipArchiveEntry(file, entryName)
            zos.putArchiveEntry(entry)
            FileInputStream(file).use { it.copyTo(zos, bufferSize = 8192) }
            zos.closeArchiveEntry()
        }
    }

    suspend fun listArchiveEntries(archivePath: String): List<ArchiveEntryInfo> = withContext(Dispatchers.IO) {
        val isContentUri = archivePath.startsWith("content://")
        val displayName = if (isContentUri) {
            resolveContentDisplayName(Uri.parse(archivePath)) ?: ""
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
        runCatching {
            val isContentUri = archivePath.startsWith("content://")
            val displayName = if (isContentUri) {
                resolveContentDisplayName(Uri.parse(archivePath)) ?: "Archive"
            } else {
                File(archivePath).name
            }
            val lower = displayName.lowercase()
            val folderName = displayName.substringBeforeLast('.').substringBeforeLast(".tar").ifBlank { "Extracted" }
            val destDir = AtomicFileOperations.uniqueChild(File(destParentPath), folderName).apply { mkdirs() }
            val canonicalDest = destDir.canonicalPath
            val canonicalPrefix = if (canonicalDest.endsWith(File.separator)) {
                canonicalDest
            } else {
                "$canonicalDest${File.separator}"
            }

            fun safeOut(name: String): File {
                val out = File(destDir, name)
                val canonicalOut = out.canonicalPath
                if (canonicalOut != canonicalDest && !canonicalOut.startsWith(canonicalPrefix)) {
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
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { zis.copyTo(it, bufferSize = 8192) }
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
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { tis.copyTo(it, bufferSize = 8192) }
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
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { tis.copyTo(it, bufferSize = 8192) }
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
                            FileOutputStream(out).use { gis.copyTo(it, bufferSize = 8192) }
                        }
                    }
                }
                lower.endsWith(".7z") -> {
                    withResolvedReadablePath(archivePath, "7z") { localPath ->
                        SevenZFile.Builder().setFile(File(localPath)).get().use { sz ->
                            var e = sz.nextEntry
                            val buf = ByteArray(8192)
                            while (e != null) {
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { fos ->
                                        var read = sz.read(buf)
                                        while (read > 0) {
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
            scanMedia(listOf(destDir.absolutePath))
            destDir
        }
    }
}
