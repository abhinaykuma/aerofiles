package com.expressive.files.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * APK Inspector, Extractor & Installer powered by PackageManager + FileProvider.
 */
class ApkToolsRepository(private val context: Context) {

    @Suppress("DEPRECATION")
    suspend fun loadInstalledApps(includeSystem: Boolean = false): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    PackageManager.GET_SIGNATURES
                }
            val packages = pm.getInstalledPackages(flags)
            packages.mapNotNull { pkg ->
                val appInfo = pkg.applicationInfo ?: return@mapNotNull null
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (isSys && !includeSystem) return@mapNotNull null
                val label = appInfo.loadLabel(pm).toString()
                val apkFile = File(appInfo.sourceDir)
                val size = if (apkFile.exists()) apkFile.length() else 0L
                val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkg.longVersionCode
                } else {
                    pkg.versionCode.toLong()
                }
                InstalledAppInfo(
                    packageName = pkg.packageName,
                    appName = label,
                    versionName = pkg.versionName ?: "1.0",
                    versionCode = versionCode,
                    apkPath = appInfo.sourceDir,
                    apkSizeBytes = size,
                    apkSizeLabel = formatFileSize(size),
                    permissions = pkg.requestedPermissions?.toList() ?: emptyList(),
                    signingSha256 = extractSigningSha256(pkg),
                    isSystemApp = isSys
                )
            }.sortedBy { it.appName.lowercase() }
        }

    suspend fun exportApkToDownloads(app: InstalledAppInfo): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(app.apkPath)
            if (!src.exists()) throw IllegalStateException("Source APK inaccessible")
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "ExportedAPKs"
            ).apply { mkdirs() }
            val safeName = "${app.appName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}_v${app.versionName}.apk"
            val dest = File(outDir, safeName)
            src.copyTo(dest, overwrite = true)
            dest
        }
    }

    fun launchApkInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSigningSha256(pkg: PackageInfo): String {
        val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkg.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            pkg.signatures?.firstOrNull()?.toByteArray()
        } ?: return "Unavailable"
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }.take(35) + "…"
    }
}
