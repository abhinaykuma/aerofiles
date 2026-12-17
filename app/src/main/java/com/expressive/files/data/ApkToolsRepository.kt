package com.expressive.files.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * APK Inspector, Extractor & Installer powered by PackageManager + FileProvider.
 */
class ApkToolsRepository(private val context: Context) {

    @SuppressLint("QueryPermissionsNeeded")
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
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getInstalledPackages(flags)
            }
            packages.mapNotNull { pkg ->
                val appInfo = pkg.applicationInfo ?: return@mapNotNull null
                val sourceDir = appInfo.sourceDir?.takeIf { it.isNotBlank() }
                    ?: appInfo.publicSourceDir?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (isSys && !includeSystem) return@mapNotNull null
                val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg.packageName)
                val apkFile = File(sourceDir)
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
                    apkPath = sourceDir,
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
            val outDir = ImageProcessor.resolveWritablePublicOrAppDir(
                context = context,
                publicDirType = Environment.DIRECTORY_DOWNLOADS,
                subDirName = "ExportedAPKs"
            )
            val safeName = "${app.appName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}_v${app.versionName}.apk"
            val dest = File(outDir, safeName)

            if (app.apkPath.startsWith("content://")) {
                val uri = Uri.parse(app.apkPath)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    AtomicFileOperations.atomicWrite(dest) { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                } ?: throw IllegalStateException("Source APK URI inaccessible")
            } else {
                val src = File(app.apkPath)
                if (!src.exists() || !src.canRead()) throw IllegalStateException("Source APK inaccessible")
                AtomicFileOperations.atomicCopy(src, dest)
            }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), null, null)
            dest
        }
    }

    fun launchApkInstaller(apkFile: File): Result<Unit> {
        return runCatching {
            val uri = if (apkFile.path.startsWith("content:/") && !apkFile.exists()) {
                val normalized = if (apkFile.path.startsWith("content://")) {
                    apkFile.path
                } else {
                    apkFile.path.replaceFirst("content:/", "content://")
                }
                Uri.parse(normalized)
            } else {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
            }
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
            val signingInfo = pkg.signingInfo
            val cert = signingInfo?.apkContentsSigners?.firstOrNull()
                ?: signingInfo?.signingCertificateHistory?.firstOrNull()
            cert?.toByteArray()
        } else {
            pkg.signatures?.firstOrNull()?.toByteArray()
        } ?: return "Unavailable"
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }.take(35) + "…"
    }
}
