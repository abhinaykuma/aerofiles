package com.expressive.files.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorLogEntry
import com.expressive.files.data.PreferencesDataStore
import com.expressive.files.data.RealFileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WorkManager background automation engine executing enabled JanitorRule items on Dispatchers.IO.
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

        val rules = dataStore.getJanitorRules()
        val activeRules = rules.filter { it.isEnabled }
        if (activeRules.isEmpty()) return@withContext Result.success()

        val now = System.currentTimeMillis()
        val timeFmt = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
        var totalMoved = 0
        val updatedRules = rules.toMutableList()
        val scanTargets = mutableListOf<String>()

        for (rule in activeRules) {
            val sourceDir = File(rule.sourceFolderPath)
            if (!sourceDir.exists() || !sourceDir.isDirectory) continue
            val exts = rule.extensions.map { it.trim().lowercase().removePrefix(".") }.toSet()
            val minAgeMillis = rule.minAgeDays.coerceAtLeast(0) * 86_400_000L

            val matchedFiles = sourceDir.listFiles().orEmpty().filter { file ->
                if (!file.isFile || file.name.startsWith(".")) return@filter false
                val extOk = exts.isEmpty() || file.extension.lowercase() in exts
                val prefixOk = rule.namePrefixFilter.isBlank() ||
                    file.name.startsWith(rule.namePrefixFilter, ignoreCase = true)
                val ageOk = (now - file.lastModified()) >= minAgeMillis
                extOk && prefixOk && ageOk
            }

            if (matchedFiles.isEmpty()) continue

            var ruleMoved = 0
            when (rule.actionType) {
                JanitorActionType.MOVE_TO_FOLDER -> {
                    val destDir = File(rule.destinationFolderPath).apply { mkdirs() }
                    for (file in matchedFiles) {
                        val dest = repo.uniqueChild(destDir, file.name)
                        val ok = file.renameTo(dest) || run {
                            file.copyTo(dest, overwrite = true)
                            file.delete()
                        }
                        if (ok) {
                            ruleMoved++
                            scanTargets += dest.absolutePath
                        }
                    }
                }
                JanitorActionType.MOVE_TO_TRASH -> {
                    val res = repo.moveToTrash(matchedFiles.map { it.absolutePath })
                    ruleMoved = res.getOrDefault(0)
                }
            }

            if (ruleMoved > 0) {
                totalMoved += ruleMoved
                val idx = updatedRules.indexOfFirst { it.id == rule.id }
                if (idx >= 0) {
                    updatedRules[idx] = rule.copy(lastRunTimestamp = now, lastMovedCount = ruleMoved)
                }
                dataStore.appendJanitorLog(
                    JanitorLogEntry(
                        timestampMillis = now,
                        timestampLabel = timeFmt.format(Date(now)),
                        ruleName = rule.name,
                        movedCount = ruleMoved,
                        summary = "${rule.actionType.label}: $ruleMoved file(s)"
                    )
                )
            }
        }

        if (scanTargets.isNotEmpty()) repo.scanMedia(scanTargets)
        dataStore.saveJanitorRules(updatedRules)

        if (totalMoved > 0) {
            postSummaryNotification(totalMoved)
        }
        Result.success()
    }

    private fun postSummaryNotification(totalMoved: Int) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "aerofiles_janitor"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Download Janitor",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_sort_by_size)
            .setContentTitle("Download Janitor finished")
            .setContentText("Organized $totalMoved file(s) automatically")
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(4201, notif) }
    }
}

object JanitorScheduler {
    private const val PERIODIC_WORK_NAME = "aerofiles_periodic_janitor"
    private const val IMMEDIATE_WORK_NAME = "aerofiles_immediate_janitor"

    fun syncSchedule(context: Context, anyRuleEnabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (anyRuleEnabled) {
            val request = PeriodicWorkRequestBuilder<DownloadJanitorWorker>(12, TimeUnit.HOURS).build()
            wm.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }

    fun runNow(context: Context): java.util.UUID {
        val request = OneTimeWorkRequestBuilder<DownloadJanitorWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        return request.id
    }
}
