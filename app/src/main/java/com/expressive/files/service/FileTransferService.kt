package com.expressive.files.service

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.expressive.files.MainActivity
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.TransferConflictPrompt
import com.expressive.files.data.TransferTaskState
import com.expressive.files.data.formatFileSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentLinkedQueue

class FileTransferService : Service() {

    private data class QueuedJob(
        val sourcePaths: List<String>,
        val destDirPath: String,
        val isMove: Boolean
    )

    private val transferErrorHandler = CoroutineExceptionHandler { _, throwable ->
        _completionEvents.value = "Transfer interrupted: ${throwable.localizedMessage ?: "I/O error"}"
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + transferErrorHandler)
    private var isWorkerRunning = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> {
                togglePauseInternal()
                val cur = _transferState.value
                val pct = ((cur?.progressFraction ?: 0f) * 100f).toInt().coerceIn(0, 100)
                if (!startForegroundCompat(cur?.currentFileName ?: "File transfer", pct, isPausedFlag)) {
                    return START_NOT_STICKY
                }
                if (!isWorkerRunning) stopSelf(startId)
            }
            ACTION_CANCEL -> {
                cancelInternal()
                if (!startForegroundCompat("Cancelling transfer…", 0, false)) {
                    return START_NOT_STICKY
                }
                if (!isWorkerRunning) stopSelf(startId)
            }
            ACTION_START_TRANSFER -> {
                val sources = intent.getStringArrayListExtra(EXTRA_SOURCES) ?: arrayListOf()
                val dest = intent.getStringExtra(EXTRA_DEST_DIR) ?: ""
                val isMove = intent.getBooleanExtra(EXTRA_IS_MOVE, false)
                if (sources.isNotEmpty() && dest.isNotBlank()) {
                    if (!startForegroundCompat("Preparing transfer…", 0, false)) {
                        return START_NOT_STICKY
                    }
                    jobQueue.add(QueuedJob(sources, dest, isMove))
                    launchWorkerIfNeeded()
                } else {
                    startForegroundCompat("Transfer idle", 0, false)
                    stopSelf(startId)
                }
            }
            else -> {
                if (!startForegroundCompat("File transfer", 0, false)) {
                    return START_NOT_STICKY
                }
                if (!isWorkerRunning) {
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelInternal()
        jobQueue.clear()
        _transferState.value = null
        _completionEvents.value = "Background transfer timed out by system limit"
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    private fun launchWorkerIfNeeded() {
        if (isWorkerRunning) return
        isWorkerRunning = true
        serviceScope.launch {
            try {
                while (true) {
                    val job = jobQueue.poll() ?: break
                    runCatching { executeJob(job) }.onFailure { err ->
                        _completionEvents.value = "Transfer failed: ${err.localizedMessage ?: "Permission or I/O error"}"
                    }
                }
            } finally {
                isWorkerRunning = false
                _transferState.value = null
                runCatching { ServiceCompat.stopForeground(this@FileTransferService, ServiceCompat.STOP_FOREGROUND_REMOVE) }
                stopSelf()
            }
        }
    }

    private suspend fun executeJob(job: QueuedJob) {
        cancelRequested = false
        isPausedFlag = false
        cachedApplyAllAction = null

        val filePairs = mutableListOf<Pair<File, File>>()
        val destRoot = File(job.destDirPath).apply { mkdirs() }
        for (srcPath in job.sourcePaths) {
            val src = File(srcPath)
            if (!src.exists()) continue
            collectCopyPairs(src, File(destRoot, src.name), filePairs)
        }

        val totalBytes = filePairs.sumOf { (src, _) -> src.length() }.coerceAtLeast(1L)
        var totalCopied = 0L
        var completed = 0
        val scannedPaths = mutableListOf<String>()

        for (index in filePairs.indices) {
            if (cancelRequested) break
            val (srcFile, initialTarget) = filePairs[index]
            var targetFile = initialTarget

            if (targetFile.absolutePath == srcFile.absolutePath) {
                completed++
                continue
            }

            // Smart collision handling
            if (targetFile.exists()) {
                val chosen = cachedApplyAllAction ?: requestConflictResolution(srcFile, targetFile)
                when (chosen) {
                    TransferConflictAction.SKIP -> {
                        totalCopied += srcFile.length()
                        completed++
                        continue
                    }
                    TransferConflictAction.KEEP_BOTH -> {
                        targetFile = uniqueTarget(targetFile.parentFile ?: destRoot, targetFile.name)
                    }
                    TransferConflictAction.OVERWRITE_IF_NEWER -> {
                        if (srcFile.lastModified() <= targetFile.lastModified()) {
                            totalCopied += srcFile.length()
                            completed++
                            continue
                        }
                    }
                    TransferConflictAction.REPLACE -> Unit
                }
            }

            targetFile.parentFile?.mkdirs()

            // Fast rename path for Move on same volume when target didn't exist
            if (job.isMove && !targetFile.exists() && srcFile.renameTo(targetFile)) {
                totalCopied += targetFile.length()
                completed++
                scannedPaths += targetFile.absolutePath
                scannedPaths += srcFile.absolutePath
                publishState(srcFile.name, totalCopied, totalBytes, 0L, filePairs.size - completed, completed, job.isMove)
                continue
            }

            // Streaming 8192-byte copy loop with Pause/Resume gate
            val buffer = ByteArray(8192)
            var lastTickTime = System.currentTimeMillis()
            var bytesInWindow = 0L
            var currentSpeed = 0L

            FileInputStream(srcFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    while (true) {
                        if (cancelRequested) break
                        if (isPausedFlag) {
                            publishState(srcFile.name, totalCopied, totalBytes, 0L, filePairs.size - completed, completed, job.isMove)
                            pauseGate?.await()
                            if (cancelRequested) break
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        totalCopied += read
                        bytesInWindow += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastTickTime
                        if (elapsed >= 300L) {
                            currentSpeed = (bytesInWindow * 1000L) / elapsed.coerceAtLeast(1L)
                            bytesInWindow = 0L
                            lastTickTime = now
                            publishState(
                                fileName = srcFile.name,
                                copied = totalCopied,
                                total = totalBytes,
                                speed = currentSpeed,
                                remaining = filePairs.size - completed,
                                completed = completed,
                                isMove = job.isMove
                            )
                        }
                    }
                }
            }

            if (cancelRequested) {
                runCatching { targetFile.delete() }
                break
            }

            if (job.isMove) {
                runCatching { srcFile.delete() }
                scannedPaths += srcFile.absolutePath
            }
            scannedPaths += targetFile.absolutePath
            completed++
            publishState(srcFile.name, totalCopied, totalBytes, currentSpeed, filePairs.size - completed, completed, job.isMove)
        }

        if (job.isMove && !cancelRequested) {
            job.sourcePaths.forEach { p ->
                val f = File(p)
                if (f.exists() && f.isDirectory) f.deleteRecursively()
            }
        }

        if (scannedPaths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(applicationContext, scannedPaths.toTypedArray(), null, null)
            }
        }

        _completionEvents.tryEmit(
            if (cancelRequested) "Transfer cancelled ($completed completed)"
            else "${if (job.isMove) "Moved" else "Copied"} $completed file(s)"
        )
    }

    private suspend fun requestConflictResolution(
        srcFile: File,
        destFile: File
    ): TransferConflictAction {
        val deferred = CompletableDeferred<Pair<TransferConflictAction, Boolean>>()
        conflictDeferred = deferred
        val current = _transferState.value ?: TransferTaskState(
            currentFileName = srcFile.name,
            bytesCopied = 0L,
            totalBytes = srcFile.length().coerceAtLeast(1L),
            speedBytesPerSec = 0L,
            progressFraction = 0f,
            isPaused = false,
            queuedCount = 1,
            completedCount = 0,
            isMove = false
        )
        _transferState.value = current.copy(
            pendingConflict = TransferConflictPrompt(
                sourceName = srcFile.name,
                destPath = destFile.absolutePath,
                sourceSizeLabel = formatFileSize(srcFile.length()),
                destSizeLabel = formatFileSize(destFile.length()),
                sourceNewer = srcFile.lastModified() > destFile.lastModified()
            )
        )
        val (action, applyAll) = deferred.await()
        conflictDeferred = null
        _transferState.value = _transferState.value?.copy(pendingConflict = null)
        if (applyAll) cachedApplyAllAction = action
        return action
    }

    private var cachedApplyAllAction: TransferConflictAction? = null

    private fun collectCopyPairs(src: File, target: File, out: MutableList<Pair<File, File>>) {
        if (src.isDirectory) {
            src.listFiles().orEmpty().forEach { child ->
                collectCopyPairs(child, File(target, child.name), out)
            }
        } else {
            out += src to target
        }
    }

    private fun uniqueTarget(parent: File, baseName: String): File {
        var candidate = File(parent, baseName)
        if (!candidate.exists()) return candidate
        val stem = baseName.substringBeforeLast('.', baseName)
        val ext = if (baseName.contains('.')) ".${baseName.substringAfterLast('.')}" else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(parent, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    private fun publishState(
        fileName: String,
        copied: Long,
        total: Long,
        speed: Long,
        remaining: Int,
        completed: Int,
        isMove: Boolean
    ) {
        val fraction = (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        _transferState.value = TransferTaskState(
            currentFileName = fileName,
            bytesCopied = copied,
            totalBytes = total,
            speedBytesPerSec = speed,
            progressFraction = fraction,
            isPaused = isPausedFlag,
            queuedCount = remaining,
            completedCount = completed,
            isMove = isMove,
            pendingConflict = _transferState.value?.pendingConflict
        )
        updateNotification(fileName, (fraction * 100).toInt(), isPausedFlag)
    }

    private fun startForegroundCompat(title: String, percent: Int, paused: Boolean): Boolean {
        ensureNotificationChannel()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(title, percent, paused), fgsType)
            true
        } catch (t: Throwable) {
            _transferState.value = null
            _completionEvents.value = "Transfer could not start in foreground: ${t.localizedMessage ?: "Background restriction"}"
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf()
            false
        }
    }

    private fun updateNotification(fileName: String, percent: Int, paused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(fileName, percent, paused)) }
    }

    private fun buildNotification(fileName: String, percent: Int, paused: Boolean): android.app.Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this, 101,
            Intent(this, FileTransferService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this, 102,
            Intent(this, FileTransferService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (paused) "Paused: $fileName" else "Transferring: $fileName")
            .setContentText("$percent% complete")
            .setContentIntent(openAppIntent)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (paused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(CHANNEL_ID, "File Transfers", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        cancelInternal()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "aerofiles_transfers"
        private const val NOTIFICATION_ID = 7301
        private const val ACTION_START_TRANSFER = "com.expressive.files.action.START_TRANSFER"
        private const val ACTION_TOGGLE_PAUSE = "com.expressive.files.action.TOGGLE_PAUSE"
        private const val ACTION_CANCEL = "com.expressive.files.action.CANCEL"
        private const val EXTRA_SOURCES = "extra_sources"
        private const val EXTRA_DEST_DIR = "extra_dest_dir"
        private const val EXTRA_IS_MOVE = "extra_is_move"

        private val jobQueue = ConcurrentLinkedQueue<QueuedJob>()

        @Volatile
        private var isPausedFlag = false

        @Volatile
        private var cancelRequested = false

        @Volatile
        private var pauseGate: CompletableDeferred<Unit>? = null

        @Volatile
        private var conflictDeferred: CompletableDeferred<Pair<TransferConflictAction, Boolean>>? = null

        private val _transferState = MutableStateFlow<TransferTaskState?>(null)
        val transferState: StateFlow<TransferTaskState?> = _transferState.asStateFlow()

        private val _completionEvents = MutableStateFlow<String?>(null)
        val completionEvents: StateFlow<String?> = _completionEvents.asStateFlow()

        fun consumeCompletionEvent() {
            _completionEvents.value = null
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

        fun enqueue(context: Context, sourcePaths: List<String>, destDirPath: String, isMove: Boolean) {
            if (!canStartForegroundService(context)) {
                _completionEvents.value = "Could not start background transfer: open AeroFiles to begin"
                return
            }
            val intent = Intent(context, FileTransferService::class.java).apply {
                action = ACTION_START_TRANSFER
                putStringArrayListExtra(EXTRA_SOURCES, ArrayList(sourcePaths))
                putExtra(EXTRA_DEST_DIR, destDirPath)
                putExtra(EXTRA_IS_MOVE, isMove)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (err: Throwable) {
                _completionEvents.value = "Could not start background transfer: ${err.localizedMessage ?: "System restriction"}"
            }
        }

        fun togglePause() {
            togglePauseInternal()
        }

        fun cancelTransfer() {
            cancelInternal()
        }

        fun resolveConflict(action: TransferConflictAction, applyToAll: Boolean) {
            conflictDeferred?.complete(action to applyToAll)
        }

        private fun togglePauseInternal() {
            if (isPausedFlag) {
                isPausedFlag = false
                pauseGate?.complete(Unit)
                pauseGate = null
            } else {
                isPausedFlag = true
                pauseGate = CompletableDeferred()
            }
            _transferState.value = _transferState.value?.copy(isPaused = isPausedFlag)
        }

        private fun cancelInternal() {
            cancelRequested = true
            isPausedFlag = false
            pauseGate?.complete(Unit)
            pauseGate = null
            conflictDeferred?.complete(TransferConflictAction.SKIP to true)
            conflictDeferred = null
        }
    }
}
