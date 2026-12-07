package com.expressive.files.ui.components

import android.content.Context
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.ArchiveEntryInfo
import com.expressive.files.data.FileItem
import com.expressive.files.data.OfficeDocumentEngine
import com.expressive.files.data.PptSlideData
import com.expressive.files.data.SpreadsheetData
import com.expressive.files.data.WordParagraphBlock
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Word (.docx / .doc) lightweight editor: headings, bullet lists, alignment, font size, colors & Save.
 */
@Composable
fun WordDocumentEditor(
    file: FileItem,
    onOpenExternal: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val corner = LocalExpressiveCornerRadius.current
    val blocks = remember(file.path, file.contentUri) { mutableStateListOf<WordParagraphBlock>() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var errorText by remember(file.path, file.contentUri) { mutableStateOf<String?>(null) }
    var loading by remember(file.path, file.contentUri) { mutableStateOf(true) }
    var workingSource by remember(file.path, file.contentUri) { mutableStateOf<StagedOfficeFile?>(null) }

    DisposableEffect(file.path, file.contentUri) {
        onDispose {
            workingSource?.cleanupIfStaged()
            workingSource = null
        }
    }

    LaunchedEffect(file.path, file.contentUri) {
        loading = true
        val stagedRes = withContext(Dispatchers.IO) {
            runCatching { resolveOfficeWorkingFile(context, file) }
        }
        stagedRes.onSuccess { staged ->
            workingSource = staged
            OfficeDocumentEngine.loadWordParagraphs(staged.workingFile.absolutePath)
                .onSuccess { loaded ->
                    blocks.clear()
                    if (loaded.isEmpty()) {
                        blocks += WordParagraphBlock(0, "")
                    } else {
                        blocks += loaded
                    }
                    errorText = null
                }
                .onFailure { errorText = it.message }
        }.onFailure {
            errorText = it.message ?: "Cannot open Word document"
        }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (errorText != null) {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = errorText.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(16.dp))
                    BouncyButton(
                        onClick = onOpenExternal,
                        leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        text = "Open in External Word App"
                    )
                }
            }
        } else if (loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Loading Word document…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val active = blocks.getOrNull(selectedIdx)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BouncyIconButton(
                    onClick = {
                        if (active != null) {
                            blocks[selectedIdx] = active.copy(isHeading = !active.isHeading)
                        }
                    },
                    icon = Icons.Rounded.Title,
                    contentDescription = "Heading",
                    active = active?.isHeading == true,
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = {
                        if (active != null) {
                            blocks[selectedIdx] = active.copy(isBullet = !active.isBullet)
                        }
                    },
                    icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = "Bullet",
                    active = active?.isBullet == true,
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = {
                        if (active != null) blocks[selectedIdx] = active.copy(alignment = "LEFT")
                    },
                    icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                    contentDescription = "Align Left",
                    active = active?.alignment == "LEFT",
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = {
                        if (active != null) blocks[selectedIdx] = active.copy(alignment = "CENTER")
                    },
                    icon = Icons.Rounded.FormatAlignCenter,
                    contentDescription = "Align Center",
                    active = active?.alignment == "CENTER",
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = {
                        if (active != null) blocks[selectedIdx] = active.copy(alignment = "RIGHT")
                    },
                    icon = Icons.Rounded.FormatAlignRight,
                    contentDescription = "Align Right",
                    active = active?.alignment == "RIGHT",
                    size = 40.dp
                )
                BouncyFilterChip(
                    selected = false,
                    onClick = {
                        if (active != null) {
                            blocks[selectedIdx] = active.copy(fontSizeSp = (active.fontSizeSp + 2).coerceAtMost(28))
                        }
                    },
                    label = "A+"
                )
                BouncyFilterChip(
                    selected = false,
                    onClick = {
                        if (active != null) {
                            blocks[selectedIdx] = active.copy(fontSizeSp = (active.fontSizeSp - 2).coerceAtLeast(12))
                        }
                    },
                    label = "A-"
                )
                BouncyIconButton(
                    onClick = {
                        val nextIdx = blocks.size
                        blocks += WordParagraphBlock(nextIdx, "")
                        selectedIdx = nextIdx
                    },
                    icon = Icons.Rounded.Add,
                    contentDescription = "Add paragraph",
                    size = 40.dp
                )
                BouncyButton(
                    onClick = {
                        val src = workingSource ?: return@BouncyButton
                        scope.launch {
                            OfficeDocumentEngine.saveWordParagraphs(src.workingFile.absolutePath, blocks.toList())
                                .mapCatching {
                                    withContext(Dispatchers.IO) {
                                        commitOfficeWorkingFile(context, src, "Saved ${file.name}")
                                    }
                                }
                                .onSuccess { msg -> onStatusMessage(msg) }
                                .onFailure { onStatusMessage("Save failed: ${it.message}") }
                        }
                    },
                    leadingIcon = Icons.Rounded.Save,
                    text = "Save"
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(blocks, key = { idx, _ -> "wp_$idx" }) { idx, block ->
                    val align = when (block.alignment) {
                        "CENTER" -> TextAlign.Center
                        "RIGHT" -> TextAlign.End
                        else -> TextAlign.Start
                    }
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = if (idx == selectedIdx) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .bouncyClick(pressedScale = 0.98f) { selectedIdx = idx }
                    ) {
                        OutlinedTextField(
                            value = block.text,
                            onValueChange = { updated ->
                                selectedIdx = idx
                                blocks[idx] = block.copy(text = updated)
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = (if (block.isHeading) block.fontSizeSp.coerceAtLeast(20) else block.fontSizeSp).sp,
                                fontWeight = if (block.isHeading) FontWeight.Bold else FontWeight.Normal,
                                textAlign = align
                            ),
                            prefix = if (block.isBullet) { { Text("• ") } } else null,
                            shape = RoundedCornerShape(corner),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * PowerPoint (.pptx / .ppt) slide deck pager + inline slide text box editor.
 */
@Composable
fun PptSlideDeckEditor(
    file: FileItem,
    onOpenExternal: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val corner = LocalExpressiveCornerRadius.current
    var slides by remember(file.path, file.contentUri) { mutableStateOf<List<PptSlideData>>(emptyList()) }
    var errorText by remember(file.path, file.contentUri) { mutableStateOf<String?>(null) }
    var loading by remember(file.path, file.contentUri) { mutableStateOf(true) }
    var workingSource by remember(file.path, file.contentUri) { mutableStateOf<StagedOfficeFile?>(null) }

    DisposableEffect(file.path, file.contentUri) {
        onDispose {
            workingSource?.cleanupIfStaged()
            workingSource = null
        }
    }

    LaunchedEffect(file.path, file.contentUri) {
        loading = true
        val stagedRes = withContext(Dispatchers.IO) {
            runCatching { resolveOfficeWorkingFile(context, file) }
        }
        stagedRes.onSuccess { staged ->
            workingSource = staged
            OfficeDocumentEngine.loadPptSlides(staged.workingFile.absolutePath)
                .onSuccess { slides = it; errorText = null }
                .onFailure { errorText = it.message }
        }.onFailure {
            errorText = it.message ?: "Cannot open presentation"
        }
        loading = false
    }

    if (errorText != null) {
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = errorText.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(16.dp))
                BouncyButton(
                    onClick = onOpenExternal,
                    leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    text = "Open in External Slides App"
                )
            }
        }
    } else if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Loading slides…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else if (slides.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Presentation has no text slides.")
        }
    } else {
        val pagerState = rememberPagerState(pageCount = { slides.size })
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Slide ${pagerState.currentPage + 1} of ${slides.size}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                pageSpacing = 12.dp
            ) { idx ->
                val slide = slides[idx]
                var titleEdit by remember(idx, slide.title) { mutableStateOf(slide.title) }
                var bodyEdit by remember(idx, slide.bodyLines) {
                    mutableStateOf(slide.bodyLines.joinToString("\n"))
                }
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = titleEdit,
                            onValueChange = { titleEdit = it },
                            label = { Text("Slide Title") },
                            textStyle = MaterialTheme.typography.titleLarge,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = bodyEdit,
                            onValueChange = { bodyEdit = it },
                            label = { Text("Slide Content") },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                        )
                        BouncyButton(
                            onClick = {
                                val src = workingSource ?: return@BouncyButton
                                scope.launch {
                                    OfficeDocumentEngine.updatePptSlideText(
                                        filePath = src.workingFile.absolutePath,
                                        slideIndex = idx,
                                        newTitle = titleEdit,
                                        newBodyText = bodyEdit
                                    ).mapCatching {
                                        withContext(Dispatchers.IO) {
                                            commitOfficeWorkingFile(context, src, "Saved slide ${idx + 1}")
                                        }
                                    }.onSuccess { msg ->
                                        onStatusMessage(msg)
                                    }.onFailure {
                                        onStatusMessage("Save failed: ${it.message}")
                                    }
                                }
                            },
                            leadingIcon = Icons.Rounded.Save,
                            text = "Save Slide ${idx + 1}",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

/**
 * Excel (.xlsx / .csv) tabular viewer with frozen top header row and clickable column sorting.
 */
@Composable
fun SpreadsheetGridViewer(
    file: FileItem,
    onOpenExternal: () -> Unit
) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current
    var data by remember(file.path, file.contentUri) { mutableStateOf<SpreadsheetData?>(null) }
    var errorText by remember(file.path, file.contentUri) { mutableStateOf<String?>(null) }
    var sortCol by remember { mutableIntStateOf(-1) }
    var sortAsc by remember { mutableStateOf(true) }

    LaunchedEffect(file.path, file.contentUri) {
        var staged: StagedOfficeFile? = null
        try {
            staged = withContext(Dispatchers.IO) { resolveOfficeWorkingFile(context, file) }
            OfficeDocumentEngine.loadSpreadsheet(staged.workingFile.absolutePath)
                .onSuccess { data = it; errorText = null }
                .onFailure { errorText = it.message }
        } catch (t: Throwable) {
            errorText = t.message ?: "Cannot open spreadsheet"
        } finally {
            staged?.cleanupIfStaged()
        }
    }

    if (errorText != null) {
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = errorText.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(16.dp))
                BouncyButton(
                    onClick = onOpenExternal,
                    leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    text = "Open in External Sheets App"
                )
            }
        }
    } else {
        val sheet = data
        if (sheet == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading spreadsheet…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val sortedRows = remember(sheet, sortCol, sortAsc) {
                if (sortCol < 0) sheet.rows else {
                    val cmp = compareBy<List<String>, String>(String.CASE_INSENSITIVE_ORDER) {
                        it.getOrElse(sortCol) { "" }
                    }
                    if (sortAsc) sheet.rows.sortedWith(cmp) else sheet.rows.sortedWith(cmp.reversed())
                }
            }
            val hScroll = rememberScrollState()
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(hScroll)
                ) {
                    // Frozen top header row
                    Row(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(vertical = 10.dp, horizontal = 8.dp)
                    ) {
                        sheet.headers.forEachIndexed { colIdx, title ->
                            val marker = if (sortCol == colIdx) (if (sortAsc) " ▲" else " ▼") else ""
                            Text(
                                text = (title.ifBlank { "Col ${colIdx + 1}" }) + marker,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .width(128.dp)
                                    .bouncyClick {
                                        if (sortCol == colIdx) sortAsc = !sortAsc else {
                                            sortCol = colIdx
                                            sortAsc = true
                                        }
                                    }
                                    .padding(horizontal = 6.dp)
                            )
                        }
                    }

                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(sortedRows) { rowIdx, row ->
                            Row(
                                modifier = Modifier
                                    .background(
                                        if (rowIdx % 2 == 0) MaterialTheme.colorScheme.surfaceContainerLow
                                        else MaterialTheme.colorScheme.surfaceContainer
                                    )
                                    .padding(vertical = 10.dp, horizontal = 8.dp)
                            ) {
                                sheet.headers.indices.forEach { colIdx ->
                                    Text(
                                        text = row.getOrElse(colIdx) { "" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .width(128.dp)
                                            .padding(horizontal = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Syntax-highlighted Code, Markdown & Plain Text viewer.
 */
@Composable
fun SyntaxCodeViewer(
    text: String,
    fileName: String,
    isTruncated: Boolean,
    onCopied: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val corner = LocalExpressiveCornerRadius.current
    val kwColor = MaterialTheme.colorScheme.primary
    val strColor = Color(0xFF43A047)
    val cmtColor = MaterialTheme.colorScheme.onSurfaceVariant

    val highlighted = remember(text, kwColor, cmtColor) {
        buildAnnotatedString {
            append(text)
            val keywords = Regex("\\b(fun|val|var|class|object|interface|if|else|when|for|while|return|import|package|suspend|data|sealed|enum|true|false|null|def|const|let|function)\\b")
            keywords.findAll(text).forEach { m ->
                addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
            }
            Regex("\"[^\"\\n]*\"").findAll(text).forEach { m ->
                addStyle(SpanStyle(color = strColor), m.range.first, m.range.last + 1)
            }
            Regex("(//|#).*").findAll(text).forEach { m ->
                addStyle(SpanStyle(color = cmtColor), m.range.first, m.range.last + 1)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isTruncated) "$fileName • First 256 KB" else "${text.lines().size} lines",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            BouncyButton(
                onClick = {
                    clipboard.setText(AnnotatedString(text))
                    onCopied()
                },
                leadingIcon = Icons.Rounded.ContentCopy,
                text = "Copy",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Text(
                text = if (text.isEmpty()) AnnotatedString("(Empty file)") else highlighted,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            )
        }
    }
}

/**
 * .ttf / .otf Font Previewer.
 */
@Composable
fun FontFilePreviewer(file: FileItem) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current
    var customFamily by remember(file.path, file.contentUri) { mutableStateOf<FontFamily?>(null) }

    LaunchedEffect(file.path, file.contentUri) {
        customFamily = withContext(Dispatchers.IO) {
            var staged: StagedOfficeFile? = null
            try {
                staged = resolveOfficeWorkingFile(context, file)
                FontFamily(Typeface.createFromFile(staged.workingFile))
            } catch (_: Throwable) {
                null
            } finally {
                staged?.cleanupIfStaged()
            }
        }
    }
    var sampleText by remember { mutableStateOf("The quick brown fox jumps over the lazy dog 0123456789") }

    Surface(
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = sampleText,
                onValueChange = { sampleText = it },
                label = { Text("Preview text") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            val fam = customFamily ?: FontFamily.Default
            Text(text = "Display 32sp", style = MaterialTheme.typography.labelMedium)
            Text(text = sampleText, fontSize = 32.sp, lineHeight = 38.sp, fontFamily = fam)
            Text(text = "Title 22sp", style = MaterialTheme.typography.labelMedium)
            Text(text = sampleText, fontSize = 22.sp, lineHeight = 28.sp, fontFamily = fam)
            Text(text = "Body 15sp", style = MaterialTheme.typography.labelMedium)
            Text(text = sampleText, fontSize = 15.sp, lineHeight = 22.sp, fontFamily = fam)
        }
    }
}

/**
 * Virtual archive browser for .zip, .tar, .tar.gz, .gz, .7z via commons-compress.
 */
@Composable
fun ArchiveBrowserViewer(
    file: FileItem,
    entries: List<ArchiveEntryInfo>,
    onExtractHere: () -> Unit
) {
    val corner = LocalExpressiveCornerRadius.current
    Column(modifier = Modifier.fillMaxSize()) {
        BouncyButton(
            onClick = onExtractHere,
            leadingIcon = Icons.Rounded.FolderZip,
            text = "Extract ${entries.size} Entries Here",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(entries, key = { idx, it -> "arch_${idx}_${it.name}" }) { _, entry ->
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (entry.isDirectory) "Dir" else entry.sizeLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private data class StagedOfficeFile(
    val workingFile: File,
    val isStaged: Boolean,
    val sourceUri: Uri?,
    val displayName: String,
    val stagingDir: File? = null
) {
    fun cleanupIfStaged() {
        if (isStaged) {
            runCatching { workingFile.delete() }
            stagingDir?.let { runCatching { it.delete() } }
        }
    }
}

private fun resolveOfficeWorkingFile(context: Context, file: FileItem): StagedOfficeFile {
    if (!file.path.startsWith("content://")) {
        val physical = File(file.path)
        if (physical.exists() && physical.canRead()) {
            return StagedOfficeFile(
                workingFile = physical,
                isStaged = false,
                sourceUri = file.contentUri?.let { Uri.parse(it) },
                displayName = file.name.ifBlank { physical.name }
            )
        }
    }
    val uri = if (file.path.startsWith("content://")) {
        Uri.parse(file.path)
    } else {
        file.contentUri?.let { Uri.parse(it) }
            ?: throw IllegalStateException("File cannot be accessed: ${file.name}")
    }
    val rootStaging = File(context.cacheDir, "office_staging").apply { mkdirs() }
    val subDir = File(rootStaging, "doc_${System.nanoTime()}").apply { mkdirs() }
    val safeName = file.name.ifBlank {
        "document.${file.extension.ifBlank { "tmp" }}"
    }.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val stagedFile = File(subDir, safeName)
    var success = false
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            AtomicFileOperations.atomicWrite(stagedFile) { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Cannot open content stream for ${file.name}")
        success = true
    } finally {
        if (!success) {
            runCatching { stagedFile.delete() }
            runCatching { subDir.delete() }
        }
    }
    return StagedOfficeFile(
        workingFile = stagedFile,
        isStaged = true,
        sourceUri = uri,
        displayName = safeName,
        stagingDir = subDir
    )
}

private fun commitOfficeWorkingFile(
    context: Context,
    source: StagedOfficeFile,
    defaultSuccessMessage: String
): String {
    if (!source.isStaged) {
        MediaScannerConnection.scanFile(context, arrayOf(source.workingFile.absolutePath), null, null)
        return defaultSuccessMessage
    }
    val uri = source.sourceUri
    if (uri != null) {
        val wroteBack = runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Read-only content URI")
            out.use { os ->
                source.workingFile.inputStream().use { ins -> ins.copyTo(os) }
                os.flush()
            }
            true
        }.getOrDefault(false)
        if (wroteBack) return defaultSuccessMessage
    }

    val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    val outDir = File(docsDir, "AeroFiles").apply { mkdirs() }
    val base = source.displayName.substringBeforeLast('.').ifBlank { "document" }
    val ext = source.displayName.substringAfterLast('.', "docx")
    val outCopy = File(outDir, "${base}_edited_${System.currentTimeMillis() % 100000}.$ext")
    AtomicFileOperations.atomicCopy(source.workingFile, outCopy)
    MediaScannerConnection.scanFile(context, arrayOf(outCopy.absolutePath), null, null)
    return "Read-only URI — saved copy to Documents/AeroFiles/${outCopy.name}"
}
