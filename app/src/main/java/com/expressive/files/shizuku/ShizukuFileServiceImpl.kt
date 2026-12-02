package com.expressive.files.shizuku

import com.expressive.files.data.FileOpener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService executing inside Shizuku's ADB/Root process to access
 * Android/data and Android/obb on Android 11–16.
 */
class ShizukuFileServiceImpl : IShizukuFileService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun listDirectoryJson(dirPath: String): String {
        val arr = JSONArray()
        val dir = File(dirPath)
        if (!dir.exists() || !dir.isDirectory) return arr.toString()
        dir.listFiles().orEmpty().forEach { f ->
            val obj = JSONObject()
            obj.put("name", f.name)
            obj.put("path", f.absolutePath)
            obj.put("isDirectory", f.isDirectory)
            obj.put("sizeBytes", if (f.isDirectory) 0L else f.length())
            obj.put("modifiedMillis", f.lastModified())
            obj.put("childCount", if (f.isDirectory) f.list()?.size ?: 0 else 0)
            obj.put("mimeType", if (f.isDirectory) "inode/directory" else FileOpener.resolveMimeType(f.name))
            arr.put(obj)
        }
        return arr.toString()
    }

    override fun copyFile(srcPath: String, destPath: String): Boolean {
        return runCatching {
            val src = File(srcPath)
            val dest = File(destPath)
            dest.parentFile?.mkdirs()
            src.copyRecursively(dest, overwrite = true)
        }.getOrDefault(false)
    }

    override fun deletePath(targetPath: String): Boolean {
        return runCatching { File(targetPath).deleteRecursively() }.getOrDefault(false)
    }
}
