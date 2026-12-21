package com.expressive.files.ui.screens

import com.expressive.files.ui.motion.predictiveBackGesture
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorLogEntry
import com.expressive.files.data.JanitorRule
import com.expressive.files.domain.automation.AutomationAssistantEngine
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.motion.bouncyItemPlacement
import java.util.Locale

@Composable
fun AutomationScreen(
    state: FileManagerUiState,
    onBack: () -> Unit,
    onToggleRule: (String) -> Unit,
    onEditRule: (JanitorRule?) -> Unit,
    modifier: Modifier = Modifier,
    onSaveRule: (JanitorRule) -> Unit = {},
    onDeleteRule: (String) -> Unit,
    onRunJanitorNow: (String?) -> Unit,
    onUndoLog: (JanitorLogEntry) -> Unit = {},
) {
    val storageRoot = state.primaryVolume?.rootPath ?: "/storage/emulated/0"
    // Open the AI Assistant chatbox automatically when there are no rules configured
    var showChatAssistant by rememberSaveable { mutableStateOf(state.janitorRules.isEmpty()) }
    var chatSession by remember(storageRoot) {
        mutableStateOf(AutomationAssistantEngine.initialSession(storageRoot))
    }

    Surface(
        modifier = modifier.fillMaxSize().predictiveBackGesture {
            if (showChatAssistant && state.janitorRules.isNotEmpty()) showChatAssistant = false else onBack()
        },
        color = MaterialTheme.colorScheme.background
    ) {
        AnimatedContent(
            targetState = showChatAssistant,
            transitionSpec = { MotionSpecs.BouncyEnter togetherWith MotionSpecs.BouncyExit },
            label = "automation_mode_switch"
        ) { inChatMode ->
            if (inChatMode) {
                AutomationAssistantChatView(
                    session = chatSession,
                    hasExistingRules = state.janitorRules.isNotEmpty(),
                    onBack = {
                        if (state.janitorRules.isNotEmpty()) {
                            showChatAssistant = false
                        } else {
                            onBack()
                        }
                    },
                    onSwitchToRules = { showChatAssistant = false },
                    onManualEditor = { onEditRule(null) },
                    onSendPrompt = { input ->
                        chatSession = AutomationAssistantEngine.processUserInput(chatSession, input)
                    },
                    onRestart = {
                        chatSession = AutomationAssistantEngine.initialSession(storageRoot)
                    },
                    onConfirmRule = { rule ->
                        onSaveRule(rule)
                        chatSession = AutomationAssistantEngine.initialSession(storageRoot)
                        showChatAssistant = false
                    },
                    onEditPreviewRule = { rule ->
                        onEditRule(rule)
                    }
                )
            } else {
                AutomationRulesListView(
                    state = state,
                    onBack = onBack,
                    onOpenChatAssistant = {
                        chatSession = AutomationAssistantEngine.initialSession(storageRoot)
                        showChatAssistant = true
                    },
                    onToggleRule = onToggleRule,
                    onEditRule = onEditRule,
                    onDeleteRule = onDeleteRule,
                    onRunNow = onRunJanitorNow,
                    onUndoLog = onUndoLog
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutomationAssistantChatView(
    session: AutomationAssistantEngine.AssistantSession,
    hasExistingRules: Boolean,
    onBack: () -> Unit,
    onSwitchToRules: () -> Unit,
    onManualEditor: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onRestart: () -> Unit,
    onConfirmRule: (JanitorRule) -> Unit,
    onEditPreviewRule: (JanitorRule) -> Unit
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(session.messages.size) {
        if (session.messages.isNotEmpty()) {
            listState.animateScrollToItem(session.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                BouncyIconButton(
                    onClick = onBack,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back"
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Automation AI",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Step-by-step on-device rule builder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BouncyIconButton(
                    onClick = onRestart,
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Start over",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
                BouncyIconButton(
                    onClick = onManualEditor,
                    icon = Icons.Rounded.Tune,
                    contentDescription = "Manual rule editor",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
                if (hasExistingRules) {
                    FilledTonalButton(
                        onClick = onSwitchToRules,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text("Rules")
                    }
                }
            }
        }

        // Conversation message list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(session.messages, key = { it.id }, contentType = { "chat_msg" }) { msg ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyItemPlacement(this),
                    horizontalAlignment = if (msg.fromAssistant) Alignment.Start else Alignment.End
                ) {
                    val bubbleShape = if (msg.fromAssistant) {
                        RoundedCornerShape(topStart = 8.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
                    } else {
                        RoundedCornerShape(topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 22.dp)
                    }
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 320.dp)
                            .bouncyContentSize(),
                        shape = bubbleShape,
                        color = if (msg.fromAssistant) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (msg.fromAssistant) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )

                            val preview = msg.previewRule
                            if (preview != null) {
                                Spacer(Modifier.height(12.dp))
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = preview.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "${preview.triggerType.label} • ${preview.actionType.label}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            BouncyButton(
                                                onClick = { onConfirmRule(preview.copy(isEnabled = true)) },
                                                text = "Save & Enable",
                                                leadingIcon = Icons.Rounded.CheckCircle,
                                                modifier = Modifier.weight(1f)
                                            )
                                            BouncyIconButton(
                                                onClick = { onEditPreviewRule(preview) },
                                                icon = Icons.Rounded.Edit,
                                                contentDescription = "Edit rule details",
                                                containerColor = MaterialTheme.colorScheme.surface
                                            )
                                        }
                                        TextButton(
                                            onClick = { onConfirmRule(preview.copy(isEnabled = false)) },
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text("Save paused")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick-reply suggestion chips anchored cleanly right below the active prompt
            if (session.quickReplies.isNotEmpty()) {
                item(key = "quick_replies_${session.messages.size}") {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .bouncyItemPlacement(this),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        session.quickReplies.forEach { reply ->
                            BouncyFilterChip(
                                selected = false,
                                onClick = { onSendPrompt(reply) },
                                label = reply
                            )
                        }
                    }
                }
            }
        }

        // Composer bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Describe what you want to automate…") },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                val sent = inputText
                                inputText = ""
                                onSendPrompt(sent)
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    )
                )
                BouncyIconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            val sent = inputText
                            inputText = ""
                            onSendPrompt(sent)
                        }
                    },
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send",
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    size = 48.dp
                )
            }
        }
    }
}

@Composable
private fun AutomationRulesListView(
    state: FileManagerUiState,
    onBack: () -> Unit,
    onOpenChatAssistant: () -> Unit,
    onToggleRule: (String) -> Unit,
    onEditRule: (JanitorRule?) -> Unit,
    onDeleteRule: (String) -> Unit,
    onRunNow: (String?) -> Unit,
    onUndoLog: (JanitorLogEntry) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "automation_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    BouncyIconButton(
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Automation",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Opt-in rules & execution history",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BouncyIconButton(
                        onClick = onOpenChatAssistant,
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = "Create with AI assistant",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    BouncyIconButton(
                        onClick = { onEditRule(null) },
                        icon = Icons.Rounded.Add,
                        contentDescription = "New manual rule",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
            }
        }

        // Hero status + AI CTA card
        item(key = "automation_hero", contentType = "hero") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyContentSize(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    val activeCount = state.janitorRules.count { it.isEnabled }
                    Text(
                        text = "$activeCount of ${state.janitorRules.size} rules active",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Every rule stays off until you enable it. Ask Automation AI anytime to add another.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BouncyButton(
                            onClick = onOpenChatAssistant,
                            text = "Ask AI Assistant",
                            leadingIcon = Icons.Rounded.AutoAwesome,
                            modifier = Modifier.weight(1f)
                        )
                        BouncyButton(
                            onClick = { onRunNow(null) },
                            text = "Run All",
                            leadingIcon = Icons.Rounded.PlayArrow,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        item(key = "rules_heading", contentType = "section_title") {
            Text(
                text = "Your Rules",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(state.janitorRules, key = { it.id }, contentType = { "rule" }) { rule ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyItemPlacement(this)
                    .bouncyClick(pressedScale = 0.98f) { onEditRule(rule) },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = rule.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = rule.triggerType.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            val extLabel = if (rule.extensions.isEmpty()) {
                                "All files"
                            } else {
                                rule.extensions.joinToString(", ") { ".${it.uppercase(Locale.ROOT)}" }
                            }
                            val ageLabel = if (rule.minAgeDays > 0) " • ≥${rule.minAgeDays}d old" else ""
                            Text(
                                text = "$extLabel • ${rule.actionType.label}$ageLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BouncySwitch(
                            checked = rule.isEnabled,
                            onCheckedChange = { onToggleRule(rule.id) }
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Watch: ${rule.sourceFolderPath.removePrefix("/storage/emulated/0").ifBlank { "/" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val targetDesc = when (rule.actionType) {
                                JanitorActionType.COMPRESS_WEBP -> "Convert to efficient 85% WebP in-place"
                                JanitorActionType.EXTRACT_ZIP -> "Unpack archive & move original to Bin"
                                JanitorActionType.LOCK_IN_VAULT -> "Encrypt with AES-256-GCM inside Vault"
                                JanitorActionType.MOVE_TO_TRASH -> "Move safely to AeroFiles Bin"
                                else -> "Target: ${rule.destinationFolderPath.removePrefix("/storage/emulated/0").ifBlank { "/" }}"
                            }
                            Text(
                                text = targetDesc,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (rule.lastMovedCount > 0) "Last run: ${rule.lastMovedCount} file(s)" else "Not run yet",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BouncyIconButton(
                                onClick = { onRunNow(rule.id) },
                                icon = Icons.Rounded.PlayArrow,
                                contentDescription = "Run rule now",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                size = 38.dp
                            )
                            BouncyIconButton(
                                onClick = { onDeleteRule(rule.id) },
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete rule",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                size = 38.dp
                            )
                        }
                    }
                }
            }
        }

        item(key = "history_heading", contentType = "section_title") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Execution History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (state.janitorLogs.isEmpty()) {
            item(key = "history_empty", contentType = "empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = "No automated runs recorded yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(
                items = state.janitorLogs,
                key = { "${it.timestampMillis}_${it.ruleName}" },
                contentType = { "log" }
            ) { log ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyItemPlacement(this),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(log.ruleName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(log.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (log.actionRecords.isNotEmpty() && !log.undone) {
                            Spacer(Modifier.width(8.dp))
                            BouncyIconButton(
                                onClick = { onUndoLog(log) },
                                icon = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo automation actions",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                size = 36.dp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = if (log.undone) "Undone" else log.timestampLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
