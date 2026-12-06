package com.expressive.files.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.screens.DocsToolEntry
import com.expressive.files.ui.theme.ExpressiveRadius
import kotlinx.coroutines.launch

private data class ConverterPresetConfig(
    val title: String,
    val subtitle: String,
    val pickLabel: String,
    val mimeFilters: Array<String>,
    val defaultTarget: DocFormat,
    val availableTargets: List<DocFormat>
)

private fun resolveConverterPreset(preset: DocsToolEntry?): ConverterPresetConfig = when (preset) {
    DocsToolEntry.WORD_TO_PDF -> ConverterPresetConfig(
        title = "Word to PDF",
        subtitle = "Convert .doc or .docx documents to PDF on your device.",
        pickLabel = "Pick Word Document (.doc / .docx)",
        mimeFilters = arrayOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ),
        defaultTarget = DocFormat.PDF,
        availableTargets = listOf(DocFormat.PDF)
    )
    DocsToolEntry.EXCEL_TO_PDF -> ConverterPresetConfig(
        title = "Excel to PDF",
        subtitle = "Convert .xls, .xlsx or .csv spreadsheets to PDF on your device.",
        pickLabel = "Pick Excel / CSV File",
        mimeFilters = arrayOf(
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "text/csv",
            "text/comma-separated-values"
        ),
        defaultTarget = DocFormat.PDF,
        availableTargets = listOf(DocFormat.PDF)
    )
    DocsToolEntry.PPT_TO_PDF -> ConverterPresetConfig(
        title = "PPT to PDF",
        subtitle = "Convert .ppt or .pptx presentations to PDF on your device.",
        pickLabel = "Pick PowerPoint File (.ppt / .pptx)",
        mimeFilters = arrayOf(
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        ),
        defaultTarget = DocFormat.PDF,
        availableTargets = listOf(DocFormat.PDF)
    )
    DocsToolEntry.TXT_TO_PDF -> ConverterPresetConfig(
        title = "TXT to PDF",
        subtitle = "Convert plain text (.txt) files to formatted PDF on your device.",
        pickLabel = "Pick Text File (.txt)",
        mimeFilters = arrayOf("text/plain"),
        defaultTarget = DocFormat.PDF,
        availableTargets = listOf(DocFormat.PDF)
    )
    DocsToolEntry.PDF_TO_WORD -> ConverterPresetConfig(
        title = "PDF to Word",
        subtitle = "Extract PDF content into an editable Word (.docx) document.",
        pickLabel = "Pick PDF File (.pdf)",
        mimeFilters = arrayOf("application/pdf"),
        defaultTarget = DocFormat.DOCX,
        availableTargets = listOf(DocFormat.DOCX, DocFormat.XLSX, DocFormat.PPTX, DocFormat.TXT)
    )
    DocsToolEntry.PDF_TO_EXCEL -> ConverterPresetConfig(
        title = "PDF to Excel",
        subtitle = "Extract structured PDF tables into an Excel (.xlsx) workbook.",
        pickLabel = "Pick PDF File (.pdf)",
        mimeFilters = arrayOf("application/pdf"),
        defaultTarget = DocFormat.XLSX,
        availableTargets = listOf(DocFormat.DOCX, DocFormat.XLSX, DocFormat.PPTX, DocFormat.TXT)
    )
    DocsToolEntry.PDF_TO_PPT -> ConverterPresetConfig(
        title = "PDF to PPT",
        subtitle = "Convert PDF pages into PowerPoint (.pptx) presentation slides.",
        pickLabel = "Pick PDF File (.pdf)",
        mimeFilters = arrayOf("application/pdf"),
        defaultTarget = DocFormat.PPTX,
        availableTargets = listOf(DocFormat.DOCX, DocFormat.XLSX, DocFormat.PPTX, DocFormat.TXT)
    )
    else -> ConverterPresetConfig(
        title = "Docs Converter",
        subtitle = "Convert PDF ↔ Word, PPT, Excel & TXT completely on your device.",
        pickLabel = "Pick PDF / Word / PPT / Excel / TXT",
        mimeFilters = arrayOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "text/*"
        ),
        defaultTarget = DocFormat.DOCX,
        availableTargets = DocFormat.entries
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocsConverterSheet(
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit,
    initialPreset: DocsToolEntry? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = ExpressiveRadius.Sheet,
            topEnd = ExpressiveRadius.Sheet
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .bouncyContentSize()
        ) {
            DocsConverterSheetContent(
                onDone = onDone,
                onStatusMessage = onStatusMessage,
                initialPreset = initialPreset
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocsConverterSheetContent(
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit,
    initialPreset: DocsToolEntry? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presetConfig = remember(initialPreset) { resolveConverterPreset(initialPreset) }

    var selectedSource by remember(initialPreset) { mutableStateOf<String?>(null) }
    var sourceInfo by remember(initialPreset) { mutableStateOf<DocSourceInfo?>(null) }
    var targetFormat by remember(initialPreset) { mutableStateOf(presetConfig.defaultTarget) }
    var isProcessing by remember { mutableStateOf(false) }
    var resultInfo by remember(initialPreset) { mutableStateOf<DocProcessResult?>(null) }
    var errorMsg by remember(initialPreset) { mutableStateOf<String?>(null) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedSource = uri.toString()
            sourceInfo = null
            resultInfo = null
            errorMsg = null
        }
    }

    LaunchedEffect(selectedSource) {
        val src = selectedSource ?: return@LaunchedEffect
        DocsProcessor.inspectDocSource(context, src)
            .onSuccess { info ->
                sourceInfo = info
                if (initialPreset == null && info.ext.equals(targetFormat.ext, ignoreCase = true)) {
                    targetFormat = if (info.ext == "pdf") DocFormat.DOCX else DocFormat.PDF
                }
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Unable to inspect selected document"
            }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(presetConfig.title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = presetConfig.subtitle,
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
                    onClick = { docPicker.launch(presetConfig.mimeFilters) },
                    leadingIcon = Icons.Rounded.Description,
                    text = if (selectedSource == null) presetConfig.pickLabel else "Choose Different File",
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
                    presetConfig.availableTargets.forEach { fmt ->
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
            DocErrorBanner(msg)
        }

        BouncyButton(
            onClick = {
                val src = selectedSource ?: return@BouncyButton
                isProcessing = true
                errorMsg = null
                scope.launch {
                    DocsProcessor.convertDocument(context, src, targetFormat)
                        .onSuccess { res ->
                            resultInfo = res
                            onStatusMessage("Saved ${res.outputFile.name}")
                        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocsCompressorSheet(
    initialMode: DocsCompressorMode = DocsCompressorMode.COMPRESS_SIZE,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit,
    initialLockUnlock: Boolean? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = ExpressiveRadius.Sheet,
            topEnd = ExpressiveRadius.Sheet
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .bouncyContentSize()
        ) {
            DocsCompressorSheetContent(
                initialMode = initialMode,
                onDone = onDone,
                onStatusMessage = onStatusMessage,
                initialLockUnlock = initialLockUnlock
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocsCompressorSheetContent(
    initialMode: DocsCompressorMode = DocsCompressorMode.COMPRESS_SIZE,
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit,
    initialLockUnlock: Boolean? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isDirectLockOrUnlock = initialLockUnlock != null
    var activeMode by remember(initialMode, initialLockUnlock) {
        mutableStateOf(
            if (isDirectLockOrUnlock) DocsCompressorMode.PDF_PASSWORD else initialMode
        )
    }
    var selectedSource by remember(initialMode, initialLockUnlock) { mutableStateOf<String?>(null) }
    var sourceInfo by remember(initialMode, initialLockUnlock) { mutableStateOf<DocSourceInfo?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var resultInfo by remember(initialMode, initialLockUnlock) { mutableStateOf<DocProcessResult?>(null) }
    var errorMsg by remember(initialMode, initialLockUnlock) { mutableStateOf<String?>(null) }

    // Compress Target KB state
    var targetKbText by remember { mutableStateOf("250") }

    // PDF Password Lock / Unlock state: true -> Lock PDF (unlockMode = false), false -> Unlock PDF (unlockMode = true)
    var unlockMode by remember(initialLockUnlock) {
        mutableStateOf(initialLockUnlock == false)
    }
    var pdfPassword by remember(initialLockUnlock) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedSource = uri.toString()
            sourceInfo = null
            resultInfo = null
            errorMsg = null
        }
    }

    LaunchedEffect(selectedSource) {
        val src = selectedSource ?: return@LaunchedEffect
        DocsProcessor.inspectDocSource(context, src)
            .onSuccess { info ->
                sourceInfo = info
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Unable to inspect selected document"
            }
    }

    val headerTitle = when (initialLockUnlock) {
        true -> "Lock PDF"
        false -> "Unlock PDF"
        null -> activeMode.title
    }
    val headerSubtitle = when (initialLockUnlock) {
        true -> "Protect a PDF with 128-bit password encryption on your device."
        false -> "Verify the current password and remove PDF encryption."
        null -> activeMode.subtitle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = headerTitle, style = MaterialTheme.typography.titleLarge)
        Text(
            text = headerSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!isDirectLockOrUnlock) {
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
                    DocErrorBanner(msg)
                }

                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        val kb = targetKbText.toIntOrNull()?.coerceAtLeast(15) ?: 250
                        isProcessing = true
                        errorMsg = null
                        scope.launch {
                            DocsProcessor.compressDocumentToTargetKb(context, src, kb)
                                .onSuccess { res ->
                                    resultInfo = res
                                    onStatusMessage("Saved ${res.outputFile.name}")
                                }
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
                        Text(
                            text = if (isDirectLockOrUnlock) {
                                if (unlockMode) "2. Current Password" else "2. New Password"
                            } else {
                                "2. Password Action"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (!isDirectLockOrUnlock) {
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
                    DocErrorBanner(msg)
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
                            res.onSuccess { out ->
                                resultInfo = out
                                onStatusMessage("Saved ${out.outputFile.name}")
                            }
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
private fun DocErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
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
