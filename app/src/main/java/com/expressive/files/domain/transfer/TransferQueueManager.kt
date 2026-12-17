package com.expressive.files.domain.transfer

import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import android.content.Context
import android.media.MediaScannerConnection
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.TransferConflictPrompt
import com.expressive.files.data.TransferTaskState
import com.expressive.files.data.formatFileSize
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.service.TransferQueueService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

enum class TransferTaskType(val label: String) {
    COPY("Copy"),
    MOVE("Move"),
    ARCHIVE_EXTRACT("Extract Archive"),
    ARCHIVE_CREATE("Create Archive"),
    NETWORK_TRANSFER("Network Transfer"),
    DOC_CONVERT("Docs Convert")
}

enum class ConflictResolutionPolicy {
    ASK_USER,
    REPLACE,
    KEEP_BOTH,
    SKIP
}

enum class TransferTaskStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    WAITING_CONFLICT,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class TransferTask(
    val id: String,
    val type: TransferTaskType,
    val title: String,
    val currentFileName: String = "",
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val progressFraction: Float = 0f,
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val status: TransferTaskStatus = TransferTaskStatus.QUEUED,
    val policy: ConflictResolutionPolicy = ConflictResolutionPolicy.ASK_USER,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class QueueConflictPrompt(
    val taskId: String,
    val prompt: TransferConflictPrompt
)

data class BatchTransferFailure(
    val fileName: String,
    val reason: String
)

data class BatchTransferSummary(
    val isMove: Boolean,
    val succeededCount: Int,
    val skippedCount: Int,
    val failedItems: List<BatchTransferFailure>
)

sealed interface ConflictDecision {
    data class Proceed(val targetFile: File) : ConflictDecision
    data object Skip : ConflictDecision
}

/**
 * Singleton Clean-Architecture coordinator for all long-running file, archive, network,
 * and document conversion tasks.
 *
 * ### How [CompletableDeferred] & Cooperative Pause/Cancel Work
 * 1. **Non-blocking Collision Resolution ([CompletableDeferred]):** When a file collision occurs under
 *    [ConflictResolutionPolicy.ASK_USER], the worker creates a `CompletableDeferred<Pair<TransferConflictAction, Boolean>>()`,
 *    publishes [activeConflict] to the Compose UI, and calls `.await()`. Because `await()` suspends the
 *    coroutine cleanly without blocking any thread, the UI can render a Material 3 Expressive conflict dialog
 *    (with an "Apply to all" toggle) and resume the exact paused byte transfer by calling `.complete(...)`.
 * 2. **Cooperative Pause Gate (`AtomicBoolean`) & Cancellation (`Job`):** Byte loops poll an `AtomicBoolean`
 *    pause flag and coroutine `Job.isActive` / cancel flag so Pause/Resume works instantaneously and
 *    Cancel rolls back any partial `<file>.tmp` through [AtomicFileOperations].
 */
object TransferQueueManager {

    private sealed class WorkRequest(val taskId: String) {
        class CopyOrMove(
            taskId: String,
            val appContext: Context,
            val sourcePaths: List<String>,
            val destDirPath: String,
            val isMove: Boolean,
            val policy: ConflictResolutionPolicy
        ) : WorkRequest(taskId)

        class CustomWork(
            taskId: String,
            val block: suspend (
                onProgress: (currentFile: String, bytesDone: Long, total: Long) -> Unit,
                isPaused: () -> Boolean,
                isCancelled: () -> Boolean
            ) -> String?
        ) : WorkRequest(taskId)
    }

    private val queueErrorHandler = CoroutineExceptionHandler { _, t ->
        _completionEvents.trySend("Transfer queue error: ${t.localizedMessage ?: "I/O error"}")
    }
    private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + queueErrorHandler)

    private val requestChannel = Channel<WorkRequest>(Channel.UNLIMITED)
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var conflictDeferred: CompletableDeferred<Pair<TransferConflictAction, Boolean>>? = null

    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks.asStateFlow()

    private val _activeConflict = MutableStateFlow<QueueConflictPrompt?>(null)
    val activeConflict: StateFlow<QueueConflictPrompt?> = _activeConflict.asStateFlow()

    val overlayState = kotlinx.coroutines.flow.combine(tasks, activeConflict, ::overlay)
        .stateIn(queueScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    private val _completionEvents = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    val completionEvents = _completionEvents.receiveAsFlow()

    private val _batchSummary = MutableStateFlow<BatchTransferSummary?>(null)
    val batchSummary: StateFlow<BatchTransferSummary?> = _batchSummary.asStateFlow()

    init {
        launchQueueConsumer()
    }

    fun cancelAll() { cancelFlags.keys.toList().forEach(::cancelTask) }

    fun dismissBatchSummary() {
        _batchSummary.value = null
    }

    fun hasPendingOrRunningWork(): Boolean = _tasks.value.any {
        it.status == TransferTaskStatus.QUEUED ||
            it.status == TransferTaskStatus.RUNNING ||
            it.status == TransferTaskStatus.PAUSED ||
            it.status == TransferTaskStatus.WAITING_CONFLICT
    }

    fun enqueueCopyOrMove(
        context: Context,
        sourcePaths: List<String>,
        destDirPath: String,
        isMove: Boolean,
        policy: ConflictResolutionPolicy = ConflictResolutionPolicy.ASK_USER
    ): String {
        val taskId = UUID.randomUUID().toString().take(8)
        val taskType = if (isMove) TransferTaskType.MOVE else TransferTaskType.COPY
        val firstName = sourcePaths.firstOrNull()?.substringAfterLast('/') ?: "${sourcePaths.size} items"
        val task = TransferTask(
            id = taskId,
            type = taskType,
            title = if (sourcePaths.size == 1) "${taskType.label}: $firstName" else "${taskType.label} ${sourcePaths.size} items",
            currentFileName = firstName,
            totalFiles = sourcePaths.size,
            status = TransferTaskStatus.QUEUED,
            policy = policy
        )
        registerTask(context, task)
        requestChannel.trySend(
            WorkRequest.CopyOrMove(
                taskId = taskId,
                appContext = context.applicationContext,
                sourcePaths = sourcePaths,
                destDirPath = destDirPath,
                isMove = isMove,
                policy = policy
            )
        )
        return taskId
    }

    fun enqueueWorkTask(
        context: Context,
        type: TransferTaskType,
        title: String,
        totalBytes: Long = 0L,
        block: suspend (
            onProgress: (currentFile: String, bytesDone: Long, total: Long) -> Unit,
            isPaused: () -> Boolean,
            isCancelled: () -> Boolean
        ) -> String?
    ): String {
        val taskId = UUID.randomUUID().toString().take(8)
        val task = TransferTask(
            id = taskId,
            type = type,
            title = title,
            currentFileName = title,
            totalBytes = totalBytes,
            status = TransferTaskStatus.QUEUED
        )
        registerTask(context, task)
        requestChannel.trySend(WorkRequest.CustomWork(taskId = taskId, block = block))
        return taskId
    }

    fun pauseTask(taskId: String) {
        pauseFlags[taskId]?.set(true)
        updateTask(taskId) {
            if (it.status == TransferTaskStatus.RUNNING) it.copy(status = TransferTaskStatus.PAUSED, speedBytesPerSec = 0L) else it
        }
    }

    fun resumeTask(taskId: String) {
        pauseFlags[taskId]?.set(false)
        updateTask(taskId) {
            if (it.status == TransferTaskStatus.PAUSED) it.copy(status = TransferTaskStatus.RUNNING) else it
        }
    }

    fun togglePauseActive() {
        val current = _tasks.value.firstOrNull {
            it.status == TransferTaskStatus.RUNNING || it.status == TransferTaskStatus.PAUSED
        } ?: return
        if (current.status == TransferTaskStatus.PAUSED) resumeTask(current.id) else pauseTask(current.id)
    }

    fun cancelTask(taskId: String) {
        cancelFlags[taskId]?.set(true)
        pauseFlags[taskId]?.set(false)
        if (_activeConflict.value?.taskId == taskId) {
            conflictDeferred?.complete(TransferConflictAction.SKIP to true)
            conflictDeferred = null
            _activeConflict.value = null
        }
        activeJobs[taskId]?.cancel()
        updateTask(taskId) {
            if (it.status != TransferTaskStatus.COMPLETED) {
                it.copy(status = TransferTaskStatus.CANCELLED, speedBytesPerSec = 0L)
            } else it
        }
    }

    fun cancelActive() {
        val current = _tasks.value.firstOrNull {
            it.status == TransferTaskStatus.RUNNING ||
                it.status == TransferTaskStatus.PAUSED ||
                it.status == TransferTaskStatus.WAITING_CONFLICT ||
                it.status == TransferTaskStatus.QUEUED
        } ?: return
        cancelTask(current.id)
    }

    fun resolveConflict(action: TransferConflictAction, applyToAll: Boolean) {
        conflictDeferred?.complete(action to applyToAll)
        conflictDeferred = null
        _activeConflict.value = null
    }

    fun clearCompleted() {
        _tasks.update { list ->
            list.filter {
                it.status == TransferTaskStatus.QUEUED ||
                    it.status == TransferTaskStatus.RUNNING ||
                    it.status == TransferTaskStatus.PAUSED ||
                    it.status == TransferTaskStatus.WAITING_CONFLICT
            }
        }
    }

    private fun registerTask(context: Context, task: TransferTask) {
        pauseFlags[task.id] = AtomicBoolean(false)
        cancelFlags[task.id] = AtomicBoolean(false)
        _tasks.update { current ->
            (current.filter {
                it.status != TransferTaskStatus.COMPLETED &&
                    it.status != TransferTaskStatus.CANCELLED &&
                    it.status != TransferTaskStatus.FAILED
            } + task)
        }
        TransferQueueService.startIfNeeded(context)
    }

    private fun launchQueueConsumer() {
        queueScope.launch {
            for (req in requestChannel) {
                try {
                    if (cancelFlags[req.taskId]?.get() == true) continue
                    val job = launch {
                        when (req) {
                            is WorkRequest.CopyOrMove -> runCopyOrMove(req)
                            is WorkRequest.CustomWork -> runCustomWork(req)
                        }
                    }
                    activeJobs[req.taskId] = job
                    job.join()
                } finally {
                    activeJobs.remove(req.taskId)
                    pauseFlags.remove(req.taskId)
                    cancelFlags.remove(req.taskId)
                }
            }
        }
    }

    private suspend fun runCopyOrMove(req: WorkRequest.CopyOrMove) {
        val pauseFlag = pauseFlags.getOrPut(req.taskId) { AtomicBoolean(false) }
        val cancelFlag = cancelFlags.getOrPut(req.taskId) { AtomicBoolean(false) }

        runCatching {
            val destRoot = File(req.destDirPath).apply { mkdirs() }
            val pairs = mutableListOf<Pair<File, File>>()
            val targetDirs = mutableListOf<File>()
            val sourceRoots = mutableListOf<File>()
            val failedItems = mutableListOf<BatchTransferFailure>()
            for (srcPath in req.sourcePaths) {
                val src = File(srcPath)
                if (srcPath.startsWith("content://") || !src.exists()) {
                    failedItems += BatchTransferFailure(src.name, if (srcPath.startsWith("content://")) "Unsupported content URI" else "Source missing")
                    continue
                }
                if (src.exists()) {
                    val destForRoot = File(destRoot, src.name)
                    if (src.isDirectory && (AtomicFileOperations.isSameOrDescendant(src, destForRoot) ||
                        (destForRoot.exists() && !destForRoot.isDirectory))) {
                        failedItems += BatchTransferFailure(src.name, "Invalid destination for directory")
                        continue
                    }
                    sourceRoots += src
                    collectCopyEntries(src, destForRoot, pairs, targetDirs)
                }
            }
            targetDirs.forEach { it.mkdirs() }

            val totalBytes = pairs.sumOf { (src, _) -> src.length() }.coerceAtLeast(1L)
            var copiedBytes = 0L
            var completedCount = 0
            var skippedCount = 0

            val scannedPaths = mutableListOf<String>()
            var applyAllAction: TransferConflictAction? = when (req.policy) {
                ConflictResolutionPolicy.ASK_USER -> null
                ConflictResolutionPolicy.REPLACE -> TransferConflictAction.REPLACE
                ConflictResolutionPolicy.KEEP_BOTH -> TransferConflictAction.KEEP_BOTH
                ConflictResolutionPolicy.SKIP -> TransferConflictAction.SKIP
            }

            updateTask(req.taskId) {
                it.copy(
                    status = TransferTaskStatus.RUNNING,
                    totalBytes = totalBytes,
                    totalFiles = pairs.size
                )
            }

            var lastSpeedTick = System.currentTimeMillis()
            var bytesInWindow = 0L
            var currentSpeed = 0L

            for ((srcFile, initialTarget) in pairs) {
                coroutineContext.ensureActive()
                if (cancelFlag.get()) break
                var targetFile = initialTarget
                if (AtomicFileOperations.canonicalPathSafe(targetFile) == AtomicFileOperations.canonicalPathSafe(srcFile)) {
                    skippedCount++
                    continue
                }

                if (targetFile.exists()) {
                    val resolution: Pair<TransferConflictAction, Boolean> =
                        applyAllAction?.let { it to true }
                            ?: awaitUserConflictResolution(req.taskId, srcFile, targetFile)
                    if (applyAllAction == null && resolution.second) {
                        applyAllAction = resolution.first
                    }
                    when (val decision = resolveConflictDecision(srcFile, targetFile, resolution.first, destRoot)) {
                        ConflictDecision.Skip -> {
                            copiedBytes += srcFile.length()
                            skippedCount++
                            continue
                        }
                        is ConflictDecision.Proceed -> {
                            targetFile = decision.targetFile
                        }
                    }
                }

                updateTask(req.taskId) {
                    it.copy(
                        currentFileName = srcFile.name,
                        status = if (pauseFlag.get()) TransferTaskStatus.PAUSED else TransferTaskStatus.RUNNING
                    )
                }

                val onDelta: (Long) -> Unit = { delta ->
                    copiedBytes += delta
                    bytesInWindow += delta
                    val now = System.currentTimeMillis()
                    val elapsed = now - lastSpeedTick
                    if (elapsed >= 320L) {
                        currentSpeed = ((bytesInWindow * 1000L) / elapsed.coerceAtLeast(1L))
                        lastSpeedTick = now
                        bytesInWindow = 0L
                        val frac = (copiedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        updateTask(req.taskId) {
                            it.copy(
                                currentFileName = srcFile.name,
                                bytesTransferred = copiedBytes,
                                totalBytes = totalBytes,
                                speedBytesPerSec = if (pauseFlag.get()) 0L else currentSpeed,
                                progressFraction = frac,
                                completedFiles = completedCount
                            )
                        }
                    }
                }

                try {
                    val ok = if (req.isMove) {
                        AtomicFileOperations.atomicMove(
                            source = srcFile,
                            destination = targetFile,
                            shouldPause = { pauseFlag.get() },
                            shouldCancel = { cancelFlag.get() },
                            onChunkCopied = onDelta
                        )
                    } else {
                        AtomicFileOperations.atomicCopy(
                            source = srcFile,
                            destination = targetFile,
                            shouldPause = { pauseFlag.get() },
                            shouldCancel = { cancelFlag.get() },
                            onChunkCopied = onDelta
                        )
                        true
                    }

                    if (cancelFlag.get()) break
                    if (ok) {
                        completedCount++
                        scannedPaths += targetFile.absolutePath
                        if (req.isMove) scannedPaths += srcFile.absolutePath
                        val frac = (copiedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        updateTask(req.taskId) {
                            it.copy(
                                bytesTransferred = copiedBytes.coerceAtMost(totalBytes),
                                progressFraction = frac,
                                completedFiles = completedCount,
                                speedBytesPerSec = currentSpeed
                            )
                        }
                    } else {
                        failedItems += BatchTransferFailure(srcFile.name, "File could not be moved cleanly")
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (io: IOException) {
                    if (cancelFlag.get()) break
                    failedItems += BatchTransferFailure(srcFile.name, io.localizedMessage ?: "I/O error")
                } catch (t: Throwable) {
                    if (cancelFlag.get()) break
                    failedItems += BatchTransferFailure(srcFile.name, t.localizedMessage ?: "Transfer failed")
                }
            }

            if (req.isMove && !cancelFlag.get()) {
                sourceRoots.filter { it.isDirectory }.forEach { rootDir ->
                    deleteEmptyDirectoriesBottomUp(rootDir)
                }
            }

            if (scannedPaths.isNotEmpty()) {
                runCatching { MediaScannerConnection.scanFile(req.appContext, scannedPaths.distinct().toTypedArray(), null, null) }
            }

            if (cancelFlag.get()) {
                updateTask(req.taskId) { it.copy(status = TransferTaskStatus.CANCELLED, speedBytesPerSec = 0L) }
                _completionEvents.trySend("Transfer cancelled ($completedCount completed)")
            } else {
                val summary = BatchTransferSummary(
                    isMove = req.isMove,
                    succeededCount = completedCount,
                    skippedCount = skippedCount,
                    failedItems = failedItems
                )
                if (skippedCount > 0 || failedItems.isNotEmpty()) {
                    _batchSummary.value = summary
                }
                val finalStatus = if (completedCount == 0 && failedItems.isNotEmpty()) {
                    TransferTaskStatus.FAILED
                } else {
                    TransferTaskStatus.COMPLETED
                }
                updateTask(req.taskId) {
                    it.copy(
                        status = finalStatus,
                        progressFraction = 1f,
                        bytesTransferred = totalBytes,
                        speedBytesPerSec = 0L,
                        errorMessage = failedItems.firstOrNull()?.let { f -> "${f.fileName}: ${f.reason}" }
                    )
                }
                val verb = if (req.isMove) "Moved" else "Copied"
                _completionEvents.trySend(buildString {
                    append("$verb $completedCount file(s)")
                    if (skippedCount > 0) append(" • $skippedCount skipped")
                    if (failedItems.isNotEmpty()) append(" • ${failedItems.size} failed")
                })
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            val finalStatus = if (cancelFlag.get()) TransferTaskStatus.CANCELLED else TransferTaskStatus.FAILED
            updateTask(req.taskId) {
                it.copy(status = finalStatus, errorMessage = err.localizedMessage, speedBytesPerSec = 0L)
            }
            _completionEvents.trySend(if (finalStatus == TransferTaskStatus.CANCELLED) {
                "Transfer cancelled"
            } else {
                "Transfer failed: ${err.localizedMessage ?: "I/O error"}"
            })
        }
    }

    private suspend fun runCustomWork(req: WorkRequest.CustomWork) {
        val pauseFlag = pauseFlags.getOrPut(req.taskId) { AtomicBoolean(false) }
        val cancelFlag = cancelFlags.getOrPut(req.taskId) { AtomicBoolean(false) }
        updateTask(req.taskId) { it.copy(status = TransferTaskStatus.RUNNING) }

        var lastSpeedTick = System.currentTimeMillis()
        var lastBytes = 0L
        var speed = 0L

        runCatching {
            req.block(
                { fileLabel, bytesDone, total ->
                    val now = System.currentTimeMillis()
                    val elapsed = now - lastSpeedTick
                    if (elapsed >= 300L) {
                        speed = (((bytesDone - lastBytes).coerceAtLeast(0L) * 1000L) / elapsed.coerceAtLeast(1L))
                        lastBytes = bytesDone
                        lastSpeedTick = now
                    }
                    val frac = if (total > 0L) (bytesDone.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    updateTask(req.taskId) {
                        it.copy(
                            currentFileName = fileLabel,
                            bytesTransferred = bytesDone,
                            totalBytes = total,
                            speedBytesPerSec = if (pauseFlag.get()) 0L else speed,
                            progressFraction = frac,
                            status = if (pauseFlag.get()) TransferTaskStatus.PAUSED else TransferTaskStatus.RUNNING
                        )
                    }
                },
                { pauseFlag.get() },
                { cancelFlag.get() }
            )
        }.onSuccess { msg ->
            if (cancelFlag.get()) {
                updateTask(req.taskId) { it.copy(status = TransferTaskStatus.CANCELLED, speedBytesPerSec = 0L) }
                _completionEvents.trySend("Task cancelled")
            } else {
                updateTask(req.taskId) { it.copy(status = TransferTaskStatus.COMPLETED, progressFraction = 1f, speedBytesPerSec = 0L) }
                if (!msg.isNullOrBlank()) _completionEvents.trySend(msg)
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            val finalStatus = if (cancelFlag.get()) TransferTaskStatus.CANCELLED else TransferTaskStatus.FAILED
            updateTask(req.taskId) {
                it.copy(status = finalStatus, errorMessage = err.localizedMessage, speedBytesPerSec = 0L)
            }
            _completionEvents.trySend(err.localizedMessage ?: "Task failed")
        }
    }

    private suspend fun awaitUserConflictResolution(
        taskId: String,
        srcFile: File,
        destFile: File
    ): Pair<TransferConflictAction, Boolean> {
        val deferred = CompletableDeferred<Pair<TransferConflictAction, Boolean>>()
        conflictDeferred = deferred
        val prompt = TransferConflictPrompt(
            sourceName = srcFile.name,
            destPath = destFile.absolutePath,
            sourceSizeLabel = formatFileSize(srcFile.length()),
            destSizeLabel = formatFileSize(destFile.length()),
            sourceNewer = srcFile.lastModified() > destFile.lastModified()
        )
        _activeConflict.value = QueueConflictPrompt(taskId, prompt)
        updateTask(taskId) { it.copy(status = TransferTaskStatus.WAITING_CONFLICT, currentFileName = srcFile.name) }
        val chosen = deferred.await()
        conflictDeferred = null
        _activeConflict.value = null
        updateTask(taskId) { it.copy(status = TransferTaskStatus.RUNNING) }
        return chosen
    }

    private fun collectCopyEntries(
        src: File,
        target: File,
        outFiles: MutableList<Pair<File, File>>,
        outDirs: MutableList<File>
    ) {
        if (src.isDirectory) {
            outDirs += target
            src.listFiles().orEmpty().forEach { child ->
                collectCopyEntries(child, File(target, child.name), outFiles, outDirs)
            }
        } else {
            outFiles += src to target
        }
    }

    private fun deleteEmptyDirectoriesBottomUp(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        var allChildrenEmpty = true
        dir.listFiles().orEmpty().forEach { child ->
            if (child.isDirectory) {
                if (!deleteEmptyDirectoriesBottomUp(child)) allChildrenEmpty = false
            } else {
                allChildrenEmpty = false
            }
        }
        return if (allChildrenEmpty && dir.listFiles().isNullOrEmpty()) {
            dir.delete()
        } else {
            false
        }
    }

    private fun uniqueTarget(parent: File, baseName: String): File =
        AtomicFileOperations.uniqueChild(parent, baseName)

    /**
     * Resolves a destination collision using [action] without performing I/O.
     * Exposed internally for unit testing across conflict strategies.
     */
    internal fun resolveConflictDecision(
        srcFile: File,
        existingTarget: File,
        action: TransferConflictAction,
        fallbackParent: File
    ): ConflictDecision = when (action) {
        TransferConflictAction.SKIP -> ConflictDecision.Skip
        TransferConflictAction.KEEP_BOTH -> ConflictDecision.Proceed(
            uniqueTarget(existingTarget.parentFile ?: fallbackParent, existingTarget.name)
        )
        TransferConflictAction.OVERWRITE_IF_NEWER -> {
            if (srcFile.lastModified() <= existingTarget.lastModified()) ConflictDecision.Skip
            else ConflictDecision.Proceed(existingTarget)
        }
        TransferConflictAction.REPLACE -> ConflictDecision.Proceed(existingTarget)
    }

    private fun updateTask(taskId: String, transform: (TransferTask) -> TransferTask) {
        _tasks.update { list -> list.map { if (it.id == taskId) transform(it) else it } }
    }

    private fun overlay(list: List<TransferTask>, conflict: QueueConflictPrompt?): TransferTaskState? {
        val active = list.firstOrNull {
            it.status == TransferTaskStatus.RUNNING ||
                it.status == TransferTaskStatus.PAUSED ||
                it.status == TransferTaskStatus.WAITING_CONFLICT
        } ?: list.firstOrNull { it.status == TransferTaskStatus.QUEUED }

        if (active == null) return null
        val queuedRemaining = list.count { it.status == TransferTaskStatus.QUEUED }
        return TransferTaskState(
            currentFileName = active.currentFileName.ifBlank { active.title },
            bytesCopied = active.bytesTransferred,
            totalBytes = active.totalBytes.coerceAtLeast(1L),
            speedBytesPerSec = active.speedBytesPerSec,
            progressFraction = active.progressFraction,
            isPaused = active.status == TransferTaskStatus.PAUSED,
            queuedCount = (active.totalFiles - active.completedFiles).coerceAtLeast(queuedRemaining),
            completedCount = active.completedFiles,
            isMove = active.type == TransferTaskType.MOVE,
            pendingConflict = conflict?.prompt
        )
    }
}
