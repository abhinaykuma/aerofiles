package com.expressive.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.TransferTaskState
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.ExpressiveRadius

/**
 * Floating M3 Expressive Transfer Progress Pill + Smart Collision ModalBottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferProgressAndConflictOverlay(
    transferState: TransferTaskState?,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onResolveConflict: (TransferConflictAction, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (state.isPaused) "Paused" else if (state.isMove) "Moving" else "Copying"}: ${state.currentFileName}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatFileSize(state.bytesCopied)} / ${formatFileSize(state.totalBytes)} • ${
                                    if (state.speedBytesPerSec > 0L) "${formatFileSize(state.speedBytesPerSec)}/s" else "Waiting"
                                }",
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
                    BouncyProgressBar(
                        fraction = state.progressFraction,
                        color = MaterialTheme.colorScheme.primary,
                        height = 6.dp
                    )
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
}
