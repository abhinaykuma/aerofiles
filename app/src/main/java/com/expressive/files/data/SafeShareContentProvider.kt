package com.expressive.files.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Least-privilege read-only ContentProvider for sharing validated files on removable storage
 * (SD cards / USB OTG) without `<root-path>` in FileProvider and without copying large files to cache.
 * URIs use opaque random UUID tokens mapped to canonical files and re-validated at open time.
 */
class SafeShareContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val entry = resolveEntry(uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> entry.displayName
                OpenableColumns.SIZE -> entry.file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun getType(uri: Uri): String? = resolveEntry(uri)?.mimeType

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("Write access is denied on shared URIs")
        }
        val entry = resolveEntry(uri) ?: throw FileNotFoundException("Shared item unavailable")
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val canonical = SharePathValidator.validateShareableFile(ctx, entry.file).getOrElse { err ->
            throw SecurityException(err.message ?: "Access denied")
        }
        return ParcelFileDescriptor.open(canonical, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    private fun resolveEntry(uri: Uri): SharedEntry? {
        val segments = uri.pathSegments
        if (segments.size < 2 || segments[0] != "item") return null
        val token = segments[1]
        return sharedEntries[token]
    }

    private data class SharedEntry(
        val file: File,
        val displayName: String,
        val mimeType: String
    )

    companion object {
        private const val MAX_TOKENS = 256
        private val sharedEntries = ConcurrentHashMap<String, SharedEntry>()
        private val tokenOrder = java.util.ArrayDeque<String>()

        fun createValidatedUri(context: Context, canonicalFile: File, mimeType: String): Uri? {
            if (!SharePathValidator.validateShareableFile(context, canonicalFile).isSuccess) {
                return null
            }
            val token = UUID.randomUUID().toString()
            val safeName = canonicalFile.name.ifBlank { "shared_file" }
            synchronized(tokenOrder) {
                sharedEntries[token] = SharedEntry(
                    file = canonicalFile,
                    displayName = safeName,
                    mimeType = mimeType.ifBlank { "application/octet-stream" }
                )
                tokenOrder.addLast(token)
                while (tokenOrder.size > MAX_TOKENS) {
                    val oldest = tokenOrder.pollFirst() ?: break
                    sharedEntries.remove(oldest)
                }
            }
            return Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.shareprovider")
                .appendPath("item")
                .appendPath(token)
                .appendPath(safeName)
                .build()
        }
    }
}
