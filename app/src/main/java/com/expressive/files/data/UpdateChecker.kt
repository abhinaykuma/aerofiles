package com.expressive.files.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.expressive.files.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Immutable
data class AppUpdateInfo(
    val versionTag: String,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val assetName: String,
    val assetSizeBytes: Long
)

@Immutable
data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val awaitingInstallPermission: Boolean = false,
    val statusLabel: String = "v${BuildConfig.VERSION_NAME} • Up to date",
    val errorMessage: String? = null
)

/**
 * Non-blocking GitHub Releases updater targeting abhinaykuma/aerofiles.
 */
object UpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/abhinaykuma/aerofiles/releases/latest"

    suspend fun checkLatestRelease(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                useCaches = false
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "AeroFiles-Android/${BuildConfig.VERSION_NAME}")
            }

            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@runCatching null
                }
                if (code !in 200..299) {
                    throw IllegalStateException("GitHub API HTTP $code")
                }

                val bodyText = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(bodyText)
                val tagName = json.optString("tag_name", "").trim()
                val releaseNotes = json.optString("body", "").ifBlank {
                    "Includes performance improvements and stability fixes."
                }
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            apkName = name
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }

                if (tagName.isBlank() || apkUrl.isBlank()) {
                    return@runCatching null
                }

                val cleanRemote = tagName.removePrefix("v").removePrefix("V")
                if (!isNewerVersion(cleanRemote, BuildConfig.VERSION_NAME)) {
                    return@runCatching null
                }

                AppUpdateInfo(
                    versionTag = tagName,
                    versionName = cleanRemote,
                    changelog = releaseNotes,
                    downloadUrl = apkUrl,
                    assetName = apkName.ifBlank { "AeroFiles-$cleanRemote.apk" },
                    assetSizeBytes = apkSize
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = (context.getExternalFilesDir("updates") ?: File(context.filesDir, "updates"))
                .apply { mkdirs() }

            // Clean any stale update APKs before downloading
            updatesDir.listFiles().orEmpty().forEach { existing ->
                if (existing.isFile && existing.name.endsWith(".apk", ignoreCase = true)) {
                    existing.delete()
                }
            }

            val destFile = File(updatesDir, update.assetName.ifBlank { "AeroFiles-${update.versionName}.apk" })
            val conn = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "AeroFiles-Android/${BuildConfig.VERSION_NAME}")
            }

            try {
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP ${conn.responseCode})")
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: update.assetSizeBytes
                var downloaded = 0L
                var lastEmit = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                val frac = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                onProgress(frac, downloaded, totalBytes)
                                lastEmit = now
                            }
                        }
                    }
                }
                onProgress(1f, downloaded, totalBytes.coerceAtLeast(downloaded))
                destFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun buildInstallPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildPackageInstallerIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    internal fun isNewerVersion(remote: String, local: String): Boolean {
        val remoteParts = parseNumericParts(remote)
        val localParts = parseNumericParts(local)
        val count = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until count) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseNumericParts(ver: String): List<Int> {
        val core = ver.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return core.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}
