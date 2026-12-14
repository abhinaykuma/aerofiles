package com.expressive.files.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.expressive.files.data.DateFormatUtils
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.formatFileSize
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Resolves external VIEW/EDIT/SEND `content://` or `file://` URIs into safe local [FileItem]
 * instances with atomic staging and bounded cache cleanup.
 */
internal object ExternalIntentResolver {

    suspend fun resolveUriToFileItem(
        context: Context,
        uri: Uri,
        activeViewerPath: String?,
        forcePdfExtension: Boolean = false
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            val mime = cr.getType(uri).orEmpty()
            var displayName = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (displayName.isNullOrBlank()) {
                val lastSeg = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { '.' in it }
                displayName = lastSeg ?: run {
                    val extGuess = when {
                        forcePdfExtension -> "pdf"
                        mime.contains("pdf") -> "pdf"
                        mime.contains("wordprocessingml") -> "docx"
                        mime.contains("msword") -> "doc"
                        mime.contains("presentationml") -> "pptx"
                        mime.contains("ms-powerpoint") -> "ppt"
                        mime.contains("spreadsheetml") -> "xlsx"
                        mime.contains("ms-excel") -> "xls"
                        mime.contains("csv") -> "csv"
                        mime.contains("epub") -> "epub"
                        mime.contains("zip") -> "zip"
                        mime.startsWith("image/") -> mime.substringAfter("image/").substringBefore('+')
                        mime.startsWith("video/") -> mime.substringAfter("video/").substringBefore('+')
                        mime.startsWith("audio/") -> mime.substringAfter("audio/").substringBefore('+')
                        else -> "bin"
                    }
                    "shared_file_${System.currentTimeMillis() % 10000}.$extGuess"
                }
            }
            if (forcePdfExtension && !displayName.endsWith(".pdf", ignoreCase = true)) {
                displayName = "${displayName.substringBeforeLast('.', displayName)}.pdf"
            }

            val cacheDir = File(context.cacheDir, "external_open").apply { mkdirs() }
            cleanupOldExternalCache(cacheDir, activeViewerPath)

            val directPath = if (uri.scheme == "file") uri.path?.takeIf { it.isNotBlank() } else null
            val directFile = directPath?.let { File(it) }
            val targetFile: File = if (directFile != null && directFile.exists() && directFile.canRead()) {
                directFile
            } else {
                val safeName = AtomicFileOperations.sanitizeExternalFileName(displayName)
                val uriHash = Integer.toHexString(uri.toString().hashCode())
                val uniquePrefix = "${System.nanoTime()}_${uriHash}_"
                val dest = File(cacheDir, "$uniquePrefix$safeName")
                val copiedFromResolver = cr.openInputStream(uri)?.use { ins ->
                    AtomicFileOperations.atomicWrite(dest) { out ->
                        ins.copyTo(out)
                    }
                    true
                } ?: false
                if (!copiedFromResolver) {
                    if (directFile != null && directFile.exists()) {
                        runCatching {
                            AtomicFileOperations.atomicCopy(directFile, dest)
                        }.getOrElse { throw IllegalStateException("Cannot read file stream", it) }
                    } else {
                        throw IllegalStateException("Cannot read file stream")
                    }
                }
                dest
            }

            val ext = if (forcePdfExtension) "pdf" else targetFile.extension.lowercase()
            val resolvedMime = if (forcePdfExtension) {
                "application/pdf"
            } else {
                mime.ifBlank { FileOpener.resolveMimeType(targetFile.name) }
            }
            val category = if (forcePdfExtension) {
                FileCategory.PDFS
            } else {
                FileOpener.resolveCategory(
                    fileName = targetFile.name,
                    mimeType = resolvedMime,
                    fallback = FileCategory.DOCUMENTS
                )
            }
            val size = targetFile.length()
            val mod = targetFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
            FileItem(
                id = targetFile.absolutePath,
                name = displayName,
                path = targetFile.absolutePath,
                parentPath = targetFile.parent ?: "",
                volumeKind = StorageVolumeKind.INTERNAL,
                isDirectory = false,
                category = category,
                extension = ext,
                mimeCategory = resolvedMime,
                sizeBytes = size,
                formattedSize = formatFileSize(size),
                modifiedMillis = mod,
                formattedDate = DateFormatUtils.formatMediumDate(mod),
                mimeType = resolvedMime,
                contentUri = uri.toString()
            )
        }
    }

    private fun cleanupOldExternalCache(cacheDir: File, activePath: String?) {
        val cutoffMillis = System.currentTimeMillis() - 6L * 60L * 60L * 1000L
        val files = cacheDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        files.forEachIndexed { idx, file ->
            if (file.absolutePath != activePath && (idx >= 12 || file.lastModified() < cutoffMillis)) {
                runCatching { file.delete() }
            }
        }
    }
}
