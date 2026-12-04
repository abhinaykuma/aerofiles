package com.expressive.files.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.DocFormat
import com.expressive.files.data.DocProcessResult
import com.expressive.files.data.DocSourceInfo
import com.expressive.files.data.DocsCompressorMode
import com.expressive.files.data.DocsProcessor
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocsConverterSheetContent(
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedSource by remember { mutableStateOf<String?>(null) }
    var sourceInfo by remember { mutableStateOf<DocSourceInfo?>(null) }
    var targetFormat by remember { mutableStateOf(DocFormat.DOCX) }
    var isProcessing by remember { mutableStateOf(false) }
    var resultInfo by remember { mutableStateOf<DocProcessResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedSource = uri.toString()
            resultInfo = null
            errorMsg = null
        }
    }

    LaunchedEffect(selectedSource) {
        val src = selectedSource ?: return@LaunchedEffect
        DocsProcessor.inspectDocSource(context, src).onSuccess { info ->
            sourceInfo = info
            if (info.ext.equals(targetFormat.ext, ignoreCase = true)) {
                targetFormat = if (info.ext == "pdf") DocFormat.DOCX else DocFormat.PDF
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Docs Converter", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Convert PDF ↔ Word, PPT, Excel & TXT completely on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Source Document", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                BouncyButton(
                    onClick = {
                        docPicker.launch(
                            arrayOf(
                                "application/pdf",
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.ms-powerpoint",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/vnd.ms-excel",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "text/*"
                            )
                        )
                    },
                    leadingIcon = Icons.Rounded.Description,
                    text = if (selectedSource == null) "Pick PDF / Word / PPT / Excel / TXT" else "Choose Different File",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                sourceInfo?.let { info ->
                    DocSelectedSummaryCard(info)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. Convert To Format", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DocFormat.entries.forEach { fmt ->
                        BouncyFilterChip(
                            selected = targetFormat == fmt,
                            onClick = { targetFormat = fmt },
                            label = "${fmt.label} (.${fmt.ext})"
                        )
                    }
                }
            }
        }

        errorMsg?.let { msg ->
            Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        BouncyButton(
            onClick = {
                val src = selectedSource ?: return@BouncyButton
                isProcessing = true
                errorMsg = null
                scope.launch {
                    DocsProcessor.convertDocument(context, src, targetFormat)
                        .onSuccess { res -> resultInfo = res }
                        .onFailure { err ->
                            val m = err.message ?: "Conversion failed"
                            errorMsg = m
                            onStatusMessage(m)
                        }
                    isProcessing = false
                }
            },
            enabled = selectedSource != null && !isProcessing,
            leadingIcon = Icons.Rounded.SwapHoriz,
            text = if (isProcessing) "Converting…" else "Convert to ${targetFormat.label}",
            modifier = Modifier.fillMaxWidth()
        )

        resultInfo?.let { res ->
            DocResultSummaryCard(
                res = res,
                onShare = { shareDocResult(context, res, onStatusMessage) },
                onDone = { onDone("Saved ${res.outputFile.name}") }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocsCompressorSheetContent(
    initialMode: DocsCompressorMode,
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeMode by remember(initialMode) { mutableStateOf(initialMode) }
    var selectedSource by remember { mutableStateOf<String?>(null) }
    var sourceInfo by remember { mutableStateOf<DocSourceInfo?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var resultInfo by remember { mutableStateOf<DocProcessResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Compress Target KB state
    var targetKbText by remember { mutableStateOf("250") }

    // PDF Password Lock / Unlock state
    var unlockMode by remember { mutableStateOf(false) }
    var pdfPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedSource = uri.toString()
            resultInfo = null
            errorMsg = null
        }
    }

    LaunchedEffect(selectedSource) {
        val src = selectedSource ?: return@LaunchedEffect
        DocsProcessor.inspectDocSource(context, src).onSuccess { info ->
            sourceInfo = info
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = activeMode.title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = activeMode.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DocsCompressorMode.entries.forEach { mode ->
                BouncyFilterChip(
                    selected = activeMode == mode,
                    onClick = {
                        activeMode = mode
                        resultInfo = null
                        errorMsg = null
                    },
                    label = mode.title,
                    leadingIcon = if (mode == DocsCompressorMode.COMPRESS_SIZE) Icons.Rounded.Compress else Icons.Rounded.Lock
                )
            }
        }

        // Source File Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (activeMode == DocsCompressorMode.COMPRESS_SIZE) {
                        "1. Document (PDF, Excel or PPT)"
                    } else {
                        "1. Select PDF Document"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                BouncyButton(
                    onClick = {
                        val mimes = if (activeMode == DocsCompressorMode.PDF_PASSWORD) {
                            arrayOf("application/pdf")
                        } else {
                            arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            )
                        }
                        docPicker.launch(mimes)
                    },
                    leadingIcon = Icons.Rounded.Description,
                    text = if (selectedSource == null) {
                        if (activeMode == DocsCompressorMode.PDF_PASSWORD) "Pick PDF from Device" else "Pick PDF / PPTX / XLSX"
                    } else {
                        "Choose Different File"
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                sourceInfo?.let { info ->
                    DocSelectedSummaryCard(info)
                }
            }
        }

        when (activeMode) {
            DocsCompressorMode.COMPRESS_SIZE -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("2. Target File Size", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(100, 250, 500, 1024, 2048).forEach { preset ->
                                BouncyFilterChip(
                                    selected = targetKbText == preset.toString(),
                                    onClick = { targetKbText = preset.toString() },
                                    label = if (preset >= 1024) "${preset / 1024} MB" else "$preset KB"
                                )
                            }
                        }
                        OutlinedTextField(
                            value = targetKbText,
                            onValueChange = { raw -> targetKbText = raw.filter { it.isDigit() }.take(6) },
                            label = { Text("Required size (KB)") },
                            suffix = { Text("KB") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                errorMsg?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        val kb = targetKbText.toIntOrNull()?.coerceAtLeast(15) ?: 250
                        isProcessing = true
                        errorMsg = null
                        scope.launch {
                            DocsProcessor.compressDocumentToTargetKb(context, src, kb)
                                .onSuccess { res -> resultInfo = res }
                                .onFailure { err ->
                                    val m = err.message ?: "Compression failed"
                                    errorMsg = m
                                    onStatusMessage(m)
                                }
                            isProcessing = false
                        }
                    },
                    enabled = selectedSource != null && !isProcessing,
                    leadingIcon = Icons.Rounded.Compress,
                    text = if (isProcessing) "Compressing…" else "Compress to ${targetKbText.ifBlank { "250" }} KB",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            DocsCompressorMode.PDF_PASSWORD -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("2. Password Action", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BouncyFilterChip(
                                selected = !unlockMode,
                                onClick = {
                                    unlockMode = false
                                    errorMsg = null
                                    resultInfo = null
                                },
                                label = "Add Password",
                                leadingIcon = Icons.Rounded.Lock
                            )
                            BouncyFilterChip(
                                selected = unlockMode,
                                onClick = {
                                    unlockMode = true
                                    errorMsg = null
                                    resultInfo = null
                                },
                                label = "Remove Password",
                                leadingIcon = Icons.Rounded.LockOpen
                            )
                        }
                        OutlinedTextField(
                            value = pdfPassword,
                            onValueChange = {
                                pdfPassword = it
                                errorMsg = null
                            },
                            label = {
                                Text(if (unlockMode) "Enter current PDF password" else "Create new PDF password")
                            },
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle password"
                                    )
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                errorMsg?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        isProcessing = true
                        errorMsg = null
                        scope.launch {
                            val res = if (unlockMode) {
                                DocsProcessor.unlockPdfRemovePassword(context, src, pdfPassword)
                            } else {
                                DocsProcessor.protectPdfWithPassword(context, src, pdfPassword)
                            }
                            res.onSuccess { out -> resultInfo = out }
                                .onFailure { err ->
                                    val m = err.message ?: "PDF password action failed"
                                    errorMsg = m
                                    onStatusMessage(m)
                                }
                            isProcessing = false
                        }
                    },
                    enabled = selectedSource != null && pdfPassword.isNotBlank() && !isProcessing,
                    leadingIcon = if (unlockMode) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    text = when {
                        isProcessing -> "Processing PDF…"
                        unlockMode -> "Verify & Remove Password"
                        else -> "Lock PDF with Password"
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        resultInfo?.let { res ->
            DocResultSummaryCard(
                res = res,
                onShare = { shareDocResult(context, res, onStatusMessage) },
                onDone = { onDone("Saved ${res.outputFile.name}") }
            )
        }
    }
}

@Composable
private fun DocSelectedSummaryCard(info: DocSourceInfo) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = info.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${info.ext.uppercase()} • ${info.summaryLabel} • ${formatFileSize(info.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DocResultSummaryCard(
    res: DocProcessResult,
    onShare: () -> Unit,
    onDone: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                Text("Saved to Documents/AeroFiles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "${res.outputFile.name}\n${res.detailLabel}\n${formatFileSize(res.originalBytes)} → ${formatFileSize(res.outputBytes)}",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BouncyButton(
                    onClick = onShare,
                    leadingIcon = Icons.Rounded.Share,
                    text = "Share",
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                BouncyButton(
                    onClick = onDone,
                    text = "Done",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun shareDocResult(
    context: android.content.Context,
    res: DocProcessResult,
    onStatusMessage: (String) -> Unit
) {
    val ext = res.outputFile.extension.lowercase()
    val mime = when (ext) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "txt" -> "text/plain"
        else -> "*/*"
    }
    val item = FileItem(
        id = res.outputFile.absolutePath,
        name = res.outputFile.name,
        path = res.outputFile.absolutePath,
        parentPath = res.outputFile.parent.orEmpty(),
        volumeKind = StorageVolumeKind.INTERNAL,
        isDirectory = false,
        category = FileCategory.DOCUMENTS,
        extension = ext,
        mimeCategory = "doc",
        sizeBytes = res.outputBytes,
        formattedSize = formatFileSize(res.outputBytes),
        modifiedMillis = res.outputFile.lastModified(),
        formattedDate = "Just now",
        mimeType = mime
    )
    FileOpener.shareFile(context, item).onFailure {
        onStatusMessage(it.message ?: "Share failed")
    }
}

@Composable
fun OcrResultSheetContent(
    pdfFile: FileItem,
    extractedText: String,
    onOpenPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Searchable Scan + OCR", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Saved as ${pdfFile.name} with searchable OCR text layer in Documents/AeroFiles.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (extractedText.isBlank()) "No readable text detected on scanned pages."
                    else extractedText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 14,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (extractedText.isNotBlank()) {
            BouncyButton(
                onClick = {
                    clipboard.setText(AnnotatedString(extractedText))
                    onStatusMessage("OCR text copied to clipboard")
                },
                leadingIcon = Icons.Rounded.ContentCopy,
                text = "Copy Extracted Text",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            BouncyButton(
                onClick = onSharePdf,
                leadingIcon = Icons.Rounded.Share,
                text = "Share PDF",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = onOpenPdf,
                leadingIcon = Icons.Rounded.Description,
                text = "Open PDF",
                modifier = Modifier.weight(1f)
            )
        }
    }
}
