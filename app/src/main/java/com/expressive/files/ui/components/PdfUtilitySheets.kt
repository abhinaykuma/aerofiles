package com.expressive.files.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CallMerge
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import com.expressive.files.data.FileOpener
import com.expressive.files.data.PdfSplitMode
import com.expressive.files.data.PdfToolsProcessor
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.theme.ExpressiveRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfUtilityModalHost(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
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
                .bouncyContentSize(),
            content = content
        )
    }
}

/**
 * Standalone Material 3 Expressive modal bottom sheet for converting multiple ordered images into a PDF.
 */
@Composable
fun ImagesToPdfSheet(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    PdfUtilityModalHost(onDismiss = onDismiss) {
        ImagesToPdfSheetContent(onDismiss = onDismiss, onCreated = onCreated)
    }
}

/**
 * Sheet body for converting multiple ordered images into a PDF via [PdfToolsProcessor.imagesToPdf].
 */
@Composable
fun ImagesToPdfSheetContent(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var outputName by remember { mutableStateOf("Images_PDF") }
    var isProcessing by remember { mutableStateOf(false) }
    var rawProgress by remember { mutableFloatStateOf(0f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var createdFile by remember { mutableStateOf<File?>(null) }

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress.coerceIn(0f, 1f),
        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.005f),
        label = "imagesToPdfProgress"
    )

    val appendUris: (List<Uri>) -> Unit = { uris ->
        if (uris.isNotEmpty()) {
            val existing = selectedUris.map { it.toString() }.toSet()
            val fresh = uris.filter { it.toString() !in existing }
            selectedUris = selectedUris + fresh
            errorMsg = null
            createdFile = null
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> appendUris(uris) }

    val documentImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> appendUris(uris) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Image to PDF", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Pick multiple images, arrange their page order, and combine them into an A4 PDF on-device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1. Images (${selectedUris.size} selected)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (selectedUris.isNotEmpty() && !isProcessing) {
                        BouncyIconButton(
                            onClick = {
                                selectedUris = emptyList()
                                createdFile = null
                                errorMsg = null
                            },
                            icon = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear selected images",
                            size = 34.dp
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    BouncyButton(
                        onClick = {
                            mediaPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isProcessing,
                        leadingIcon = Icons.Rounded.AddPhotoAlternate,
                        text = "Pick Photos",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    BouncyButton(
                        onClick = { documentImagePicker.launch(arrayOf("image/*")) },
                        enabled = !isProcessing,
                        leadingIcon = Icons.Rounded.FolderOpen,
                        text = "Browse Files",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                AnimatedVisibility(
                    visible = selectedUris.isNotEmpty(),
                    enter = MotionSpecs.BouncyEnter,
                    exit = MotionSpecs.BouncyExit
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        selectedUris.forEachIndexed { idx, uri ->
                            OrderedImageRow(
                                index = idx,
                                total = selectedUris.size,
                                uri = uri,
                                displayName = rememberUriDisplayName(context, uri),
                                enabled = !isProcessing,
                                onMoveUp = {
                                    if (idx > 0) selectedUris = selectedUris.swapItems(idx, idx - 1)
                                },
                                onMoveDown = {
                                    if (idx < selectedUris.lastIndex) selectedUris = selectedUris.swapItems(idx, idx + 1)
                                },
                                onRemove = {
                                    selectedUris = selectedUris.toMutableList().apply { removeAt(idx) }
                                }
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Output File Name", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("PDF file name") },
                    suffix = { Text(".pdf") },
                    singleLine = true,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        AnimatedVisibility(
            visible = isProcessing,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            SpringProgressCard(
                label = "Building PDF (${(animatedProgress * 100).toInt()}%)…",
                progress = animatedProgress
            )
        }

        errorMsg?.let { msg -> PdfUtilityErrorBanner(msg) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            BouncyButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = {
                    if (selectedUris.isEmpty()) return@BouncyButton
                    isProcessing = true
                    rawProgress = 0f
                    errorMsg = null
                    createdFile = null
                    scope.launch {
                        PdfToolsProcessor.imagesToPdf(
                            context = context,
                            sourceUris = selectedUris,
                            outputName = outputName.ifBlank { "Images_PDF" },
                            onProgress = { p -> rawProgress = p }
                        ).onSuccess { file ->
                            createdFile = file
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Failed to create PDF from images"
                        }
                        isProcessing = false
                    }
                },
                enabled = selectedUris.isNotEmpty() && !isProcessing,
                leadingIcon = Icons.Rounded.PictureAsPdf,
                text = if (isProcessing) "Creating…" else "Create PDF (${selectedUris.size})",
                modifier = Modifier.weight(1.4f)
            )
        }

        createdFile?.let { file ->
            SinglePdfResultCard(
                file = file,
                subtitle = "${selectedUris.size} page(s) • ${formatFileSize(file.length())}",
                onShare = {
                    shareFilesList(context, listOf(file)) { msg -> errorMsg = msg }
                },
                onDone = { onCreated(file) }
            )
        }
    }
}

private enum class HtmlInputMode(val label: String) {
    PICK_FILE("Pick .html File"),
    PASTE_HTML("Paste HTML")
}

/**
 * Standalone Material 3 Expressive modal bottom sheet for converting an `.html`/`.htm` file or HTML snippet into PDF.
 */
@Composable
fun HtmlToPdfSheet(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    PdfUtilityModalHost(onDismiss = onDismiss) {
        HtmlToPdfSheetContent(onDismiss = onDismiss, onCreated = onCreated)
    }
}

/**
 * Sheet body for converting `.html`/`.htm` or raw HTML into PDF via [PdfToolsProcessor.htmlToPdf].
 */
@Composable
fun HtmlToPdfSheetContent(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var inputMode by remember { mutableStateOf(HtmlInputMode.PICK_FILE) }
    var selectedHtmlUri by remember { mutableStateOf<Uri?>(null) }
    var rawHtml by remember { mutableStateOf("") }
    var outputName by remember { mutableStateOf("WebPage_PDF") }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var createdFile by remember { mutableStateOf<File?>(null) }

    val htmlPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedHtmlUri = uri
            errorMsg = null
            createdFile = null
            scope.launch {
                val name = withContext(Dispatchers.IO) { queryUriDisplayName(context, uri) }
                    .substringBeforeLast('.')
                if (name.isNotBlank() && outputName == "WebPage_PDF") {
                    outputName = name
                }
            }
        }
    }

    val canConvert = when (inputMode) {
        HtmlInputMode.PICK_FILE -> selectedHtmlUri != null
        HtmlInputMode.PASTE_HTML -> rawHtml.isNotBlank()
    } && !isProcessing

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("HTML to PDF", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Render an .html/.htm document or pasted HTML snippet into a paginated A4 PDF.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HtmlInputMode.entries.forEach { mode ->
                BouncyFilterChip(
                    selected = inputMode == mode,
                    onClick = {
                        inputMode = mode
                        errorMsg = null
                        createdFile = null
                    },
                    label = mode.label,
                    leadingIcon = if (mode == HtmlInputMode.PICK_FILE) Icons.Rounded.Description else Icons.Rounded.Code
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. HTML Source", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                when (inputMode) {
                    HtmlInputMode.PICK_FILE -> {
                        BouncyButton(
                            onClick = {
                                htmlPicker.launch(arrayOf("text/html", "application/xhtml+xml", "text/plain"))
                            },
                            enabled = !isProcessing,
                            leadingIcon = Icons.Rounded.Description,
                            text = if (selectedHtmlUri == null) "Pick .html / .htm File" else "Choose Different File",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        )
                        selectedHtmlUri?.let { uri ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Code, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = rememberUriDisplayName(context, uri),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    HtmlInputMode.PASTE_HTML -> {
                        OutlinedTextField(
                            value = rawHtml,
                            onValueChange = {
                                rawHtml = it
                                errorMsg = null
                            },
                            label = { Text("Paste HTML markup") },
                            placeholder = { Text("<h1>Report</h1><p>Hello world…</p>") },
                            minLines = 5,
                            maxLines = 9,
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Output File Name", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("PDF file name") },
                    suffix = { Text(".pdf") },
                    singleLine = true,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        errorMsg?.let { msg -> PdfUtilityErrorBanner(msg) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            BouncyButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = {
                    isProcessing = true
                    errorMsg = null
                    createdFile = null
                    scope.launch {
                        PdfToolsProcessor.htmlToPdf(
                            context = context,
                            sourceUri = if (inputMode == HtmlInputMode.PICK_FILE) selectedHtmlUri else null,
                            rawHtml = if (inputMode == HtmlInputMode.PASTE_HTML) rawHtml else null,
                            outputName = outputName.ifBlank { "WebPage_PDF" }
                        ).onSuccess { file ->
                            createdFile = file
                        }.onFailure { err ->
                            errorMsg = err.message ?: "HTML to PDF conversion failed"
                        }
                        isProcessing = false
                    }
                },
                enabled = canConvert,
                leadingIcon = Icons.Rounded.PictureAsPdf,
                text = if (isProcessing) "Rendering…" else "Convert to PDF",
                modifier = Modifier.weight(1.4f)
            )
        }

        createdFile?.let { file ->
            SinglePdfResultCard(
                file = file,
                subtitle = formatFileSize(file.length()),
                onShare = {
                    shareFilesList(context, listOf(file)) { msg -> errorMsg = msg }
                },
                onDone = { onCreated(file) }
            )
        }
    }
}

private enum class SplitModeOption(val label: String) {
    EVERY_N("Every N pages"),
    RANGE("Page range"),
    ALL_SINGLE("All single pages")
}

/**
 * Standalone Material 3 Expressive modal bottom sheet for splitting a PDF into chunks, a page range, or single pages.
 */
@Composable
fun SplitPdfSheet(
    onDismiss: () -> Unit,
    onCompleted: (List<File>) -> Unit
) {
    PdfUtilityModalHost(onDismiss = onDismiss) {
        SplitPdfSheetContent(onDismiss = onDismiss, onCompleted = onCompleted)
    }
}

/**
 * Sheet body for splitting a PDF via [PdfToolsProcessor.getPdfPageCount] and [PdfToolsProcessor.splitPdf].
 */
@Composable
fun SplitPdfSheetContent(
    onDismiss: () -> Unit,
    onCompleted: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var pageCount by remember { mutableStateOf<Int?>(null) }
    var isCounting by remember { mutableStateOf(false) }
    var splitOption by remember { mutableStateOf(SplitModeOption.EVERY_N) }
    var everyNText by remember { mutableStateOf("1") }
    var rangeStartText by remember { mutableStateOf("1") }
    var rangeEndText by remember { mutableStateOf("1") }
    var outputDirName by remember { mutableStateOf("Split_PDF") }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var splitFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedPdfUri = uri
            pageCount = null
            errorMsg = null
            splitFiles = emptyList()
        }
    }

    LaunchedEffect(selectedPdfUri) {
        val uri = selectedPdfUri ?: return@LaunchedEffect
        isCounting = true
        errorMsg = null
        PdfToolsProcessor.getPdfPageCount(context, uri)
            .onSuccess { count ->
                pageCount = count
                rangeStartText = "1"
                rangeEndText = count.coerceAtLeast(1).toString()
            }
            .onFailure { err ->
                pageCount = null
                errorMsg = err.message ?: "Unable to read PDF page count"
            }
        isCounting = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Split PDF", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Extract a page range, split every N pages, or burst every page into its own PDF.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Source PDF", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                BouncyButton(
                    onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                    enabled = !isProcessing,
                    leadingIcon = Icons.Rounded.PictureAsPdf,
                    text = if (selectedPdfUri == null) "Pick PDF File" else "Choose Different PDF",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                selectedPdfUri?.let { uri ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = rememberUriDisplayName(context, uri),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    isCounting -> "Reading page count…"
                                    pageCount != null -> "$pageCount page(s) detected"
                                    else -> "Page count unavailable"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. Split Mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SplitModeOption.entries.forEach { opt ->
                        BouncyFilterChip(
                            selected = splitOption == opt,
                            onClick = {
                                splitOption = opt
                                errorMsg = null
                            },
                            label = opt.label
                        )
                    }
                }

                when (splitOption) {
                    SplitModeOption.EVERY_N -> {
                        OutlinedTextField(
                            value = everyNText,
                            onValueChange = { raw -> everyNText = raw.filter { it.isDigit() }.take(4) },
                            label = { Text("Pages per split file") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SplitModeOption.RANGE -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = rangeStartText,
                                onValueChange = { raw -> rangeStartText = raw.filter { it.isDigit() }.take(5) },
                                label = { Text("Start page") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                enabled = !isProcessing,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = rangeEndText,
                                onValueChange = { raw -> rangeEndText = raw.filter { it.isDigit() }.take(5) },
                                label = { Text("End page") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                enabled = !isProcessing,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    SplitModeOption.ALL_SINGLE -> {
                        Text(
                            text = pageCount?.let { "Creates $it single-page PDFs inside Documents/AeroFiles/$outputDirName." }
                                ?: "Creates one single-page PDF per page inside Documents/AeroFiles.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = outputDirName,
                    onValueChange = { outputDirName = it },
                    label = { Text("Output folder inside Documents/AeroFiles") },
                    singleLine = true,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        errorMsg?.let { msg -> PdfUtilityErrorBanner(msg) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            BouncyButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = {
                    val uri = selectedPdfUri ?: return@BouncyButton
                    val total = pageCount ?: 0
                    if (total <= 0) {
                        errorMsg = "Select a valid, unencrypted PDF first"
                        return@BouncyButton
                    }
                    val mode: PdfSplitMode = when (splitOption) {
                        SplitModeOption.EVERY_N -> {
                            val n = everyNText.toIntOrNull() ?: 0
                            if (n < 1) {
                                errorMsg = "Enter at least 1 page per file"
                                return@BouncyButton
                            }
                            PdfSplitMode.EveryNPages(n)
                        }
                        SplitModeOption.RANGE -> {
                            val s = rangeStartText.toIntOrNull() ?: 0
                            val e = rangeEndText.toIntOrNull() ?: 0
                            if (s < 1 || e > total || s > e) {
                                errorMsg = "Enter a valid range between 1 and $total"
                                return@BouncyButton
                            }
                            PdfSplitMode.Range(s, e)
                        }
                        SplitModeOption.ALL_SINGLE -> PdfSplitMode.AllSinglePages
                    }

                    isProcessing = true
                    errorMsg = null
                    splitFiles = emptyList()
                    scope.launch {
                        PdfToolsProcessor.splitPdf(
                            context = context,
                            sourceUri = uri,
                            mode = mode,
                            outputDirName = outputDirName.ifBlank { "Split_PDF" }
                        ).onSuccess { files ->
                            splitFiles = files
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Failed to split PDF"
                        }
                        isProcessing = false
                    }
                },
                enabled = selectedPdfUri != null && (pageCount ?: 0) > 0 && !isCounting && !isProcessing,
                leadingIcon = Icons.Rounded.CallSplit,
                text = if (isProcessing) "Splitting…" else "Split PDF",
                modifier = Modifier.weight(1.4f)
            )
        }

        if (splitFiles.isNotEmpty()) {
            MultiPdfResultCard(
                files = splitFiles,
                folderLabel = outputDirName.ifBlank { "Split_PDF" },
                onShareAll = {
                    shareFilesList(context, splitFiles) { msg -> errorMsg = msg }
                },
                onDone = { onCompleted(splitFiles) }
            )
        }
    }
}

/**
 * Standalone Material 3 Expressive modal bottom sheet for merging 2+ ordered PDFs into one PDF.
 */
@Composable
fun MergePdfSheet(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    PdfUtilityModalHost(onDismiss = onDismiss) {
        MergePdfSheetContent(onDismiss = onDismiss, onCreated = onCreated)
    }
}

/**
 * Sheet body for merging 2+ ordered PDFs via [PdfToolsProcessor.mergePdfs].
 */
@Composable
fun MergePdfSheetContent(
    onDismiss: () -> Unit,
    onCreated: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPdfs by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var outputName by remember { mutableStateOf("Merged_PDF") }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var createdFile by remember { mutableStateOf<File?>(null) }

    val pdfMultiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val existing = selectedPdfs.map { it.toString() }.toSet()
            val fresh = uris.filter { it.toString() !in existing }
            selectedPdfs = selectedPdfs + fresh
            errorMsg = null
            createdFile = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Merge PDF", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Pick 2 or more PDF files, reorder them in sequence, and combine them into one PDF.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1. PDFs to Merge (${selectedPdfs.size} selected)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (selectedPdfs.isNotEmpty() && !isProcessing) {
                        BouncyIconButton(
                            onClick = {
                                selectedPdfs = emptyList()
                                createdFile = null
                                errorMsg = null
                            },
                            icon = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear PDF list",
                            size = 34.dp
                        )
                    }
                }

                BouncyButton(
                    onClick = { pdfMultiPicker.launch(arrayOf("application/pdf")) },
                    enabled = !isProcessing,
                    leadingIcon = Icons.Rounded.PictureAsPdf,
                    text = if (selectedPdfs.isEmpty()) "Select 2+ PDF Files" else "Add More PDFs",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )

                if (selectedPdfs.size == 1) {
                    Text(
                        text = "Add at least 1 more PDF file to merge.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = selectedPdfs.isNotEmpty(),
                    enter = MotionSpecs.BouncyEnter,
                    exit = MotionSpecs.BouncyExit
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        selectedPdfs.forEachIndexed { idx, uri ->
                            OrderedPdfRow(
                                index = idx,
                                total = selectedPdfs.size,
                                displayName = rememberUriDisplayName(context, uri),
                                enabled = !isProcessing,
                                onMoveUp = {
                                    if (idx > 0) selectedPdfs = selectedPdfs.swapItems(idx, idx - 1)
                                },
                                onMoveDown = {
                                    if (idx < selectedPdfs.lastIndex) selectedPdfs = selectedPdfs.swapItems(idx, idx + 1)
                                },
                                onRemove = {
                                    selectedPdfs = selectedPdfs.toMutableList().apply { removeAt(idx) }
                                }
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Output File Name", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("Merged PDF name") },
                    suffix = { Text(".pdf") },
                    singleLine = true,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        errorMsg?.let { msg -> PdfUtilityErrorBanner(msg) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            BouncyButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = {
                    if (selectedPdfs.size < 2) return@BouncyButton
                    isProcessing = true
                    errorMsg = null
                    createdFile = null
                    scope.launch {
                        PdfToolsProcessor.mergePdfs(
                            context = context,
                            sourceUris = selectedPdfs,
                            outputName = outputName.ifBlank { "Merged_PDF" }
                        ).onSuccess { file ->
                            createdFile = file
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Failed to merge PDFs"
                        }
                        isProcessing = false
                    }
                },
                enabled = selectedPdfs.size >= 2 && !isProcessing,
                leadingIcon = Icons.Rounded.CallMerge,
                text = if (isProcessing) "Merging…" else "Merge (${selectedPdfs.size} PDFs)",
                modifier = Modifier.weight(1.4f)
            )
        }

        createdFile?.let { file ->
            SinglePdfResultCard(
                file = file,
                subtitle = "${selectedPdfs.size} PDFs merged • ${formatFileSize(file.length())}",
                onShare = {
                    shareFilesList(context, listOf(file)) { msg -> errorMsg = msg }
                },
                onDone = { onCreated(file) }
            )
        }
    }
}

@Composable
private fun OrderedImageRow(
    index: Int,
    total: Int,
    uri: Uri,
    displayName: String,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = uri,
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${index + 1}. $displayName",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Page ${index + 1}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ReorderControls(
                canMoveUp = enabled && index > 0,
                canMoveDown = enabled && index < total - 1,
                canRemove = enabled,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onRemove = onRemove
            )
        }
    }
}

@Composable
private fun OrderedPdfRow(
    index: Int,
    total: Int,
    displayName: String,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            ReorderControls(
                canMoveUp = enabled && index > 0,
                canMoveDown = enabled && index < total - 1,
                canRemove = enabled,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onRemove = onRemove
            )
        }
    }
}

@Composable
private fun ReorderControls(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (canMoveUp) {
            BouncyIconButton(
                onClick = onMoveUp,
                icon = Icons.Rounded.ArrowUpward,
                contentDescription = "Move up",
                size = 32.dp
            )
        }
        if (canMoveDown) {
            BouncyIconButton(
                onClick = onMoveDown,
                icon = Icons.Rounded.ArrowDownward,
                contentDescription = "Move down",
                size = 32.dp
            )
        }
        if (canRemove) {
            BouncyIconButton(
                onClick = onRemove,
                icon = Icons.Rounded.Close,
                contentDescription = "Remove",
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                size = 32.dp
            )
        }
    }
}

@Composable
private fun SpringProgressCard(
    label: String,
    progress: Float
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
private fun PdfUtilityErrorBanner(message: String) {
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
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SinglePdfResultCard(
    file: File,
    subtitle: String,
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
                text = "${file.name}\n$subtitle",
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

@Composable
private fun MultiPdfResultCard(
    files: List<File>,
    folderLabel: String,
    onShareAll: () -> Unit,
    onDone: () -> Unit
) {
    val previewNames = files.take(3).joinToString("\n") { "• ${it.name}" } +
        if (files.size > 3) "\n…and ${files.size - 3} more" else ""
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                Text(
                    text = "Saved ${files.size} PDFs in Documents/AeroFiles/$folderLabel",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(text = previewNames, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BouncyButton(
                    onClick = onShareAll,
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

private fun <T> List<T>.swapItems(fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex !in indices || toIndex !in indices || fromIndex == toIndex) return this
    return toMutableList().apply {
        val item = removeAt(fromIndex)
        add(toIndex, item)
    }
}

@Composable
private fun rememberUriDisplayName(context: Context, uri: Uri): String {
    val fallback = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Selected file"
    val state by produceState(initialValue = fallback, uri) {
        value = withContext(Dispatchers.IO) { queryUriDisplayName(context, uri) }
    }
    return state
}

private fun queryUriDisplayName(context: Context, uri: Uri): String {
    val rawPath = uri.path
    if (uri.scheme == "file" && !rawPath.isNullOrBlank()) {
        return File(rawPath).name
    }
    var name: String? = null
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0)
        }
    }
    return name?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "Selected file"
}

private fun shareFilesList(
    context: Context,
    files: List<File>,
    onError: (String) -> Unit
) {
    val items = files.mapNotNull { file ->
        runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file) to "application/pdf"
        }.getOrNull()
    }
    FileOpener.shareMultiple(context, items).onFailure { err ->
        onError(err.message ?: "Unable to share PDF")
    }
}
