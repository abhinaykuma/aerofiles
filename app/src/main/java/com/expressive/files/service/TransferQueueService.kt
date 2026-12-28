package com.expressive.files.service

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.expressive.files.MainActivity
import com.expressive.files.data.StoragePermissionHelper
import com.expressive.files.data.formatFileSize
import com.expressive.files.domain.transfer.TransferQueueManager
import com.expressive.files.domain.transfer.TransferTask
import com.expressive.files.domain.transfer.TransferTaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Unified Foreground Service backed by `FOREGROUND_SERVICE_TYPE_DATA_SYNC` that keeps
 * multi-gigabyte copy/move jobs, SMB/FTP/WebDAV network transfers, archive operations, and
 * Office-to-PDF conversions alive when the user switches apps.
 *
 * ### Lifecycle & Notification Actions
 * - Started automatically whenever [TransferQueueManager] enqueues work ([startIfNeeded]).
 * - Subscribes to [TransferQueueManager.tasks] and renders live file name, progress %, and
 *   transfer speed (`MB/s` or `KB/s`), along with **Pause / Resume** and **Cancel** notification buttons.
 * - Calls [ServiceCompat.stopForeground] and [stopSelf] automatically as soon as the queue empties.
 */
class TransferQueueService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> TransferQueueManager.togglePauseActive()
            ACTION_CANCEL -> TransferQueueManager.cancelActive()
            else -> Unit
        }

        val activeTask = TransferQueueManager.tasks.value.firstOrNull {
            it.status == TransferTaskStatus.RUNNING ||
                it.status == TransferTaskStatus.PAUSED ||
                it.status == TransferTaskStatus.QUEUED ||
                it.status == TransferTaskStatus.WAITING_CONFLICT
        }
        if (!startForegroundSafe(activeTask)) {
            return START_NOT_STICKY
        }

        if (!TransferQueueManager.hasPendingOrRunningWork()) {
            stopServiceCleanly(startId)
            return START_NOT_STICKY
        }

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                TransferQueueManager.tasks.collect { list ->
                    val current = list.firstOrNull {
                        it.status == TransferTaskStatus.RUNNING ||
                            it.status == TransferTaskStatus.PAUSED ||
                            it.status == TransferTaskStatus.WAITING_CONFLICT ||
                            it.status == TransferTaskStatus.QUEUED
                    }
                    if (current == null) {
                        stopServiceCleanly()
                    } else {
                        updateNotification(current)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        TransferQueueManager.cancelAll()
        _serviceStatusMessage.value = "Background transfer timed out by system limit"
        stopServiceCleanly(startId)
    }

    private fun startForegroundSafe(task: TransferTask?): Boolean {
        ensureChannel()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(task), fgsType)
            true
        } catch (t: Throwable) {
            _serviceStatusMessage.value =
                "Background notification unavailable: ${t.localizedMessage ?: "System restriction"}"
            stopServiceCleanly()
            false
        }
    }

    @SuppressLint("MissingPermission", "NotificationPermission")
    private fun updateNotification(task: TransferTask) {
        if (!StoragePermissionHelper.hasNotificationPermission(this)) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(task)) }
    }

    private fun buildNotification(task: TransferTask?): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            200,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            201,
            Intent(this, TransferQueueService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            202,
            Intent(this, TransferQueueService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isPaused = task?.status == TransferTaskStatus.PAUSED
        val pct = ((task?.progressFraction ?: 0f) * 100f).toInt().coerceIn(0, 100)
        val indeterminate = (task?.totalBytes ?: 0L) <= 0L
        val title = when {
            task == null -> "AeroFiles Transfer Queue"
            isPaused -> "Paused: ${task.currentFileName.ifBlank { task.title }}"
            task.status == TransferTaskStatus.WAITING_CONFLICT -> "Conflict: ${task.currentFileName}"
            else -> "${task.type.label}: ${task.currentFileName.ifBlank { task.title }}"
        }
        val speedVal = task?.speedBytesPerSec ?: 0L
        val speedText = if (speedVal > 0L) {
            "${formatFileSize(speedVal)}/s"
        } else {
            if (isPaused) "Paused" else "Processing"
        }
        val contentText = if (!indeterminate) "$pct% • $speedText" else speedText

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setProgress(100, pct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (isPaused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun stopServiceCleanly(startId: Int? = null) {
        observerJob?.cancel()
        observerJob = null
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Background Transfers & Conversions",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "aerofiles_transfer_queue"
        private const val NOTIFICATION_ID = 7401
        private const val ACTION_START = "${com.expressive.files.BuildConfig.APPLICATION_ID}.action.QUEUE_START"
        private const val ACTION_TOGGLE_PAUSE = "${com.expressive.files.BuildConfig.APPLICATION_ID}.action.QUEUE_TOGGLE_PAUSE"
        private const val ACTION_CANCEL = "${com.expressive.files.BuildConfig.APPLICATION_ID}.action.QUEUE_CANCEL"

        private val _serviceStatusMessage = MutableStateFlow<String?>(null)
        val serviceStatusMessage: StateFlow<String?> = _serviceStatusMessage.asStateFlow()

        fun consumeServiceStatusMessage() {
            _serviceStatusMessage.value = null
        }

        fun canStartForegroundService(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val pkg = context.packageName
            return am.runningAppProcesses.orEmpty().any { proc ->
                proc.processName == pkg && (
                    proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
                        proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
                    )
            }
        }

        fun startIfNeeded(context: Context) {
            if (!canStartForegroundService(context)) {
                _serviceStatusMessage.value = "Transfer running in-app (background service restricted)"
                return
            }
            val intent = Intent(context, TransferQueueService::class.java).setAction(ACTION_START)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (err: Throwable) {
                _serviceStatusMessage.value =
                    "Background notification unavailable: ${err.localizedMessage ?: "System restriction"}"
            }
        }
    }
}
