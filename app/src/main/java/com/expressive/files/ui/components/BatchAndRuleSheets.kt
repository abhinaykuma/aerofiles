package com.expressive.files.ui.components

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.DateFormatUtils
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.JanitorTriggerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutomationRuleEditorSheetContent(
    existing: JanitorRule?,
    defaultSource: String,
    onSave: (JanitorRule) -> Unit,
    onCancel: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "Custom Rule") }
    var triggerType by remember { mutableStateOf(existing?.triggerType ?: JanitorTriggerType.ON_FILE_CREATED) }
    var source by remember { mutableStateOf(existing?.sourceFolderPath ?: defaultSource) }
    var extensionsText by remember { mutableStateOf(existing?.extensions?.joinToString(", ") ?: "pdf, docx, apk") }
    var prefix by remember { mutableStateOf(existing?.namePrefixFilter ?: "") }
    var minAgeText by remember { mutableStateOf((existing?.minAgeDays ?: 0).toString()) }
    var actionType by remember { mutableStateOf(existing?.actionType ?: JanitorActionType.MOVE_TO_FOLDER) }
    var dest by remember {
        mutableStateOf(
            existing?.destinationFolderPath?.ifBlank { "${File(defaultSource).parent ?: defaultSource}/Organized" }
                ?: "${File(defaultSource).parent ?: defaultSource}/Organized"
        )
    }

    val needsDestFolder = actionType in setOf(
        JanitorActionType.MOVE_TO_FOLDER,
        JanitorActionType.COPY_TO_FOLDER,
        JanitorActionType.EXTRACT_ZIP,
        JanitorActionType.COMPRESS_WEBP
    )

    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (existing == null) "New Automation Rule" else "Edit Automation Rule", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())

        Text("Trigger Schedule", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JanitorTriggerType.entries.forEach { trig ->
                BouncyFilterChip(selected = triggerType == trig, onClick = { triggerType = trig }, label = trig.label)
            }
        }

        OutlinedTextField(value = source, onValueChange = { source = it }, label = { Text("Watched folder path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = extensionsText, onValueChange = { extensionsText = it }, label = { Text("Extensions (blank = all files)") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Prefix filter") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1.5f))
            OutlinedTextField(value = minAgeText, onValueChange = { minAgeText = it }, label = { Text("Min age (days)") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
        }

        Text("Automation Action", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JanitorActionType.entries.forEach { act ->
                BouncyFilterChip(selected = actionType == act, onClick = { actionType = act }, label = act.label)
            }
        }
        if (needsDestFolder) {
            OutlinedTextField(value = dest, onValueChange = { dest = it }, label = { Text("Destination folder path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            BouncyButton(
                onClick = {
                    val rule = JanitorRule(
                        id = existing?.id ?: "rule_${UUID.randomUUID().toString().take(8)}",
                        name = name.trim().ifBlank { "Automation Rule" },
                        isEnabled = existing?.isEnabled ?: false,
                        triggerType = triggerType,
                        sourceFolderPath = source.trim(),
                        extensions = extensionsText.split(',').map { it.trim().lowercase().removePrefix(".") }.filter { it.isNotBlank() },
                        namePrefixFilter = prefix.trim(),
                        actionType = actionType,
                        destinationFolderPath = if (needsDestFolder) dest.trim() else "",
                        minAgeDays = minAgeText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        lastRunTimestamp = existing?.lastRunTimestamp ?: 0L,
                        lastMovedCount = existing?.lastMovedCount ?: 0
                    )
                    onSave(rule)
                },
                text = "Save Rule",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun BatchPatternRenameSheetContent(
    items: List<FileItem>,
    onApply: (List<Pair<String, String>>) -> Unit,
    onCancel: () -> Unit
) {
    var template by remember { mutableStateOf("{Name}_{Counter:001}.{ext}") }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var startIndex by remember { mutableIntStateOf(1) }
    var padDigits by remember { mutableIntStateOf(3) }

    val resolutionByPath = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(items) {
        withContext(Dispatchers.IO) {
            items.forEach { file ->
                if (file.isDirectory || resolutionByPath.containsKey(file.path)) return@forEach
                val resLabel = when (file.category) {
                    FileCategory.IMAGES -> runCatching {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.path, opts)
                        if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth}x${opts.outHeight}" else ""
                    }.getOrDefault("")
                    FileCategory.VIDEOS -> runCatching {
                        val mmr = MediaMetadataRetriever()
                        try {
                            mmr.setDataSource(file.path)
                            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                            if (w > 0 && h > 0) "${w}x${h}" else ""
                        } finally {
                            mmr.release()
                        }
                    }.getOrDefault("")
                    else -> ""
                }
                if (resLabel.isNotEmpty()) {
                    resolutionByPath[file.path] = resLabel
                }
            }
        }
    }

    val counterFormatRegex = remember { Regex("\\{Counter:(0+)\\}", RegexOption.IGNORE_CASE) }

    val previewRenames = remember(items, template, findText, replaceText, startIndex, padDigits, resolutionByPath.size) {
        items.mapIndexed { idx, file ->
            val rawName = if (file.isDirectory) file.name else file.name.substringBeforeLast('.', file.name)
            val ext = if (file.isDirectory) "" else file.extension
            val cleanBase = if (findText.isNotEmpty()) rawName.replace(findText, replaceText) else rawName
            val num = startIndex + idx
            val paddedIndex = num.toString().padStart(padDigits.coerceIn(1, 5), '0')
            val dateStr = DateFormatUtils.formatIsoDate(file.modifiedMillis)
            val folderName = File(file.parentPath).name.ifBlank { "Files" }
            val resTag = resolutionByPath[file.path].orEmpty()

            var formatted = counterFormatRegex.replace(template) { m ->
                num.toString().padStart(m.groupValues[1].length.coerceIn(1, 6), '0')
            }
            formatted = formatted
                .replace("{Name}", cleanBase, ignoreCase = true)
                .replace("{Counter}", paddedIndex, ignoreCase = true)
                .replace("{index}", paddedIndex, ignoreCase = true)
                .replace("{Date}", dateStr, ignoreCase = true)
                .replace("{Folder}", folderName, ignoreCase = true)
                .replace("{Res}", resTag, ignoreCase = true)
                .replace("{ext}", ext, ignoreCase = true)
                .replace("..", ".")
                .replace("__", "_")
                .trim(' ', '_', '-', '.')
            if (formatted.isBlank()) formatted = file.name
            file to formatted
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Batch Rename (${items.size})", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Tokens: {Name}, {Date}, {Counter:001}, {Folder}, {Res}, {ext}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = template,
            onValueChange = { template = it },
            label = { Text("Pattern template") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = findText,
                onValueChange = { findText = it },
                label = { Text("Find") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = replaceText,
                onValueChange = { replaceText = it },
                label = { Text("Replace") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Start:", style = MaterialTheme.typography.labelLarge)
            listOf(1, 10, 100).forEach { start ->
                BouncyFilterChip(selected = startIndex == start, onClick = { startIndex = start }, label = "$start")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text("Pad:", style = MaterialTheme.typography.labelLarge)
            listOf(1, 2, 3).forEach { p ->
                BouncyFilterChip(selected = padDigits == p, onClick = { padDigits = p }, label = "${p}d")
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(previewRenames.take(15), key = { it.first.path }, contentType = { "rename_preview" }) { (file, newName) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("  →  ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = newName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(
                onClick = onCancel,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = { onApply(previewRenames.map { it.first.path to it.second }) },
                leadingIcon = Icons.Rounded.Edit,
                text = "Rename All",
                modifier = Modifier.weight(1f)
            )
        }
    }
}
