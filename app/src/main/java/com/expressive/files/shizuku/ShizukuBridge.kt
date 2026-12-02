package com.expressive.files.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.expressive.files.BuildConfig
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Shizuku Android/data & Android/obb bridge using Shizuku v13.1.5 UserService.
 */
class ShizukuBridge(private val context: Context) {

    @Volatile
    private var remoteService: IShizukuFileService? = null

    fun isShizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean {
        if (!isShizukuRunning()) return false
        return runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
            .getOrDefault(false)
    }

    fun requestPermission(requestCode: Int = 9001) {
        if (isShizukuRunning()) {
            runCatching { Shizuku.requestPermission(requestCode) }
        }
    }

    fun isRestrictedAndroidDataPath(path: String): Boolean {
        return path.contains("/Android/data", ignoreCase = true) ||
            path.contains("/Android/obb", ignoreCase = true)
    }

    private suspend fun ensureBoundService(): IShizukuFileService? {
        remoteService?.let { return it }
        if (!hasShizukuPermission()) return null

        return suspendCancellableCoroutine { cont ->
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShizukuFileServiceImpl::class.java.name)
            )
                .daemon(false)
                .debuggable(BuildConfig.DEBUG)
                .processNameSuffix("shizuku_files")
                .version(1)

            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val stub = IShizukuFileService.Stub.asInterface(service)
                    remoteService = stub
                    if (cont.isActive) cont.resume(stub)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    remoteService = null
                }
            }
            runCatching {
                Shizuku.bindUserService(args, conn)
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    suspend fun listDirectory(
        dirPath: String,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val svc = ensureBoundService() ?: return@withContext emptyList()
        val jsonStr = runCatching { svc.listDirectoryJson(dirPath) }.getOrNull() ?: return@withContext emptyList()
        val arr = JSONArray(jsonStr)
        val fmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        val items = mutableListOf<FileItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val name = obj.getString("name")
            val path = obj.getString("path")
            val isDir = obj.getBoolean("isDirectory")
            val size = obj.getLong("sizeBytes")
            val mod = obj.getLong("modifiedMillis")
            val childCount = obj.getInt("childCount")
            val mime = obj.getString("mimeType")
            val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
            items += FileItem(
                id = path,
                name = name,
                path = path,
                parentPath = dirPath,
                volumeKind = StorageVolumeKind.INTERNAL,
                isDirectory = isDir,
                category = if (isDir) FileCategory.ALL else FileCategory.DOCUMENTS,
                extension = ext,
                mimeCategory = if (isDir) "folder" else mime.substringBefore('/'),
                sizeBytes = size,
                formattedSize = if (isDir) "$childCount items" else formatFileSize(size),
                modifiedMillis = mod,
                formattedDate = if (mod > 0L) fmt.format(Date(mod)) else "Unknown",
                mimeType = mime,
                childCount = childCount,
                isBookmarked = path in bookmarks,
                colorTag = colorTags[path]
            )
        }
        items.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}
