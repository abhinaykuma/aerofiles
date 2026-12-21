package com.expressive.files.data

import androidx.core.content.edit
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File

internal fun paneParent(path: String, root: String): String? =
    File(path).normalize().takeIf { root.isNotBlank() && it.startsWith(File(root)) }?.parentFile
        ?.takeIf { it.startsWith(File(root)) }?.path

internal fun recentPaths(new: List<String>, old: List<String>) = (new + old).distinct().take(30)

internal fun outputFolder(documents: File, chosen: String?) =
    chosen?.takeIf { it.isNotBlank() }?.let(::File) ?: File(documents, "AeroFiles")

internal fun videoPreviewKey(path: String, modified: Long, bytes: Long, size: Int) =
    "video:$modified:$bytes:$size:$path"

internal fun isPublishable(file: File, cache: File, vault: File): Boolean =
    !file.normalize().startsWith(cache) && !file.normalize().startsWith(vault)

internal object ToolOutputs {
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    private fun preferences(context: Context) = context.getSharedPreferences("tool_outputs", Context.MODE_PRIVATE)

    fun selected(context: Context) = outputFolder(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        preferences(context).getString("folder", null)
    )

    fun choose(context: Context, folder: File?): Boolean {
        if (folder != null && (!folder.isDirectory || !ImageProcessor.isDirectoryWritable(folder))) return false
        preferences(context).edit { putString("folder", folder?.absolutePath) }
        return true
    }

    fun directory(context: Context): File {
        val dir = selected(context)
        if (preferences(context).contains("folder")) {
            check(dir.isDirectory && ImageProcessor.isDirectoryWritable(dir)) {
                "Cannot write to $dir. Choose a different folder in Tools."
            }
            return dir
        }
        return ImageProcessor.selectWritableDir(listOfNotNull(
            dir, context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.let { File(it, "AeroFiles") },
            File(context.filesDir, "AeroFiles")
        )) ?: error("No writable folder available. Choose an output folder in Tools.")
    }

    fun recent(context: Context): List<String> = runCatching {
        val paths = JSONArray(preferences(context).getString("recent", "[]"))
        List(paths.length()) { paths.getString(it) }
    }.getOrDefault(emptyList())

    fun record(context: Context, vararg files: File) {
        val vault = File(context.filesDir, "vault")
        val paths = files.filter {
            it.isFile && isPublishable(it.canonicalFile, context.cacheDir.canonicalFile, vault.canonicalFile)
        }.map { it.absolutePath }
        if (paths.isEmpty()) return
        synchronized(this) {
            val merged = recentPaths(paths, recent(context))
            preferences(context).edit { putString("recent", JSONArray(merged).toString()) }
            revision.value++
        }
        runCatching { MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null) }
    }
}
