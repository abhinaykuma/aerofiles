package com.expressive.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick

/**
 * Morphing Material 3 Expressive Floating Selection Pill.
 * Appears at the bottom center while the main navigation bar hides so chrome never overlaps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingSelectionPill(
    visible: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    modifier: Modifier = Modifier,
    isTrashOrVaultMode: Boolean = false,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRecover: () -> Unit = {},
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onBatchRename: () -> Unit,
    onZip: () -> Unit,
    onMoveToVault: () -> Unit,
    onColorTag: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible && selectedCount > 0,
        enter = MotionSpecs.BouncyEnter,
        exit = MotionSpecs.BouncyExit,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shadowElevation = 6.dp,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f)
                )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Count badge + Select All / Clear toggle
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.bouncyClick(pressedScale = 0.90f) {
                        if (allSelected) onClearSelection() else onToggleSelectAll()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedCount.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (allSelected) Icons.Rounded.Close else Icons.Rounded.SelectAll,
                            contentDescription = if (allSelected) "Clear selection" else "Select all",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isTrashOrVaultMode) {
                        item(key = "act_recover") {
                            PillActionButton(
                                icon = Icons.Rounded.RestoreFromTrash,
                                label = "Recover",
                                onClick = onRecover
                            )
                        }
                        item(key = "act_shred") {
                            PillActionButton(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Shred permanently",
                                isDestructive = true,
                                onClick = onDelete
                            )
                        }
                    } else {
                        item(key = "act_move") {
                            PillActionButton(
                                icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                                label = "Move",
                                onClick = onMove
                            )
                        }
                        item(key = "act_copy") {
                            PillActionButton(
                                icon = Icons.Rounded.ContentCopy,
                                label = "Copy",
                                onClick = onCopy
                            )
                        }
                        item(key = "act_rename") {
                            PillActionButton(
                                icon = Icons.Rounded.DriveFileRenameOutline,
                                label = "Batch Rename",
                                onClick = onBatchRename
                            )
                        }
                        item(key = "act_zip") {
                            PillActionButton(
                                icon = Icons.Rounded.FolderZip,
                                label = "Zip",
                                onClick = onZip
                            )
                        }
                        item(key = "act_vault") {
                            PillActionButton(
                                icon = Icons.Rounded.Lock,
                                label = "Move to Vault",
                                onClick = onMoveToVault
                            )
                        }
                        item(key = "act_tag") {
                            PillActionButton(
                                icon = Icons.AutoMirrored.Rounded.Label,
                                label = "Color Tag",
                                onClick = onColorTag
                            )
                        }
                        item(key = "act_share") {
                            PillActionButton(
                                icon = Icons.Rounded.Share,
                                label = "Share",
                                onClick = onShare
                            )
                        }
                        item(key = "act_delete") {
                            PillActionButton(
                                icon = Icons.Rounded.DeleteOutline,
                                label = "Delete to Bin",
                                isDestructive = true,
                                onClick = onDelete
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PillActionButton(
    icon: ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip { Text(label) }
        },
        state = rememberTooltipState()
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (isDestructive) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    }
                )
                .bouncyClick(pressedScale = 0.88f, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isDestructive) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
