package com.expressive.files.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.expressive.files.BuildConfig
import com.expressive.files.MainActivity
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.domain.updater.ApkVerificationResult
import com.expressive.files.domain.updater.ApkVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

@Immutable
data class AppUpdateInfo(
    val versionTag: String,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val assetName: String,
    val assetSizeBytes: Long,
    val expectedSha256: String? = null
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
                instanceFollowRedirects = true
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
                val releaseTitle = json.optString("name", "").trim()
                val versionSource = tagName.ifBlank { releaseTitle }
                val releaseNotes = json.optString("body", "").ifBlank {
                    "Includes performance improvements and stability fixes."
                }
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                var shaAssetUrl = ""
                if (assets != null) {
                    var fallbackUrl = ""
                    var fallbackName = ""
                    var fallbackSize = 0L
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        val lower = name.lowercase()
                        val url = asset.optString("browser_download_url", "")
                        if (lower.endsWith(".sha256") || lower.endsWith(".sha256sum")) {
                            if (shaAssetUrl.isEmpty() || "foss" !in lower) shaAssetUrl = url
                            continue
                        }
                        if (!lower.endsWith(".apk")) continue
                        val size = asset.optLong("size", 0L)
                        val isFossAsset = "foss" in lower || "fdroid" in lower
                        if (!isFossAsset) {
                            if (apkUrl.isEmpty() || ("full" in lower && "full" !in apkName.lowercase())) {
                                apkUrl = url
                                apkName = name
                                apkSize = size
                            }
                        } else if (fallbackUrl.isEmpty()) {
                            fallbackUrl = url
                            fallbackName = name
                            fallbackSize = size
                        }
                    }
                    if (apkUrl.isEmpty()) {
                        apkUrl = fallbackUrl
                        apkName = fallbackName
                        apkSize = fallbackSize
                    }
                }

                if (versionSource.isBlank() || apkUrl.isBlank()) {
                    return@runCatching null
                }

                val cleanRemote = extractVersionString(versionSource)
                    .ifBlank { versionSource.removePrefix("v").removePrefix("V") }
                if (!isNewerVersion(cleanRemote, BuildConfig.VERSION_NAME)) {
                    return@runCatching null
                }

                val expectedSha = extractSha256FromRelease(
                    shaAssetUrl = shaAssetUrl,
                    apkName = apkName,
                    releaseBody = releaseNotes
                )

                AppUpdateInfo(
                    versionTag = tagName.ifBlank { "v$cleanRemote" },
                    versionName = cleanRemote,
                    changelog = releaseNotes,
                    downloadUrl = apkUrl,
                    assetName = apkName.ifBlank { "AeroFiles-$cleanRemote.apk" },
                    assetSizeBytes = apkSize,
                    expectedSha256 = expectedSha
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

            val safeAssetName = File(update.assetName.ifBlank { "AeroFiles-${update.versionName}.apk" }).name
                .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            val destFile = File(updatesDir, safeAssetName)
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
                    AtomicFileOperations.atomicWrite(destFile) { output ->
                        val buffer = ByteArray(16 * 1024)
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
                when (val check = ApkVerifier.verifyDownloadedApk(context, destFile, update.assetSizeBytes, update.expectedSha256)) {
                    is ApkVerificationResult.Valid -> Unit
                    is ApkVerificationResult.Invalid -> throw IllegalStateException(check.reason)
                }
                onProgress(1f, downloaded, totalBytes.coerceAtLeast(downloaded))
                destFile
            } finally {
                conn.disconnect()
            }
        }
    }

    internal fun extractSha256FromRelease(
        shaAssetUrl: String,
        apkName: String,
        releaseBody: String
    ): String? {
        if (shaAssetUrl.isNotBlank()) {
            val remoteText = runCatching {
                val c = (URL(shaAssetUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    setRequestProperty("User-Agent", "AeroFiles-Android/${BuildConfig.VERSION_NAME}")
                }
                try {
                    if (c.responseCode in 200..299) {
                        c.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        ""
                    }
                } finally {
                    c.disconnect()
                }
            }.getOrDefault("")
            val hexRegex = Regex("""\b([a-fA-F0-9]{64})\b""")
            if (apkName.isNotBlank()) {
                remoteText.lines().firstOrNull { apkName.lowercase() in it.lowercase() }?.let { matchingLine ->
                    hexRegex.find(matchingLine)?.groupValues?.getOrNull(1)?.let { return it.lowercase() }
                }
            }
            hexRegex.find(remoteText)?.groupValues?.getOrNull(1)?.let {
                return it.lowercase()
            }
        }

        // Look for line containing the chosen APK name first
        val hexRegex = Regex("""\b([a-fA-F0-9]{64})\b""")
        val lines = releaseBody.lines()
        if (apkName.isNotBlank()) {
            lines.firstOrNull { apkName.lowercase() in it.lowercase() }?.let { matchingLine ->
                hexRegex.find(matchingLine)?.groupValues?.getOrNull(1)?.let { return it.lowercase() }
            }
        }
        val labeledLine = lines.firstOrNull { line ->
            ("sha-256" in line.lowercase() || "sha256" in line.lowercase()) && "foss" !in line.lowercase()
        } ?: return null
        return hexRegex.find(labeledLine)?.groupValues?.getOrNull(1)?.lowercase()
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

    private const val UPDATE_CHANNEL_ID = "aerofiles_updates"
    private const val UPDATE_NOTIF_ID = 9014
    private const val UPDATE_WORK_NAME = "aerofiles_periodic_update_check"
    const val EXTRA_OPEN_APP_UPDATE = "open_app_update"

    fun showUpdateAvailableNotification(context: Context, update: AppUpdateInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                UPDATE_CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifies when a new AeroFiles release is available on GitHub."
            }
            nm.createNotificationChannel(channel)
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_APP_UPDATE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIF_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = "AeroFiles ${update.versionTag} is ready (installed v${BuildConfig.VERSION_NAME})."
        val details = "$summary\n${update.changelog.trim().take(240)}"
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("AeroFiles ${update.versionTag} available")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching { nm.notify(UPDATE_NOTIF_ID, notification) }
    }

    fun scheduleBackgroundUpdateChecks(context: Context) {
        if (!BuildConfig.ENABLE_SELF_UPDATER) {
            WorkManager.getInstance(context).cancelUniqueWork(UPDATE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UPDATE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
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

    private fun extractVersionString(raw: String): String {
        return Regex("""\d+(?:\.\d+)*""").find(raw.trim())?.value.orEmpty()
    }

    private fun parseNumericParts(ver: String): List<Int> {
        val core = extractVersionString(ver)
        if (core.isEmpty()) return listOf(0)
        return core.split('.').map { part ->
            part.toIntOrNull() ?: 0
        }
    }
}

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return Result.success()
        val res = UpdateChecker.checkLatestRelease()
        val info = res.getOrNull()
        if (info != null) {
            UpdateChecker.showUpdateAvailableNotification(applicationContext, info)
        }
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}
