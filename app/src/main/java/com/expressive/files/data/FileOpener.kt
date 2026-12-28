package com.expressive.files.data

import androidx.core.net.toUri
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.expressive.files.platform.DistributionPackages
import java.io.File

object FileOpener {

    private val EXTENSION_MIME_MAP = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "odt" to "application/vnd.oasis.opendocument.text",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "rtf" to "application/rtf",
        "epub" to "application/epub+zip",
        "mobi" to "application/x-mobipocket-ebook",
        "txt" to "text/plain",
        "log" to "text/plain",
        "md" to "text/markdown",
        "csv" to "text/csv",
        "json" to "application/json",
        "xml" to "text/xml",
        "html" to "text/html",
        "htm" to "text/html",
        "kt" to "text/plain",
        "java" to "text/plain",
        "py" to "text/plain",
        "js" to "text/javascript",
        "ts" to "text/plain",
        "yml" to "text/plain",
        "yaml" to "text/plain",
        "ini" to "text/plain",
        "conf" to "text/plain",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "bmp" to "image/bmp",
        "ico" to "image/x-icon",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "dng" to "image/x-adobe-dng",
        "svg" to "image/svg+xml",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "avi" to "video/x-msvideo",
        "mov" to "video/quicktime",
        "3gp" to "video/3gpp",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "flac" to "audio/flac",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "m4a" to "audio/mp4",
        "opus" to "audio/opus",
        "zip" to "application/zip",
        "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "tgz" to "application/gzip",
        "apk" to "application/vnd.android.package-archive",
        "xapk" to "application/octet-stream"
    )

    val TEXT_EXTENSIONS = setOf(
        "txt", "log", "md", "csv", "json", "xml", "html", "htm",
        "kt", "java", "py", "js", "ts", "yml", "yaml", "ini", "conf", "gradle", "kts", "properties"
    )

    val WORD_EXTENSIONS = setOf("doc", "docx")
    val PPT_EXTENSIONS = setOf("ppt", "pptx")
    val EXCEL_EXTENSIONS = setOf("xls", "xlsx", "csv")
    val FONT_EXTENSIONS = setOf("ttf", "otf")
    val ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z")

    fun resolveMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return EXTENSION_MIME_MAP[ext]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    /**
     * Single canonical extension/MIME -> [FileCategory] classifier shared across
     * storage indexing, intent opening, and UI badges.
     */
    fun resolveCategory(
        fileName: String,
        mimeType: String = "",
        fallback: FileCategory = FileCategory.ALL
    ): FileCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.lowercase()
        return when {
            mime.startsWith("image/") ||
                ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "dng", "svg", "ico") ->
                FileCategory.IMAGES
            mime.startsWith("video/") ||
                ext in setOf("mp4", "m4v", "mkv", "mov", "webm", "avi", "3gp") ->
                FileCategory.VIDEOS
            mime.startsWith("audio/") ||
                ext in setOf("mp3", "flac", "wav", "ogg", "aac", "m4a", "opus") ->
                FileCategory.AUDIO
            mime == "application/pdf" || ext == "pdf" ->
                FileCategory.PDFS
            ext in WORD_EXTENSIONS || ext in setOf("odt", "rtf") ->
                FileCategory.WORD
            ext in PPT_EXTENSIONS || ext == "odp" ->
                FileCategory.PPT
            ext in EXCEL_EXTENSIONS || ext == "ods" ->
                FileCategory.EXCEL
            ext in setOf("epub", "mobi", "azw3", "fb2") ->
                FileCategory.EBOOKS
            ext in setOf("apk", "xapk", "apks") ->
                FileCategory.APKS
            ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso") ->
                FileCategory.ARCHIVES
            ext in setOf("txt", "md", "log", "json", "xml", "html", "htm", "kt", "java", "py", "js", "ts", "yml", "yaml", "ttf", "otf") ->
                FileCategory.DOCUMENTS
            else -> fallback
        }
    }

    fun resolveMimeCategory(cat: FileCategory, mimeType: String): String = when (cat) {
        FileCategory.IMAGES -> "image"
        FileCategory.VIDEOS -> "video"
        FileCategory.AUDIO -> "audio"
        FileCategory.PDFS -> "pdf"
        FileCategory.WORD -> "word"
        FileCategory.PPT -> "ppt"
        FileCategory.EXCEL -> "excel"
        FileCategory.APKS -> "apk"
        FileCategory.ARCHIVES -> "archive"
        else -> mimeType.substringBefore('/').ifBlank { "file" }
    }

    fun resolveShareUri(context: Context, physicalFile: File, mimeType: String = ""): Uri? {
        val canonical = SharePathValidator.validateShareableFile(context, physicalFile).getOrNull() ?: return null
        val fileProviderUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                canonical
            )
        }.getOrNull()
        if (fileProviderUri != null) return fileProviderUri
        val resolvedMime = mimeType.ifBlank { resolveMimeType(canonical.name) }
        return SafeShareContentProvider.createValidatedUri(context, canonical, resolvedMime)
    }

    fun resolveContentUri(context: Context, file: FileItem): Uri? {
        if (file.isEncrypted || file.volumeKind == StorageVolumeKind.VAULT) return null
        val physical = File(file.path)
        if (physical.exists()) {
            resolveShareUri(context, physical, file.mimeType)?.let { return it }
        }
        return file.contentUri?.let { raw ->
            val parsed = raw.toUri()
            val blockedAuthority = parsed.authority.orEmpty()
            if (blockedAuthority == "${context.packageName}.fileprovider" ||
                blockedAuthority == "${context.packageName}.shareprovider"
            ) null else parsed
        }
    }

    fun openExternally(context: Context, file: FileItem): Result<Unit> {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        val mime = file.mimeType.ifBlank { resolveMimeType(file.name) }
        if (!DistributionPackages.allowApkInstallIntents &&
            (ext in setOf("apk", "apks", "xapk") || mime.equals("application/vnd.android.package-archive", ignoreCase = true))
        ) {
            return Result.failure(
                IllegalStateException("Installing APK packages is disabled in this edition. You can still manage, share, or delete the file.")
            )
        }
        val uri = resolveContentUri(context, file)
            ?: return Result.failure(IllegalStateException("File cannot be accessed: ${file.name}"))

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            Result.failure(IllegalStateException("No installed app can open $mime files"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun shareFile(context: Context, file: FileItem): Result<Unit> {
        val uri = resolveContentUri(context, file)
            ?: return Result.failure(IllegalStateException("File cannot be shared: ${file.name}"))
        return shareMultiple(context, listOf(uri to file.mimeType))
    }

    fun shareMultiple(context: Context, items: List<Pair<Uri, String>>): Result<Unit> {
        if (items.isEmpty()) return Result.failure(IllegalStateException("No items selected"))
        val intent = if (items.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().second.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, items.first().first)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val uris = ArrayList<Uri>(items.map { it.first })
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(intent, "Share ${items.size} item(s)").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
