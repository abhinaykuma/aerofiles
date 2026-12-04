package com.expressive.files.ui.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileItem
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class PdfToolMode(val label: String) {
    PAN_ZOOM("Zoom"),
    INK("Ink"),
    HIGHLIGHT("Highlight"),
    NOTE("Note")
}

private data class PdfInkStroke(
    val points: List<Offset>,
    val color: Color,
    val isHighlight: Boolean
)

private data class PdfStickyNote(
    val normalizedPos: Offset,
    val text: String
)

/**
 * Full-featured Compose PDF Reader & Annotator using Android PdfRenderer + pdfbox-android:
 * - Pinch-to-zoom & pan
 * - Page thumbnail strip
 * - In-PDF text search highlight
 * - Freehand ink, highlight, sticky notes, signature pad
 * - Page deletion & reordering + Save back to PDF
 */
@Composable
fun PdfViewerAndAnnotator(
    file: FileItem,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val corner = LocalExpressiveCornerRadius.current

    var reloadVersion by remember(file.path) { mutableIntStateOf(0) }
    var currentPageIdx by remember(file.path) { mutableIntStateOf(0) }
    var pageCount by remember(file.path) { mutableIntStateOf(0) }
    var pageBitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
    var thumbnails by remember(file.path) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var errorMsg by remember(file.path) { mutableStateOf<String?>(null) }

    var toolMode by remember { mutableStateOf(PdfToolMode.PAN_ZOOM) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var matchingPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var pendingNotePos by remember { mutableStateOf<Offset?>(null) }

    // Per-page annotations
    val inkStrokesByPage = remember(file.path) { mutableStateMapOf<Int, MutableList<PdfInkStroke>>() }
    val notesByPage = remember(file.path) { mutableStateMapOf<Int, MutableList<PdfStickyNote>>() }
    val activeStrokePoints = remember { mutableStateListOf<Offset>() }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val rendererLock = remember(file.path, reloadVersion) { Any() }
    val rendererClosed = remember(file.path, reloadVersion) { AtomicBoolean(false) }

    val rendererPair = remember(file.path, reloadVersion) {
        runCatching {
            val physical = File(file.path)
            val pfd = if (physical.exists() && physical.canRead()) {
                ParcelFileDescriptor.open(physical, ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                val uri = file.contentUri?.let { Uri.parse(it) }
                    ?: throw IllegalStateException("PDF inaccessible")
                context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Cannot open PDF descriptor")
            }
            val renderer = PdfRenderer(pfd)
            pageCount = renderer.pageCount
            if (currentPageIdx >= pageCount) currentPageIdx = (pageCount - 1).coerceAtLeast(0)
            pfd to renderer
        }.onFailure {
            errorMsg = "Cannot open PDF: ${it.message}"
        }.getOrNull()
    }

    DisposableEffect(file.path, reloadVersion) {
        onDispose {
            rendererClosed.set(true)
            synchronized(rendererLock) {
                runCatching {
                    rendererPair?.second?.close()
                    rendererPair?.first?.close()
                }
            }
        }
    }

    // Load thumbnails once per PDF reload
    LaunchedEffect(rendererPair) {
        val renderer = rendererPair?.second ?: return@LaunchedEffect
        thumbnails = withContext(Dispatchers.IO) {
            val thumbs = mutableListOf<Bitmap>()
            val count = renderer.pageCount.coerceAtMost(30)
            for (i in 0 until count) {
                if (rendererClosed.get()) break
                synchronized(rendererLock) {
                    if (rendererClosed.get()) return@synchronized
                    runCatching {
                        renderer.openPage(i).use { page ->
                            val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            thumbs += bmp
                        }
                    }
                }
            }
            thumbs
        }
    }

    // Render active page cleanly with thread-safe lock & OOM fallback
    LaunchedEffect(currentPageIdx, rendererPair) {
        val renderer = rendererPair?.second ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect
        pageBitmap = withContext(Dispatchers.IO) {
            synchronized(rendererLock) {
                if (rendererClosed.get()) return@synchronized null
                try {
                    renderer.openPage(currentPageIdx.coerceIn(0, pageCount - 1)).use { page ->
                        val targetW = (page.width * 2).coerceAtMost(1800).coerceAtLeast(1)
                        val targetH = (page.height * 2).coerceAtMost(2600).coerceAtLeast(1)
                        val bmp = try {
                            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        } catch (_: OutOfMemoryError) {
                            Bitmap.createBitmap(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1), Bitmap.Config.RGB_565)
                        }
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    // In-PDF search with PDFBox
    LaunchedEffect(searchText, file.path) {
        val needle = searchText.trim().lowercase()
        if (needle.length < 2) {
            matchingPages = emptySet()
            return@LaunchedEffect
        }
        matchingPages = withContext(Dispatchers.IO) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                val hits = mutableSetOf<Int>()
                PDDocument.load(File(file.path)).use { doc ->
                    val stripper = PDFTextStripper()
                    for (p in 1..doc.numberOfPages) {
                        stripper.startPage = p
                        stripper.endPage = p
                        if (stripper.getText(doc).lowercase().contains(needle)) {
                            hits += (p - 1)
                        }
                    }
                }
                hits
            }.getOrDefault(emptySet())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Annotation & Search toolbar
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            item {
                BouncyIconButton(
                    onClick = { showSearchBar = !showSearchBar },
                    icon = Icons.Rounded.Search,
                    contentDescription = "Search inside PDF",
                    active = showSearchBar,
                    size = 40.dp
                )
            }
            item {
                BouncyFilterChip(
                    selected = toolMode == PdfToolMode.PAN_ZOOM,
                    onClick = { toolMode = PdfToolMode.PAN_ZOOM },
                    label = "Zoom",
                    leadingIcon = Icons.Rounded.PanTool
                )
            }
            item {
                BouncyFilterChip(
                    selected = toolMode == PdfToolMode.INK,
                    onClick = { toolMode = PdfToolMode.INK },
                    label = "Ink",
                    leadingIcon = Icons.Rounded.Draw
                )
            }
            item {
                BouncyFilterChip(
                    selected = toolMode == PdfToolMode.HIGHLIGHT,
                    onClick = { toolMode = PdfToolMode.HIGHLIGHT },
                    label = "Highlight",
                    leadingIcon = Icons.Rounded.Highlight
                )
            }
            item {
                BouncyFilterChip(
                    selected = toolMode == PdfToolMode.NOTE,
                    onClick = { toolMode = PdfToolMode.NOTE },
                    label = "Note",
                    leadingIcon = Icons.Rounded.EditNote
                )
            }
            item {
                BouncyIconButton(
                    onClick = { showSignatureDialog = true },
                    icon = Icons.Rounded.BorderColor,
                    contentDescription = "Add signature",
                    size = 40.dp
                )
            }
            if (pageCount > 1) {
                item {
                    BouncyIconButton(
                        onClick = {
                            if (currentPageIdx > 0) {
                                scope.launch {
                                    reorderPdfPage(file.path, currentPageIdx, currentPageIdx - 1)
                                        .onSuccess {
                                            currentPageIdx--
                                            reloadVersion++
                                            onStatusMessage("Moved page up")
                                        }
                                        .onFailure { onStatusMessage("Reorder failed: ${it.message}") }
                                }
                            }
                        },
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move page up",
                        size = 40.dp
                    )
                }
                item {
                    BouncyIconButton(
                        onClick = {
                            if (currentPageIdx < pageCount - 1) {
                                scope.launch {
                                    reorderPdfPage(file.path, currentPageIdx, currentPageIdx + 1)
                                        .onSuccess {
                                            currentPageIdx++
                                            reloadVersion++
                                            onStatusMessage("Moved page down")
                                        }
                                        .onFailure { onStatusMessage("Reorder failed: ${it.message}") }
                                }
                            }
                        },
                        icon = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move page down",
                        size = 40.dp
                    )
                }
                item {
                    BouncyIconButton(
                        onClick = {
                            scope.launch {
                                deletePdfPage(file.path, currentPageIdx)
                                    .onSuccess {
                                        reloadVersion++
                                        onStatusMessage("Deleted page ${currentPageIdx + 1}")
                                    }
                                    .onFailure { onStatusMessage("Delete page failed: ${it.message}") }
                            }
                        },
                        icon = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete page",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        size = 40.dp
                    )
                }
            }
            item {
                BouncyIconButton(
                    onClick = {
                        scope.launch {
                            savePdfAnnotations(
                                context = context,
                                pdfPath = file.path,
                                strokesByPage = inkStrokesByPage,
                                notesByPage = notesByPage
                            ).onSuccess {
                                inkStrokesByPage.clear()
                                notesByPage.clear()
                                reloadVersion++
                                onStatusMessage("Saved annotations into PDF")
                            }.onFailure {
                                onStatusMessage("Save failed: ${it.message}")
                            }
                        }
                    },
                    icon = Icons.Rounded.Save,
                    contentDescription = "Save annotations",
                    active = inkStrokesByPage.isNotEmpty() || notesByPage.isNotEmpty(),
                    size = 40.dp
                )
            }
        }

        AnimatedVisibility(
            visible = showSearchBar,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    label = {
                        Text(
                            if (matchingPages.isEmpty()) "Find text in PDF"
                            else "Found on ${matchingPages.size} page(s): ${matchingPages.joinToString { (it + 1).toString() }}"
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Main PDF Page Canvas
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(corner))
        ) {
            val bmp = pageBitmap
            when {
                errorMsg != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error)
                }
                bmp != null -> {
                    val pageStrokes = inkStrokesByPage[currentPageIdx] ?: emptyList()
                    val pageNotes = notesByPage[currentPageIdx] ?: emptyList()
                    val isMatchedPage = currentPageIdx in matchingPages

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (toolMode == PdfToolMode.PAN_ZOOM) {
                                    Modifier.pointerInput(Unit) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val next = (zoomScale * zoom).coerceIn(1f, 4f)
                                            zoomScale = next
                                            panOffset = if (next > 1f) panOffset + pan else Offset.Zero
                                        }
                                    }
                                } else {
                                    Modifier.pointerInput(toolMode, currentPageIdx) {
                                        detectDragGestures(
                                            onDragStart = { start ->
                                                if (toolMode == PdfToolMode.NOTE) {
                                                    pendingNotePos = Offset(
                                                        (start.x / size.width).coerceIn(0.05f, 0.9f),
                                                        (start.y / size.height).coerceIn(0.05f, 0.9f)
                                                    )
                                                } else {
                                                    activeStrokePoints.clear()
                                                    activeStrokePoints += Offset(
                                                        start.x / size.width,
                                                        start.y / size.height
                                                    )
                                                }
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                if (toolMode != PdfToolMode.NOTE) {
                                                    activeStrokePoints += Offset(
                                                        (change.position.x / size.width).coerceIn(0f, 1f),
                                                        (change.position.y / size.height).coerceIn(0f, 1f)
                                                    )
                                                }
                                            },
                                            onDragEnd = {
                                                if (toolMode != PdfToolMode.NOTE && activeStrokePoints.size > 1) {
                                                    val list = inkStrokesByPage.getOrPut(currentPageIdx) { mutableListOf() }
                                                    list += PdfInkStroke(
                                                        points = activeStrokePoints.toList(),
                                                        color = if (toolMode == PdfToolMode.HIGHLIGHT) {
                                                            Color(0x66FFEB3B)
                                                        } else {
                                                            Color(0xFF1E88E5)
                                                        },
                                                        isHighlight = toolMode == PdfToolMode.HIGHLIGHT
                                                    )
                                                    activeStrokePoints.clear()
                                                }
                                            }
                                        )
                                    }
                                }
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "PDF Page ${currentPageIdx + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                if (isMatchedPage) {
                                    drawRect(
                                        color = Color(0x33FFEB3B),
                                        topLeft = Offset(12f, 12f),
                                        size = Size(size.width - 24f, size.height - 24f),
                                        style = Stroke(width = 8f)
                                    )
                                }
                                pageStrokes.forEach { stroke ->
                                    if (stroke.points.size > 1) {
                                        val path = Path().apply {
                                            moveTo(stroke.points.first().x * size.width, stroke.points.first().y * size.height)
                                            stroke.points.drop(1).forEach { pt ->
                                                lineTo(pt.x * size.width, pt.y * size.height)
                                            }
                                        }
                                        drawPath(
                                            path = path,
                                            color = stroke.color,
                                            style = Stroke(
                                                width = if (stroke.isHighlight) 28f else 7f,
                                                cap = StrokeCap.Round
                                            )
                                        )
                                    }
                                }
                                if (activeStrokePoints.size > 1) {
                                    val path = Path().apply {
                                        moveTo(activeStrokePoints.first().x * size.width, activeStrokePoints.first().y * size.height)
                                        activeStrokePoints.drop(1).forEach { pt ->
                                            lineTo(pt.x * size.width, pt.y * size.height)
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = if (toolMode == PdfToolMode.HIGHLIGHT) Color(0x66FFEB3B) else Color(0xFF1E88E5),
                                        style = Stroke(
                                            width = if (toolMode == PdfToolMode.HIGHLIGHT) 28f else 7f,
                                            cap = StrokeCap.Round
                                        )
                                    )
                                }
                            }

                            pageNotes.forEach { note ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFFFFF59D),
                                    contentColor = Color(0xFF212121),
                                    shadowElevation = 4.dp,
                                    modifier = Modifier
                                        .padding(
                                            start = (note.normalizedPos.x * 240).dp,
                                            top = (note.normalizedPos.y * 360).dp
                                        )
                                ) {
                                    Text(
                                        text = note.text,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Rendering PDF…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Page thumbnails strip + Pager footer
        if (thumbnails.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                itemsIndexed(thumbnails) { idx, thumb ->
                    val selected = idx == currentPageIdx
                    val highlighted = idx in matchingPages
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .then(
                                if (selected) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                } else if (highlighted) {
                                    Modifier.border(2.dp, Color(0xFFFBC02D), RoundedCornerShape(12.dp))
                                } else Modifier
                            )
                            .bouncyClick(pressedScale = 0.90f) { currentPageIdx = idx }
                    ) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = "Thumb ${idx + 1}",
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        }

        if (pageCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BouncyIconButton(
                        onClick = { if (currentPageIdx > 0) currentPageIdx-- },
                        icon = Icons.Rounded.ChevronLeft,
                        contentDescription = "Previous page",
                        size = 38.dp
                    )
                    Text(
                        text = "Page ${currentPageIdx + 1} of $pageCount",
                        style = MaterialTheme.typography.titleSmall
                    )
                    BouncyIconButton(
                        onClick = { if (currentPageIdx < pageCount - 1) currentPageIdx++ },
                        icon = Icons.Rounded.ChevronRight,
                        contentDescription = "Next page",
                        size = 38.dp
                    )
                }
            }
        }
    }

    // Sticky note input dialog
    pendingNotePos?.let { pos ->
        var noteText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingNotePos = null },
            title = { Text("Add Sticky Note") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note") },
                    singleLine = false
                )
            },
            confirmButton = {
                BouncyButton(
                    onClick = {
                        if (noteText.isNotBlank()) {
                            notesByPage.getOrPut(currentPageIdx) { mutableListOf() } +=
                                PdfStickyNote(pos, noteText.trim())
                        }
                        pendingNotePos = null
                    },
                    text = "Add"
                )
            },
            dismissButton = {
                BouncyButton(
                    onClick = { pendingNotePos = null },
                    text = "Cancel",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }
        )
    }

    // Signature pad dialog
    if (showSignatureDialog) {
        val sigPoints = remember { mutableStateListOf<Offset>() }
        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            title = { Text("Draw Signature") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    sigPoints += Offset(
                                        (start.x / size.width).coerceIn(0f, 1f),
                                        (start.y / size.height).coerceIn(0f, 1f)
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    sigPoints += Offset(
                                        (change.position.x / size.width).coerceIn(0f, 1f),
                                        (change.position.y / size.height).coerceIn(0f, 1f)
                                    )
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (sigPoints.size > 1) {
                            val path = Path().apply {
                                moveTo(sigPoints.first().x * size.width, sigPoints.first().y * size.height)
                                sigPoints.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                            }
                            drawPath(path, color = Color(0xFF111111), style = Stroke(width = 6f, cap = StrokeCap.Round))
                        }
                    }
                }
            },
            confirmButton = {
                BouncyButton(
                    onClick = {
                        if (sigPoints.size > 1) {
                            val scaled = sigPoints.map { pt ->
                                Offset(0.58f + pt.x * 0.34f, 0.78f + pt.y * 0.14f)
                            }
                            inkStrokesByPage.getOrPut(currentPageIdx) { mutableListOf() } +=
                                PdfInkStroke(scaled, Color(0xFF111111), isHighlight = false)
                        }
                        showSignatureDialog = false
                    },
                    text = "Place Signature"
                )
            },
            dismissButton = {
                BouncyButton(
                    onClick = { showSignatureDialog = false },
                    text = "Cancel",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }
        )
    }
}

private suspend fun savePdfAnnotations(
    context: android.content.Context,
    pdfPath: String,
    strokesByPage: Map<Int, List<PdfInkStroke>>,
    notesByPage: Map<Int, List<PdfStickyNote>>
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        val file = File(pdfPath)
        PDDocument.load(file).use { doc ->
            val allPages = (strokesByPage.keys + notesByPage.keys).toSet()
            for (pageIdx in allPages) {
                val page = doc.pages.get(pageIdx) ?: continue
                val mediaBox = page.mediaBox
                val pw = mediaBox.width
                val ph = mediaBox.height
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    strokesByPage[pageIdx].orEmpty().forEach { stroke ->
                        if (stroke.points.size > 1) {
                            if (stroke.isHighlight) {
                                cs.setStrokingColor(255, 235, 59)
                                cs.setLineWidth(14f)
                            } else {
                                cs.setStrokingColor(30, 136, 229)
                                cs.setLineWidth(2.5f)
                            }
                            val first = stroke.points.first()
                            cs.moveTo(first.x * pw, ph - first.y * ph)
                            stroke.points.drop(1).forEach { pt ->
                                cs.lineTo(pt.x * pw, ph - pt.y * ph)
                            }
                            cs.stroke()
                        }
                    }
                    notesByPage[pageIdx].orEmpty().forEach { note ->
                        cs.setNonStrokingColor(255, 245, 157)
                        val x = note.normalizedPos.x * pw
                        val y = ph - note.normalizedPos.y * ph
                        cs.addRect(x, y - 22f, 140f, 24f)
                        cs.fill()
                    }
                }
            }
            doc.save(file)
        }
    }
}

private suspend fun deletePdfPage(pdfPath: String, pageIdx: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val file = File(pdfPath)
            PDDocument.load(file).use { doc ->
                if (doc.numberOfPages <= 1) throw IllegalStateException("Cannot delete the only page")
                doc.removePage(pageIdx)
                doc.save(file)
            }
        }
    }

private suspend fun reorderPdfPage(pdfPath: String, fromIdx: Int, toIdx: Int): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val file = File(pdfPath)
            PDDocument.load(file).use { doc ->
                val count = doc.numberOfPages
                if (fromIdx !in 0 until count || toIdx !in 0 until count) return@use
                val pages = (0 until count).map { doc.getPage(it) }.toMutableList()
                val moved = pages.removeAt(fromIdx)
                pages.add(toIdx, moved)
                val newDoc = PDDocument()
                pages.forEach { newDoc.addPage(it) }
                newDoc.save(file)
                newDoc.close()
            }
        }
    }
