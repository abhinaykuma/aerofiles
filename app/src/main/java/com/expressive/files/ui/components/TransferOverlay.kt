package com.expressive.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expressive.files.domain.transfer.TransferQueueManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.TransferTaskState
import com.expressive.files.data.formatFileSize
import com.expressive.files.domain.transfer.TransferTask
import com.expressive.files.domain.transfer.TransferTaskStatus
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.reactive.TransferFluidProgress
import com.expressive.files.ui.theme.ExpressiveRadius

/**
 * Floating M3 Expressive Transfer Progress Pill + Live Queue BottomSheet + Collision ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferProgressAndConflictOverlay(
    transferState: TransferTaskState?,
    modifier: Modifier = Modifier,
    queueTasks: List<TransferTask> = emptyList(),
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onPauseTask: (String) -> Unit = {},
    onResumeTask: (String) -> Unit = {},
    onCancelTask: (String) -> Unit = {},
    onClearCompletedTasks: () -> Unit = {},
    onResolveConflict: (TransferConflictAction, Boolean) -> Unit,
) {
    var showQueueSheet by remember { mutableStateOf(false) }
    val batchSummary by TransferQueueManager.batchSummary.collectAsStateWithLifecycle()

    AnimatedVisibility(
        visible = transferState != null,
        enter = MotionSpecs.BouncyEnter,
        exit = MotionSpecs.BouncyExit,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        transferState?.let { state ->
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .bouncyClick(pressedScale = 0.98f) { showQueueSheet = true }
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (state.isPaused) "Paused" else if (state.isMove) "Moving" else "Working"}: ${state.currentFileName}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val speedLabel = if (state.speedBytesPerSec > 0L) "${formatFileSize(state.speedBytesPerSec)}/s" else "Waiting"
                            val queueLabel = if (queueTasks.size > 1) " • ${queueTasks.size} in queue" else ""
                            Text(
                                text = "${formatFileSize(state.bytesCopied)} / ${formatFileSize(state.totalBytes)} • $speedLabel$queueLabel",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        BouncyIconButton(
                            onClick = onTogglePause,
                            icon = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (state.isPaused) "Resume" else "Pause",
                            size = 38.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        BouncyIconButton(
                            onClick = onCancel,
                            icon = Icons.Rounded.Close,
                            contentDescription = "Cancel",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            size = 38.dp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TransferFluidProgress(
                        fraction = state.progressFraction,
                        speedBytesPerSec = state.speedBytesPerSec,
                        isPaused = state.isPaused,
                        height = 10.dp
                    )
                }
            }
        }
    }

    if (showQueueSheet && queueTasks.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = ExpressiveRadius.Sheet, topEnd = ExpressiveRadius.Sheet),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Transfer & Task Queue", style = MaterialTheme.typography.titleLarge)
                    }
                    if (queueTasks.any {
                            it.status == TransferTaskStatus.COMPLETED ||
                                it.status == TransferTaskStatus.CANCELLED ||
                                it.status == TransferTaskStatus.FAILED
                        }
                    ) {
                        BouncyButton(
                            onClick = onClearCompletedTasks,
                            text = "Clear Done",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(queueTasks, key = { it.id }, contentType = { "transfer_task" }) { task ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val detail = when (task.status) {
                                            TransferTaskStatus.RUNNING -> {
                                                val spd = if (task.speedBytesPerSec > 0L) " • ${formatFileSize(task.speedBytesPerSec)}/s" else ""
                                                "${(task.progressFraction * 100f).toInt()}%$spd"
                                            }
                                            TransferTaskStatus.PAUSED -> "Paused • ${(task.progressFraction * 100f).toInt()}%"
                                            TransferTaskStatus.QUEUED -> "Queued"
                                            TransferTaskStatus.WAITING_CONFLICT -> "Waiting for conflict choice"
                                            TransferTaskStatus.COMPLETED -> "Completed"
                                            TransferTaskStatus.FAILED -> task.errorMessage ?: "Failed"
                                            TransferTaskStatus.CANCELLED -> "Cancelled"
                                        }
                                        Text(
                                            text = "${task.type.label} • $detail",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    when (task.status) {
                                        TransferTaskStatus.RUNNING, TransferTaskStatus.PAUSED, TransferTaskStatus.QUEUED -> {
                                            BouncyIconButton(
                                                onClick = {
                                                    if (task.status == TransferTaskStatus.PAUSED) onResumeTask(task.id)
                                                    else onPauseTask(task.id)
                                                },
                                                icon = if (task.status == TransferTaskStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                                contentDescription = if (task.status == TransferTaskStatus.PAUSED) "Resume" else "Pause",
                                                size = 34.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            BouncyIconButton(
                                                onClick = { onCancelTask(task.id) },
                                                icon = Icons.Rounded.Close,
                                                contentDescription = "Cancel",
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                                size = 34.dp
                                            )
                                        }
                                        TransferTaskStatus.COMPLETED -> {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                                        }
                                        TransferTaskStatus.FAILED, TransferTaskStatus.CANCELLED -> {
                                            Icon(Icons.Rounded.ErrorOutline, contentDescription = "Error", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
                                        }
                                        else -> Unit
                                    }
                                }
                                if (task.status == TransferTaskStatus.RUNNING || task.status == TransferTaskStatus.PAUSED) {
                                    BouncyProgressBar(
                                        fraction = task.progressFraction,
                                        color = MaterialTheme.colorScheme.primary,
                                        height = 6.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val conflict = transferState?.pendingConflict
    if (conflict != null) {
        var applyToAll by remember(conflict.destPath) { mutableStateOf(false) }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onResolveConflict(TransferConflictAction.SKIP, false) },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = ExpressiveRadius.Sheet, topEnd = ExpressiveRadius.Sheet),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("File Already Exists", style = MaterialTheme.typography.titleLarge)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(conflict.sourceName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Incoming: ${conflict.sourceSizeLabel} • Existing: ${conflict.destSizeLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .bouncyClick { applyToAll = !applyToAll }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = applyToAll, onCheckedChange = { applyToAll = it })
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Apply to all remaining conflicts", style = MaterialTheme.typography.bodyMedium)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BouncyButton(
                        onClick = { onResolveConflict(TransferConflictAction.REPLACE, applyToAll) },
                        text = "Replace",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    BouncyButton(
                        onClick = { onResolveConflict(TransferConflictAction.KEEP_BOTH, applyToAll) },
                        text = "Keep Both",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BouncyButton(
                        onClick = { onResolveConflict(TransferConflictAction.OVERWRITE_IF_NEWER, applyToAll) },
                        text = "If Newer",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    BouncyButton(
                        onClick = { onResolveConflict(TransferConflictAction.SKIP, applyToAll) },
                        text = "Skip",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    val summary = batchSummary
    if (summary != null) {
        AlertDialog(
            onDismissRequest = TransferQueueManager::dismissBatchSummary,
            title = {
                Text(if (summary.isMove) "Move Summary" else "Copy Summary")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Completed: ${summary.succeededCount} • Skipped: ${summary.skippedCount} • Failed: ${summary.failedItems.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (summary.failedItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        summary.failedItems.take(6).forEach { fail ->
                            Text(
                                text = "• ${fail.fileName}: ${fail.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (summary.failedItems.size > 6) {
                            Text(
                                text = "…and ${summary.failedItems.size - 6} more failed item(s).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = TransferQueueManager::dismissBatchSummary) {
                    Text("Dismiss")
                }
            }
        )
    }
}
