package com.expressive.files.ui.components

import androidx.core.net.toUri
import android.content.Context
import android.graphics.Typeface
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.ArchiveEntryInfo
import com.expressive.files.data.FileItem
import com.expressive.files.data.OfficeDocumentEngine
import com.expressive.files.data.SpreadsheetData
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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
    var data by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<SpreadsheetData?>(null) }
    var errorText by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<String?>(null) }
    var selectedSheetIdx by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<Int?>(null) }
    var sortCol by remember { mutableIntStateOf(-1) }
    var sortAsc by remember { mutableStateOf(true) }

    LaunchedEffect(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes, selectedSheetIdx) {
        var staged: StagedOfficeFile? = null
        try {
            staged = withContext(Dispatchers.IO) { resolveOfficeWorkingFile(context, file) }
            OfficeDocumentEngine.loadSpreadsheet(staged.workingFile.absolutePath, selectedSheetIdx)
                .onSuccess { data = it; errorText = null }
                .onFailure { errorText = it.message }
        } catch (ce: CancellationException) {
            throw ce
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
                if (!file.isEncrypted) BouncyButton(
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
            Column(modifier = Modifier.fillMaxSize()) {
                if (sheet.usedCachedFormulaFallback) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Text(
                            text = "Large spreadsheet: showing cached formula values",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                if (sheet.sheetNames.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        itemsIndexed(
                            items = sheet.sheetNames,
                            key = { idx, name -> "sheet_${idx}_$name" },
                            contentType = { _, _ -> "sheet_tab" }
                        ) { idx, name ->
                            BouncyFilterChip(
                                selected = idx == sheet.activeSheetIndex,
                                onClick = {
                                    sortCol = -1
                                    selectedSheetIdx = idx
                                },
                                label = name
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.weight(1f).fillMaxWidth()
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
                        itemsIndexed(
                            items = sortedRows,
                            key = { rowIdx, _ -> "xls_r_$rowIdx" },
                            contentType = { _, _ -> "xls_row" }
                        ) { rowIdx, row ->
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

    val highlighted by androidx.compose.runtime.produceState(AnnotatedString(text), text, kwColor, cmtColor) {
        value = AnnotatedString(text)
        if (text.length > 256 * 1024) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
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
    }


    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isTruncated) "$fileName • Truncated preview (15 MB RAM cap)" else "${text.lines().size} lines",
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
    var customFamily by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<FontFamily?>(null) }

    LaunchedEffect(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) {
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
            itemsIndexed(
                items = entries,
                key = { idx, it -> "arch_${idx}_${it.name}" },
                contentType = { _, it -> if (it.isDirectory) "arch_dir" else "arch_file" }
            ) { _, entry ->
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
                isStaged = false
            )
        }
    }
    val uri = if (file.path.startsWith("content://")) {
        file.path.toUri()
    } else {
        file.contentUri?.let { it.toUri() }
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
        stagingDir = subDir
    )
}
