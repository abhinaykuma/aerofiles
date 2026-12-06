package com.expressive.files.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.expressive.files.data.AutomationActionRecord
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorLogEntry
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.JanitorTriggerType
import com.expressive.files.data.PreferencesDataStore
import com.expressive.files.data.RealFileRepository
import com.expressive.files.domain.fileops.AtomicFileOperations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * WorkManager background automation engine executing enabled rules cleanly on Dispatchers.IO.
 * Strictly opt-in: no rule executes unless user enables it or taps Run Now.
 */
class DownloadJanitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val dataStore = PreferencesDataStore(applicationContext)
        val repo = RealFileRepository(applicationContext, dataStore)

        val hasAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            repo.hasAllFilesAccess()
        }
        if (!hasAccess) return@withContext Result.retry()

        val singleRuleId = inputData.getString(KEY_SINGLE_RULE_ID)
        val filterTrigger = inputData.getString(KEY_TRIGGER_FILTER)?.let {
            runCatching { JanitorTriggerType.valueOf(it) }.getOrNull()
        }

        val allRules = dataStore.getJanitorRules()
        val rulesToRun = when {
            singleRuleId != null -> allRules.filter { it.id == singleRuleId }
            filterTrigger != null -> allRules.filter { it.isEnabled && it.triggerType == filterTrigger }
            else -> allRules.filter { it.isEnabled }
        }
        if (rulesToRun.isEmpty()) return@withContext Result.success()

        val now = System.currentTimeMillis()
        var lastLogTimestamp = 0L
        val timeFmt = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
        var totalAffected = 0
        val updatedRules = allRules.toMutableList()
        val scanTargets = mutableListOf<String>()
        val folderListingCache = HashMap<String, List<File>>()

        for (rule in rulesToRun) {
            val sourceDir = File(rule.sourceFolderPath)
            if (!sourceDir.exists() || !sourceDir.isDirectory) continue

            val dirFiles = folderListingCache.getOrPut(sourceDir.absolutePath) {
                runCatching { sourceDir.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
            }

            val exts = rule.extensions.map { it.trim().lowercase().removePrefix(".") }.filter { it.isNotEmpty() }.toSet()
            val minAgeMillis = rule.minAgeDays.coerceAtLeast(0) * 86_400_000L
            val regex = rule.filenameRegex.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it) }.getOrNull() }
            val hasPrefix = rule.namePrefixFilter.isNotBlank()

            // String checks first (zero disk stat) before size/lastModified checks
            var matchedFiles = dirFiles.filter { file ->
                if (!file.isFile) return@filter false
                val fileName = file.name
                if (fileName.startsWith(".")) return@filter false
                if (hasPrefix && !fileName.startsWith(rule.namePrefixFilter, ignoreCase = true)) return@filter false
                if (exts.isNotEmpty()) {
                    val dot = fileName.lastIndexOf('.')
                    val ext = if (dot >= 0 && dot < fileName.lastIndex) fileName.substring(dot + 1).lowercase() else ""
                    if (ext !in exts) return@filter false
                }
                if (regex != null && !regex.containsMatchIn(fileName)) return@filter false
                if (rule.minSizeBytes > 0L && file.length() < rule.minSizeBytes) return@filter false
                if (minAgeMillis > 0L && (now - file.lastModified()) < minAgeMillis) return@filter false
                true
            }

            // Size-prefiltered duplicate hash guard: only hash files that share the same byte size
            if (rule.checkDuplicateHash && matchedFiles.size > 1) {
                val bySize = matchedFiles.groupBy { it.length() }
                val duplicates = mutableListOf<File>()
                for ((_, group) in bySize) {
                    if (group.size < 2) continue
                    val seenHashes = HashSet<String>(group.size)
                    for (f in group) {
                        val hash = quickFileSha256(f) ?: continue
                        if (!seenHashes.add(hash)) duplicates += f
                    }
                }
                matchedFiles = duplicates
            }

            if (matchedFiles.isEmpty()) continue

            val records = mutableListOf<AutomationActionRecord>()
            when (rule.actionType) {
                JanitorActionType.MOVE_TO_FOLDER -> {
                    val destDir = File(rule.destinationFolderPath).apply { mkdirs() }
                    for (file in matchedFiles) {
                        val dest = repo.uniqueChild(destDir, file.name)
                        val ok = runCatching { AtomicFileOperations.atomicMove(file, dest) }.getOrDefault(false)
                        if (ok) {
                            records += AutomationActionRecord(file.absolutePath, dest.absolutePath, rule.actionType)
                            scanTargets += dest.absolutePath
                        }
                    }
                }

                JanitorActionType.COPY_TO_FOLDER -> {
                    val destDir = File(rule.destinationFolderPath).apply { mkdirs() }
                    for (file in matchedFiles) {
                        val dest = repo.uniqueChild(destDir, file.name)
                        val ok = runCatching { AtomicFileOperations.atomicCopy(file, dest); true }.getOrDefault(false)
                        if (ok) {
                            records += AutomationActionRecord(file.absolutePath, dest.absolutePath, rule.actionType)
                            scanTargets += dest.absolutePath
                        }
                    }
                }

                JanitorActionType.EXTRACT_ZIP -> {
                    val destBase = File(rule.destinationFolderPath.ifBlank { sourceDir.absolutePath }).apply { mkdirs() }
                    for (file in matchedFiles) {
                        if (!file.extension.equals("zip", ignoreCase = true)) continue
                        val targetDir = File(destBase, file.nameWithoutExtension).apply { mkdirs() }
                        val targetCanonical = targetDir.canonicalPath
                        val targetPrefix = if (targetCanonical.endsWith(File.separator)) {
                            targetCanonical
                        } else {
                            "$targetCanonical${File.separator}"
                        }
                        val extracted = runCatching {
                            ZipFile(file).use { zf ->
                                zf.entries().asSequence().forEach { entry ->
                                    val out = File(targetDir, entry.name)
                                    val outCanonical = out.canonicalPath
                                    if (outCanonical != targetCanonical && !outCanonical.startsWith(targetPrefix)) {
                                        return@forEach
                                    }
                                    if (entry.isDirectory) {
                                        out.mkdirs()
                                    } else if (outCanonical.startsWith(targetPrefix)) {
                                        out.parentFile?.mkdirs()
                                        zf.getInputStream(entry).use { ins ->
                                            AtomicFileOperations.atomicWrite(out) { fos -> ins.copyTo(fos) }
                                        }
                                    }
                                }
                            }
                            true
                        }.getOrDefault(false)
                        if (extracted) {
                            val trashRes = repo.moveToTrash(listOf(file.absolutePath))
                            if (trashRes.isSuccess) {
                                records += AutomationActionRecord(file.absolutePath, targetDir.absolutePath, rule.actionType)
                                scanTargets += targetDir.absolutePath
                            }
                        }
                    }
                }

                JanitorActionType.COMPRESS_WEBP -> {
                    val destDir = File(rule.destinationFolderPath.ifBlank { "${sourceDir.absolutePath}/WebP" }).apply { mkdirs() }
                    for (file in matchedFiles) {
                        val ext = file.extension.lowercase()
                        if (ext !in setOf("png", "jpg", "jpeg")) continue
                        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: continue
                        val outFile = repo.uniqueChild(destDir, "${file.nameWithoutExtension}.webp")
                        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION")
                            Bitmap.CompressFormat.WEBP
                        }
                        val ok = try {
                            runCatching {
                                AtomicFileOperations.atomicWrite(outFile) { fos -> bmp.compress(fmt, 85, fos) }
                                true
                            }.getOrDefault(false)
                        } finally {
                            bmp.recycle()
                        }
                        if (ok && outFile.exists() && outFile.length() > 0L) {
                            repo.moveToTrash(listOf(file.absolutePath))
                            records += AutomationActionRecord(file.absolutePath, outFile.absolutePath, rule.actionType)
                            scanTargets += outFile.absolutePath
                        }
                    }
                }

                JanitorActionType.LOCK_IN_VAULT -> {
                    for (file in matchedFiles) {
                        val enc = repo.encryptIntoVault(file.absolutePath)
                        enc.onSuccess { vaultFile ->
                            records += AutomationActionRecord(file.absolutePath, vaultFile.absolutePath, rule.actionType)
                        }
                    }
                }

                JanitorActionType.MOVE_TO_TRASH -> {
                    for (file in matchedFiles) {
                        val r = repo.moveToTrash(listOf(file.absolutePath))
                        if (r.getOrDefault(0) > 0) {
                            records += AutomationActionRecord(file.absolutePath, File(repo.getTrashDirectory(), file.name).absolutePath, rule.actionType)
                        }
                    }
                }

                JanitorActionType.UPLOAD_TO_DRIVE -> {
                    val candidates = if (singleRuleId != null || rule.lastRunTimestamp == 0L) {
                        matchedFiles.take(10)
                    } else {
                        matchedFiles.filter { it.lastModified() > rule.lastRunTimestamp }.take(10)
                    }
                    if (candidates.isNotEmpty()) {
                        postExternalSendNotification(rule, candidates)
                        candidates.forEach { f ->
                            records += AutomationActionRecord(f.absolutePath, rule.actionType.label, rule.actionType)
                        }
                    }
                }
            }

            if (records.isNotEmpty()) {
                totalAffected += records.size
                val logTimestamp = maxOf(System.currentTimeMillis(), lastLogTimestamp + 1L)
                lastLogTimestamp = logTimestamp
                val idx = updatedRules.indexOfFirst { it.id == rule.id }
                if (idx >= 0) {
                    updatedRules[idx] = rule.copy(lastRunTimestamp = logTimestamp, lastMovedCount = records.size)
                }
                dataStore.appendJanitorLog(
                    JanitorLogEntry(
                        timestampMillis = logTimestamp,
                        timestampLabel = timeFmt.format(Date(logTimestamp)),
                        ruleName = rule.name,
                        movedCount = records.size,
                        summary = "${rule.actionType.label}: ${records.size} file(s)",
                        actionRecords = records
                    )
                )
            }
        }

        if (scanTargets.isNotEmpty()) repo.scanMedia(scanTargets)
        dataStore.saveJanitorRules(updatedRules)

        // Re-arm ON_FILE_CREATED ContentUri trigger if still enabled
        if (filterTrigger == JanitorTriggerType.ON_FILE_CREATED || allRules.any { it.isEnabled && it.triggerType == JanitorTriggerType.ON_FILE_CREATED }) {
            JanitorScheduler.syncSchedules(applicationContext, updatedRules)
        }

        if (totalAffected > 0) {
            postSummaryNotification(totalAffected)
        }
        Result.success()
    }

    private fun postExternalSendNotification(rule: JanitorRule, files: List<File>) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "aerofiles_janitor_send"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Auto-Send & Drive Upload", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val uris = ArrayList(
            files.mapNotNull { file ->
                runCatching {
                    FileProvider.getUriForFile(applicationContext, "${applicationContext.packageName}.fileprovider", file)
                }.getOrNull()
            }
        )
        if (uris.isEmpty()) return

        val targetPkg = "com.google.android.apps.docs"
        val shareIntent = Intent().apply {
            if (uris.size == 1) {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_STREAM, uris.first())
            } else {
                action = Intent.ACTION_SEND_MULTIPLE
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            val pm = applicationContext.packageManager
            val hasPkg = runCatching { pm.getPackageInfo(targetPkg, 0); true }.getOrDefault(false)
            if (hasPkg) `package` = targetPkg
        }
        val chooser = Intent.createChooser(
            shareIntent,
            "Upload ${files.size} file(s) to Drive"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val pi = PendingIntent.getActivity(
            applicationContext,
            rule.id.hashCode(),
            chooser,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle("Ready to Upload to Drive")
            .setContentText("${rule.name}: ${files.size} new file(s) detected — tap to upload")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify(4300 + (rule.id.hashCode() and 0xFF), notif) }
    }

    private fun quickFileSha256(file: File): String? = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun postSummaryNotification(totalMoved: Int) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "aerofiles_janitor"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Automation Rules", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_sort_by_size)
            .setContentTitle("Automation finished")
            .setContentText("Processed $totalMoved file(s)")
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(4201, notif) }
    }

    companion object {
        const val KEY_SINGLE_RULE_ID = "single_rule_id"
        const val KEY_TRIGGER_FILTER = "trigger_filter"
    }
}

private fun RealFileRepository.getTrashMetadataSnapshotPath(fileName: String): String =
    ".trash/$fileName"

object JanitorScheduler {
    private const val DAILY_WORK_NAME = "aerofiles_daily_automation"
    private const val WIFI_CHARGING_WORK_NAME = "aerofiles_wifi_charging_automation"
    private const val FILE_CREATED_WORK_NAME = "aerofiles_content_trigger_automation"
    private const val IMMEDIATE_WORK_NAME = "aerofiles_immediate_janitor"

    fun syncSchedule(context: Context, anyRuleEnabled: Boolean) {
        if (!anyRuleEnabled) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(DAILY_WORK_NAME)
            wm.cancelUniqueWork(WIFI_CHARGING_WORK_NAME)
            wm.cancelUniqueWork(FILE_CREATED_WORK_NAME)
        }
    }

    fun syncSchedules(context: Context, rules: List<JanitorRule>) = runCatching {
        val wm = WorkManager.getInstance(context)
        val hasFileCreated = rules.any { it.isEnabled && it.triggerType == JanitorTriggerType.ON_FILE_CREATED }
        val hasDaily = rules.any { it.isEnabled && it.triggerType == JanitorTriggerType.PERIODIC_DAILY }
        val hasWifiCharging = rules.any { it.isEnabled && it.triggerType == JanitorTriggerType.ON_WIFI_CHARGING }

        if (hasFileCreated) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(MediaStore.Files.getContentUri("external"), true)
                .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(10, TimeUnit.SECONDS)
                .build()
            val req = OneTimeWorkRequestBuilder<DownloadJanitorWorker>()
                .setConstraints(constraints)
                .setInputData(Data.Builder().putString(DownloadJanitorWorker.KEY_TRIGGER_FILTER, JanitorTriggerType.ON_FILE_CREATED.name).build())
                .build()
            wm.enqueueUniqueWork(FILE_CREATED_WORK_NAME, ExistingWorkPolicy.KEEP, req)
        } else {
            wm.cancelUniqueWork(FILE_CREATED_WORK_NAME)
        }

        if (hasDaily) {
            val req = PeriodicWorkRequestBuilder<DownloadJanitorWorker>(24, TimeUnit.HOURS)
                .setInputData(Data.Builder().putString(DownloadJanitorWorker.KEY_TRIGGER_FILTER, JanitorTriggerType.PERIODIC_DAILY.name).build())
                .build()
            wm.enqueueUniquePeriodicWork(DAILY_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(DAILY_WORK_NAME)
        }

        if (hasWifiCharging) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresCharging(true)
                .build()
            val req = PeriodicWorkRequestBuilder<DownloadJanitorWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(Data.Builder().putString(DownloadJanitorWorker.KEY_TRIGGER_FILTER, JanitorTriggerType.ON_WIFI_CHARGING.name).build())
                .build()
            wm.enqueueUniquePeriodicWork(WIFI_CHARGING_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(WIFI_CHARGING_WORK_NAME)
        }
    }

    fun runNow(context: Context, singleRuleId: String? = null): java.util.UUID {
        val data = Data.Builder().apply {
            if (singleRuleId != null) putString(DownloadJanitorWorker.KEY_SINGLE_RULE_ID, singleRuleId)
        }.build()
        val request = OneTimeWorkRequestBuilder<DownloadJanitorWorker>()
            .setInputData(data)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        return request.id
    }
}
