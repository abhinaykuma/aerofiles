package com.expressive.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.JanitorLogEntry
import com.expressive.files.data.JanitorRule
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

/**
 * Rule-Based WorkManager Automation UI.
 */
@Composable
fun AutomationScreen(
    state: FileManagerUiState,
    onBack: () -> Unit,
    onToggleRule: (String) -> Unit,
    onEditRule: (JanitorRule?) -> Unit,
    onDeleteRule: (String) -> Unit,
    onRunJanitorNow: (String?) -> Unit,
    onUndoLog: (JanitorLogEntry) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current

    Surface(
        modifier = modifier
            .fillMaxSize()
            .zIndex(46f)
            .predictiveBackGesture(onBack = onBack),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "janitor_header", contentType = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BouncyIconButton(
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Automation",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Scheduled WorkManager file hygiene every 12h",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BouncyIconButton(
                        onClick = { onEditRule(null) },
                        icon = Icons.Rounded.Add,
                        contentDescription = "New Rule",
                        active = true
                    )
                }
            }

        item(key = "run_now_card", contentType = "banner") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val activeCount = state.janitorRules.count { it.isEnabled }
                            Text(
                                text = "$activeCount of ${state.janitorRules.size} rules active",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Runs safely on Dispatchers.IO with filename collision guards",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    BouncyButton(
                        onClick = { onRunJanitorNow(null) },
                        leadingIcon = Icons.Rounded.PlayArrow,
                        text = "Run Enabled Rules Now",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item(key = "rules_title", contentType = "title") {
            Text(
                text = "Automation Rules",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(state.janitorRules, key = { it.id }, contentType = { "rule" }) { rule ->
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClick(pressedScale = 0.98f) { onEditRule(rule) }
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (rule.isEnabled) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rule.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${rule.triggerType.label} • ${
                                    if (rule.extensions.isEmpty()) "All files" else rule.extensions.joinToString(", ") { ".$it" }
                                }",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BouncySwitch(
                            checked = rule.isEnabled,
                            onCheckedChange = { onToggleRule(rule.id) }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "From: ${rule.sourceFolderPath}",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (rule.destinationFolderPath.isNotBlank()) {
                                    "To: ${rule.destinationFolderPath}"
                                } else {
                                    "Action: ${rule.actionType.label}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (rule.lastMovedCount > 0) "Last run: ${rule.lastMovedCount} file(s)" else "Not triggered yet",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BouncyIconButton(
                                onClick = { onRunJanitorNow(rule.id) },
                                icon = Icons.Rounded.PlayArrow,
                                contentDescription = "Run rule now",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                size = 34.dp
                            )
                            BouncyIconButton(
                                onClick = { onEditRule(rule) },
                                icon = Icons.Rounded.Edit,
                                contentDescription = "Edit rule",
                                size = 34.dp
                            )
                            BouncyIconButton(
                                onClick = { onDeleteRule(rule.id) },
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete rule",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                size = 34.dp
                            )
                        }
                    }
                }
            }
        }

        item(key = "logs_title", contentType = "title") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Execution Logs", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (state.janitorLogs.isEmpty()) {
            item(key = "logs_empty", contentType = "empty") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No background runs logged yet. Toggle a rule on and tap Run Rules Now.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            itemsIndexed(
                items = state.janitorLogs,
                key = { idx, it -> "log_${idx}_${it.timestampMillis}_${it.ruleName}" },
                contentType = { _, _ -> "log" }
            ) { _, log ->
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(log.ruleName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(log.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (log.actionRecords.isNotEmpty() && !log.undone) {
                            Spacer(modifier = Modifier.width(8.dp))
                            BouncyIconButton(
                                onClick = { onUndoLog(log) },
                                icon = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo automation actions",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                size = 34.dp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(
                                text = if (log.undone) "Undone" else log.timestampLabel,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}
