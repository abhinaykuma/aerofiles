package com.expressive.files.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.TextFields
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.FileItem
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalDensity
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private enum class PdfToolMode(val label: String) {
    PAN_ZOOM("Zoom"),
    INK("Ink"),
    HIGHLIGHT("Highlight"),
    NOTE("Note"),
    TEXT("Text")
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

private data class PdfTextAnnotation(
    val normalizedPos: Offset,
    val text: String,
    val color: Color,
    val fontSizePt: Float = 14f
)

private data class FittedPageBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

private data class ResolvedPdfSource(
    val workingFile: File,
    val isStaged: Boolean,
    val deleteOnDispose: Boolean,
    val sourceUri: Uri?,
    val displayName: String,
    val encryptedTarget: File? = null
)

private class PdfRendererSession(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
    val lock: Any = Any(),
    val closed: AtomicBoolean = AtomicBoolean(false)
) {
    fun closeQuietly() {
        if (closed.compareAndSet(false, true)) {
            synchronized(lock) {
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
    }
}

private val PDF_INK_PALETTE = listOf(
    Color(0xFF111111),
    Color(0xFF1E88E5),
    Color(0xFFE53935),
    Color(0xFF43A047),
    Color(0xFF8E24AA)
)

/**
 * Full-featured Compose PDF Reader & Annotator using Android PdfRenderer + pdfbox-android:
 * - Pinch-to-zoom & pan
 * - Page thumbnail strip
 * - In-PDF text search highlight
 * - Freehand ink, highlight, sticky notes, Add Text, signature pad (with preserved ink color)
 * - Page deletion & reordering + atomic save back to filesystem or content:// URI
 */
@Composable
fun PdfViewerAndAnnotator(
    file: FileItem,
    onStatusMessage: (String) -> Unit,
    onRefreshAfterEdit: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val corner = LocalExpressiveCornerRadius.current

    var reloadVersion by remember(file.path, file.contentUri) { mutableIntStateOf(0) }
    var currentPageIdx by remember(file.path, file.contentUri) { mutableIntStateOf(0) }
    var pageCount by remember(file.path, file.contentUri) { mutableIntStateOf(0) }
    var pageBitmap by remember(file.path, file.contentUri) { mutableStateOf<Bitmap?>(null) }
    var thumbnails by remember(file.path, file.contentUri) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var errorMsg by remember(file.path, file.contentUri) { mutableStateOf<String?>(null) }

    var resolvedSource by remember(file.path, file.contentUri) { mutableStateOf<ResolvedPdfSource?>(null) }
    var activeSession by remember(file.path, file.contentUri) { mutableStateOf<PdfRendererSession?>(null) }
    var isMutating by remember(file.path, file.contentUri) { mutableStateOf(false) }

    var toolMode by remember { mutableStateOf(PdfToolMode.PAN_ZOOM) }
    var selectedInkColor by remember { mutableStateOf(Color(0xFF1E88E5)) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var matchingPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var pendingNotePos by remember { mutableStateOf<Offset?>(null) }
    var pendingTextPos by remember { mutableStateOf<Offset?>(null) }

    // Per-page annotations
    val inkStrokesByPage = remember(file.path, file.contentUri) { mutableStateMapOf<Int, MutableList<PdfInkStroke>>() }
    val notesByPage = remember(file.path, file.contentUri) { mutableStateMapOf<Int, MutableList<PdfStickyNote>>() }
    val textAnnotationsByPage = remember(file.path, file.contentUri) { mutableStateMapOf<Int, MutableList<PdfTextAnnotation>>() }
    val activeStrokePoints = remember { mutableStateListOf<Offset>() }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var pageCanvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Stage content:// URIs or resolve physical file off the main thread
    LaunchedEffect(file.path, file.contentUri) {
        errorMsg = null
        resolvedSource = null
        val res = withContext(Dispatchers.IO) {
            runCatching { resolvePdfSource(context, file) }
        }
        res.onSuccess { src ->
            resolvedSource = src
        }.onFailure { err ->
            errorMsg = "Cannot open PDF: ${err.message ?: "Inaccessible file"}"
        }
    }

    // Open / reload PdfRenderer safely on Dispatchers.IO
    LaunchedEffect(resolvedSource, reloadVersion) {
        val src = resolvedSource ?: return@LaunchedEffect
        val prev = activeSession
        activeSession = null
        if (prev != null) {
            withContext(Dispatchers.IO) { prev.closeQuietly() }
        }

        val openRes = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(src.workingFile, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    val renderer = PdfRenderer(pfd)
                    PdfRendererSession(pfd = pfd, renderer = renderer)
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }
        }
        openRes.onSuccess { session ->
            if (!isActive) {
                withContext(Dispatchers.IO) { session.closeQuietly() }
                return@onSuccess
            }
            activeSession = session
            pageCount = session.renderer.pageCount
            if (currentPageIdx >= pageCount) currentPageIdx = (pageCount - 1).coerceAtLeast(0)
            errorMsg = null
        }.onFailure { err ->
            errorMsg = "Cannot open PDF: ${err.message}"
        }
    }

    // Cleanly close renderer and remove staged viewer cache file on IO thread on dispose
    DisposableEffect(file.path, file.contentUri) {
        onDispose {
            val sessionToClose = activeSession
            activeSession = null
            val staged = resolvedSource
            CoroutineScope(Dispatchers.IO).launch {
                sessionToClose?.closeQuietly()
                if (staged != null && staged.deleteOnDispose) {
                    runCatching { staged.workingFile.delete() }
                }
            }
        }
    }

    // Recycle previous page bitmap once Compose has swapped it out or disposed
    pageBitmap?.let { bmp ->
        DisposableEffect(bmp) {
            onDispose {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    // Recycle previous thumbnail bitmaps once replaced or disposed
    if (thumbnails.isNotEmpty()) {
        DisposableEffect(thumbnails) {
            val snapshot = thumbnails
            onDispose {
                snapshot.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    // Load thumbnails once per PDF reload on Dispatchers.IO
    LaunchedEffect(activeSession) {
        val session = activeSession ?: return@LaunchedEffect
        val newThumbs = withContext(Dispatchers.IO) {
            val thumbs = mutableListOf<Bitmap>()
            try {
                val count = synchronized(session.lock) {
                    if (session.closed.get()) 0 else session.renderer.pageCount.coerceAtMost(30)
                }
                for (i in 0 until count) {
                    if (!isActive || session.closed.get()) break
                    synchronized(session.lock) {
                        if (session.closed.get()) return@synchronized
                        runCatching {
                            session.renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                thumbs += bmp
                            }
                        }
                    }
                }
                thumbs
            } catch (ce: CancellationException) {
                thumbs.forEach { if (!it.isRecycled) it.recycle() }
                throw ce
            }
        }
        if (isActive && !session.closed.get()) {
            thumbnails = newThumbs
        } else {
            newThumbs.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    // Render active page cleanly with thread-safe lock & OOM fallback
    LaunchedEffect(currentPageIdx, activeSession) {
        val session = activeSession ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            synchronized(session.lock) {
                if (session.closed.get() || !isActive) return@synchronized null
                try {
                    session.renderer.openPage(currentPageIdx.coerceIn(0, pageCount - 1)).use { page ->
                        val targetW = (page.width * 2).coerceAtMost(1800).coerceAtLeast(1)
                        val targetH = (page.height * 2).coerceAtMost(2600).coerceAtLeast(1)
                        val bmp = try {
                            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        } catch (_: OutOfMemoryError) {
                            Bitmap.createBitmap(
                                page.width.coerceAtLeast(1),
                                page.height.coerceAtLeast(1),
                                Bitmap.Config.RGB_565
                            )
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
        if (rendered != null) {
            if (isActive && !session.closed.get()) {
                pageBitmap = rendered
            } else if (!rendered.isRecycled) {
                rendered.recycle()
            }
        }
    }

    // In-PDF search with debounce & PDFBox (uses MemoryUsageSetting.setupTempFileOnly())
    LaunchedEffect(searchText, resolvedSource, reloadVersion) {
        val src = resolvedSource ?: return@LaunchedEffect
        val needle = searchText.trim().lowercase()
        if (needle.length < 2) {
            matchingPages = emptySet()
            return@LaunchedEffect
        }
        delay(250L)
        matchingPages = withContext(Dispatchers.IO) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                val hits = mutableSetOf<Int>()
                PDDocument.load(src.workingFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val stripper = PDFTextStripper()
                    for (p in 1..doc.numberOfPages) {
                        if (!isActive) break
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

    val hasPendingEdits = inkStrokesByPage.isNotEmpty() ||
        notesByPage.isNotEmpty() ||
        textAnnotationsByPage.isNotEmpty()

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
                BouncyFilterChip(
                    selected = toolMode == PdfToolMode.TEXT,
                    onClick = { toolMode = PdfToolMode.TEXT },
                    label = "Text",
                    leadingIcon = Icons.Rounded.TextFields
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
                            val src = resolvedSource ?: return@BouncyIconButton
                            if (currentPageIdx > 0 && !isMutating) {
                                isMutating = true
                                scope.launch {
                                    reorderPdfPage(context, src, currentPageIdx, currentPageIdx - 1)
                                        .onSuccess { msg ->
                                            remapPageAnnotationsAfterSwap(inkStrokesByPage, notesByPage, textAnnotationsByPage, currentPageIdx, currentPageIdx - 1)
                                            currentPageIdx--
                                            reloadVersion++
                                            onRefreshAfterEdit()
                                            onStatusMessage(msg)
                                        }
                                        .onFailure { onStatusMessage("Reorder failed: ${it.message}") }
                                    isMutating = false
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
                            val src = resolvedSource ?: return@BouncyIconButton
                            if (currentPageIdx < pageCount - 1 && !isMutating) {
                                isMutating = true
                                scope.launch {
                                    reorderPdfPage(context, src, currentPageIdx, currentPageIdx + 1)
                                        .onSuccess { msg ->
                                            remapPageAnnotationsAfterSwap(inkStrokesByPage, notesByPage, textAnnotationsByPage, currentPageIdx, currentPageIdx + 1)
                                            currentPageIdx++
                                            reloadVersion++
                                            onRefreshAfterEdit()
                                            onStatusMessage(msg)
                                        }
                                        .onFailure { onStatusMessage("Reorder failed: ${it.message}") }
                                    isMutating = false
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
                            val src = resolvedSource ?: return@BouncyIconButton
                            if (!isMutating) {
                                isMutating = true
                                scope.launch {
                                    deletePdfPage(context, src, currentPageIdx)
                                        .onSuccess { msg ->
                                            remapPageAnnotationsAfterDelete(inkStrokesByPage, notesByPage, textAnnotationsByPage, currentPageIdx)
                                            reloadVersion++
                                            onRefreshAfterEdit()
                                            onStatusMessage(msg)
                                        }
                                        .onFailure { onStatusMessage("Delete page failed: ${it.message}") }
                                    isMutating = false
                                }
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
                        val src = resolvedSource ?: return@BouncyIconButton
                        if (!isMutating) {
                            isMutating = true
                            scope.launch {
                                savePdfAnnotations(
                                    context = context,
                                    source = src,
                                    strokesByPage = inkStrokesByPage.mapValues { it.value.toList() },
                                    notesByPage = notesByPage.mapValues { it.value.toList() },
                                    textsByPage = textAnnotationsByPage.mapValues { it.value.toList() }
                                ).onSuccess { msg ->
                                    inkStrokesByPage.clear()
                                    notesByPage.clear()
                                    textAnnotationsByPage.clear()
                                    reloadVersion++
                                    onRefreshAfterEdit()
                                    onStatusMessage(msg)
                                }.onFailure {
                                    onStatusMessage("Save failed: ${it.message}")
                                }
                                isMutating = false
                            }
                        }
                    },
                    icon = Icons.Rounded.Save,
                    contentDescription = "Save annotations",
                    active = hasPendingEdits,
                    size = 40.dp
                )
            }
        }

        AnimatedVisibility(
            visible = toolMode == PdfToolMode.INK || toolMode == PdfToolMode.TEXT,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            InkColorPaletteRow(
                selectedColor = selectedInkColor,
                onSelectColor = { selectedInkColor = it },
                modifier = Modifier.padding(vertical = 4.dp)
            )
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
            val currentError = errorMsg
            when {
                currentError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(currentError, color = MaterialTheme.colorScheme.error)
                }
                bmp != null && !bmp.isRecycled -> {
                    val pageStrokes = inkStrokesByPage[currentPageIdx] ?: emptyList()
                    val pageNotes = notesByPage[currentPageIdx] ?: emptyList()
                    val pageTexts = textAnnotationsByPage[currentPageIdx] ?: emptyList()
                    val isMatchedPage = currentPageIdx in matchingPages
                    val pageBounds = remember(pageCanvasSize, bmp.width, bmp.height) {
                        computeFittedPageBounds(pageCanvasSize, bmp)
                    }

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
                                    Modifier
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
                                .onSizeChanged { pageCanvasSize = it }
                                .then(
                                    when (toolMode) {
                                        PdfToolMode.PAN_ZOOM -> Modifier
                                        PdfToolMode.NOTE, PdfToolMode.TEXT -> Modifier.pointerInput(
                                            toolMode,
                                            currentPageIdx,
                                            pageBounds
                                        ) {
                                            detectTapGestures { tap ->
                                                if (pageBounds.width <= 1f || pageBounds.height <= 1f) return@detectTapGestures
                                                val norm = normalizePointToPage(tap, pageBounds, clampMargin = 0.04f)
                                                    ?: return@detectTapGestures
                                                if (toolMode == PdfToolMode.NOTE) {
                                                    pendingNotePos = norm
                                                } else {
                                                    pendingTextPos = norm
                                                }
                                            }
                                        }
                                        PdfToolMode.INK, PdfToolMode.HIGHLIGHT -> Modifier.pointerInput(
                                            toolMode,
                                            currentPageIdx,
                                            selectedInkColor,
                                            pageBounds
                                        ) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    if (pageBounds.width <= 1f || pageBounds.height <= 1f) return@detectDragGestures
                                                    activeStrokePoints.clear()
                                                    normalizePointToPage(start, pageBounds, clampMargin = 0.02f)?.let {
                                                        activeStrokePoints += it
                                                    }
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    if (pageBounds.width <= 1f || pageBounds.height <= 1f) return@detectDragGestures
                                                    activeStrokePoints += Offset(
                                                        ((change.position.x - pageBounds.left) / pageBounds.width).coerceIn(0f, 1f),
                                                        ((change.position.y - pageBounds.top) / pageBounds.height).coerceIn(0f, 1f)
                                                    )
                                                },
                                                onDragEnd = {
                                                    if (activeStrokePoints.size > 1) {
                                                        val list = inkStrokesByPage.getOrPut(currentPageIdx) { mutableListOf() }
                                                        val isHighlight = toolMode == PdfToolMode.HIGHLIGHT
                                                        list += PdfInkStroke(
                                                            points = activeStrokePoints.toList(),
                                                            color = if (isHighlight) Color(0x66FFEB3B) else selectedInkColor,
                                                            isHighlight = isHighlight
                                                        )
                                                    }
                                                    activeStrokePoints.clear()
                                                },
                                                onDragCancel = {
                                                    activeStrokePoints.clear()
                                                }
                                            )
                                        }
                                    }
                                )
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "PDF Page ${currentPageIdx + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val bounds = computeFittedPageBounds(
                                    IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                    bmp
                                )
                                if (isMatchedPage) {
                                    drawRect(
                                        color = Color(0x44FFEB3B),
                                        topLeft = Offset(bounds.left + 6f, bounds.top + 6f),
                                        size = Size((bounds.width - 12f).coerceAtLeast(1f), (bounds.height - 12f).coerceAtLeast(1f)),
                                        style = Stroke(width = 8f)
                                    )
                                }
                                pageStrokes.forEach { stroke ->
                                    if (stroke.points.size > 1) {
                                        val path = Path().apply {
                                            val first = stroke.points.first()
                                            moveTo(bounds.left + first.x * bounds.width, bounds.top + first.y * bounds.height)
                                            stroke.points.drop(1).forEach { pt ->
                                                lineTo(bounds.left + pt.x * bounds.width, bounds.top + pt.y * bounds.height)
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
                                        val first = activeStrokePoints.first()
                                        moveTo(bounds.left + first.x * bounds.width, bounds.top + first.y * bounds.height)
                                        activeStrokePoints.drop(1).forEach { pt ->
                                            lineTo(bounds.left + pt.x * bounds.width, bounds.top + pt.y * bounds.height)
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = if (toolMode == PdfToolMode.HIGHLIGHT) Color(0x66FFEB3B) else selectedInkColor,
                                        style = Stroke(
                                            width = if (toolMode == PdfToolMode.HIGHLIGHT) 28f else 7f,
                                            cap = StrokeCap.Round
                                        )
                                    )
                                }
                            }

                            pageNotes.forEach { note ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFFFF59D),
                                    contentColor = Color(0xFF212121),
                                    shadowElevation = 4.dp,
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (pageBounds.left + note.normalizedPos.x * pageBounds.width).roundToInt(),
                                                (pageBounds.top + note.normalizedPos.y * pageBounds.height).roundToInt()
                                            )
                                        }
                                        .widthIn(max = 180.dp)
                                ) {
                                    Text(
                                        text = note.text,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            pageTexts.forEach { textAnn ->
                                val scaledPx = (textAnn.fontSizePt * (pageBounds.width / 595f)).coerceIn(8f, 96f)
                                val previewFontSp = with(density) { scaledPx.toSp() }
                                Text(
                                    text = textAnn.text,
                                    color = textAnn.color,
                                    fontSize = previewFontSp,
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (pageBounds.left + textAnn.normalizedPos.x * pageBounds.width).roundToInt(),
                                                (pageBounds.top + textAnn.normalizedPos.y * pageBounds.height).roundToInt()
                                            )
                                        }
                                        .widthIn(max = 220.dp)
                                )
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
                itemsIndexed(
                    items = thumbnails,
                    key = { idx, _ -> "pdf_thumb_$idx" },
                    contentType = { _, _ -> "pdf_thumb" }
                ) { idx, thumb ->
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
                        if (!thumb.isRecycled) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = "Thumb ${idx + 1}",
                                contentScale = ContentScale.Crop
                            )
                        }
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

    // Add Text dialog
    pendingTextPos?.let { pos ->
        var textValue by remember { mutableStateOf("") }
        var textSizePt by remember { mutableFloatStateOf(14f) }
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            title = { Text("Add Text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        label = { Text("Text content") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(11f to "Small", 14f to "Medium", 18f to "Large").forEach { (pt, label) ->
                            BouncyFilterChip(
                                selected = textSizePt == pt,
                                onClick = { textSizePt = pt },
                                label = label
                            )
                        }
                    }
                    InkColorPaletteRow(
                        selectedColor = selectedInkColor,
                        onSelectColor = { selectedInkColor = it }
                    )
                }
            },
            confirmButton = {
                BouncyButton(
                    onClick = {
                        if (textValue.isNotBlank()) {
                            textAnnotationsByPage.getOrPut(currentPageIdx) { mutableListOf() } +=
                                PdfTextAnnotation(
                                    normalizedPos = pos,
                                    text = textValue.trim(),
                                    color = selectedInkColor,
                                    fontSizePt = textSizePt
                                )
                        }
                        pendingTextPos = null
                    },
                    text = "Place Text"
                )
            },
            dismissButton = {
                BouncyButton(
                    onClick = { pendingTextPos = null },
                    text = "Cancel",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }
        )
    }

    // Signature pad dialog (preserves chosen signature ink color)
    if (showSignatureDialog) {
        val sigPoints = remember { mutableStateListOf<Offset>() }
        var sigColor by remember { mutableStateOf(selectedInkColor) }
        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            title = { Text("Draw Signature") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkColorPaletteRow(
                        selectedColor = sigColor,
                        onSelectColor = { sigColor = it }
                    )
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
                                drawPath(path, color = sigColor, style = Stroke(width = 6f, cap = StrokeCap.Round))
                            }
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
                                PdfInkStroke(scaled, sigColor, isHighlight = false)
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

@Composable
private fun InkColorPaletteRow(
    selectedColor: Color,
    onSelectColor: (Color) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PDF_INK_PALETTE.forEach { color ->
            val selected = color == selectedColor
            Box(
                modifier = Modifier
                    .size(if (selected) 28.dp else 22.dp)
                    .clip(CircleShape)
                    .background(color)
                    .then(
                        if (selected) {
                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        } else {
                            Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        }
                    )
                    .bouncyClick(pressedScale = 0.88f) { onSelectColor(color) }
            )
        }
    }
}

private fun computeFittedPageBounds(containerSize: IntSize, bmp: Bitmap): FittedPageBounds {
    val cw = containerSize.width.toFloat().coerceAtLeast(1f)
    val ch = containerSize.height.toFloat().coerceAtLeast(1f)
    val bw = bmp.width.toFloat().coerceAtLeast(1f)
    val bh = bmp.height.toFloat().coerceAtLeast(1f)
    val scale = minOf(cw / bw, ch / bh)
    val dw = bw * scale
    val dh = bh * scale
    return FittedPageBounds(
        left = (cw - dw) / 2f,
        top = (ch - dh) / 2f,
        width = dw,
        height = dh
    )
}

private fun normalizePointToPage(
    point: Offset,
    bounds: FittedPageBounds,
    clampMargin: Float
): Offset? {
    val nx = (point.x - bounds.left) / bounds.width
    val ny = (point.y - bounds.top) / bounds.height
    if (nx < -clampMargin || nx > 1f + clampMargin || ny < -clampMargin || ny > 1f + clampMargin) {
        return null
    }
    return Offset(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
}

private fun resolvePdfSource(context: Context, file: FileItem): ResolvedPdfSource {
    if (file.isEncrypted) {
        val preview = File(requireNotNull(file.previewPath)).canonicalFile
        val target = File(file.path).canonicalFile
        require(preview.parentFile == File(context.cacheDir, "vault_preview").canonicalFile && preview.isFile)
        require(target.parentFile == File(context.filesDir, "vault").canonicalFile && target.isFile)
        return ResolvedPdfSource(preview, false, true, null, file.name, target)
    }
    if (!file.path.startsWith("content://")) {
        val physical = File(file.path)
        if (physical.exists() && physical.canRead()) {
            val inCache = runCatching {
                val cacheRoot = context.cacheDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
                physical.canonicalPath.startsWith(cacheRoot)
            }.getOrDefault(false)
            val parsedUri = file.contentUri?.let { Uri.parse(it) }
            val needsStageCommit = parsedUri != null && (inCache || !physical.canWrite())
            return ResolvedPdfSource(
                workingFile = physical,
                isStaged = needsStageCommit,
                deleteOnDispose = false,
                sourceUri = parsedUri,
                displayName = file.name.ifBlank { physical.name }
            )
        }
    }
    val uri = if (file.path.startsWith("content://")) {
        Uri.parse(file.path)
    } else {
        file.contentUri?.let { Uri.parse(it) }
            ?: throw IllegalStateException("PDF inaccessible")
    }
    val cacheDir = File(context.cacheDir, "pdf_viewer_cache").apply { mkdirs() }
    val tempFile = File.createTempFile("pdf_view_", ".pdf", cacheDir)
    var success = false
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            AtomicFileOperations.atomicWrite(tempFile) { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Cannot open PDF stream")
        success = true
    } finally {
        if (!success && tempFile.exists()) {
            runCatching { tempFile.delete() }
        }
    }
    return ResolvedPdfSource(
        workingFile = tempFile,
        isStaged = true,
        deleteOnDispose = true,
        sourceUri = uri,
        displayName = file.name.ifBlank { "document.pdf" }
    )
}

private fun commitWorkingPdf(
    context: Context,
    source: ResolvedPdfSource,
    successDefaultMessage: String
): String {
    source.encryptedTarget?.let { target ->
        check(target.isFile) { "Vault item no longer exists" }
        com.expressive.files.data.VaultCryptoDelegate.saveVaultPdf(context, source.workingFile, target)
        return "Saved encrypted PDF in Vault"
    }
    if (!source.isStaged) {
        MediaScannerConnection.scanFile(context, arrayOf(source.workingFile.absolutePath), null, null)
        return successDefaultMessage
    }

    val uri = source.sourceUri
    if (uri != null) {
        val writtenBack = runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("Read-only content URI")
            out.use { os ->
                source.workingFile.inputStream().use { ins -> ins.copyTo(os) }
                os.flush()
            }
            true
        }.getOrDefault(false)
        if (writtenBack) {
            return successDefaultMessage
        }
    }

    // Fallback for read-only content:// URIs: save copy to Documents/AeroFiles
    val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    val outDir = File(docsDir, "AeroFiles").apply { mkdirs() }
    val base = source.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "document" }
    val outCopy = File(outDir, "${base}_edited_${System.currentTimeMillis() % 100000}.pdf")
    AtomicFileOperations.atomicCopy(source.workingFile, outCopy)
    MediaScannerConnection.scanFile(context, arrayOf(outCopy.absolutePath), null, null)
    return "Read-only URI — saved copy to Documents/AeroFiles/${outCopy.name}"
}

private fun sanitizeWinAnsi(input: String): String =
    input.map { ch -> if (ch.code in 32..126) ch else ' ' }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun wrapLinesForPdf(text: String, maxCharsPerLine: Int, maxLines: Int): List<String> {
    val lines = mutableListOf<String>()
    text.split('\n').forEach { paragraph ->
        val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return@forEach
        val current = StringBuilder()
        for (w in words) {
            if (current.isEmpty()) {
                current.append(w.take(maxCharsPerLine))
            } else if (current.length + 1 + w.length <= maxCharsPerLine) {
                current.append(' ').append(w)
            } else {
                lines += current.toString()
                if (lines.size >= maxLines) return lines
                current.clear()
                current.append(w.take(maxCharsPerLine))
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) {
            lines += current.toString()
        }
        if (lines.size >= maxLines) return lines
    }
    return lines.ifEmpty { listOf("") }
}

private fun <T> swapPageMapEntries(map: MutableMap<Int, MutableList<T>>, fromIdx: Int, toIdx: Int) {
    val a = map.remove(fromIdx)
    val b = map.remove(toIdx)
    if (b != null) map[fromIdx] = b
    if (a != null) map[toIdx] = a
}

private fun <T> shiftPageMapOnDelete(map: MutableMap<Int, MutableList<T>>, deletedIdx: Int) {
    val snapshot = map.entries
        .filter { it.key != deletedIdx }
        .associate { (k, v) -> (if (k > deletedIdx) k - 1 else k) to v }
    map.clear()
    map.putAll(snapshot)
}

private fun remapPageAnnotationsAfterSwap(
    strokesByPage: MutableMap<Int, MutableList<PdfInkStroke>>,
    notesByPage: MutableMap<Int, MutableList<PdfStickyNote>>,
    textsByPage: MutableMap<Int, MutableList<PdfTextAnnotation>>,
    fromIdx: Int,
    toIdx: Int
) {
    swapPageMapEntries(strokesByPage, fromIdx, toIdx)
    swapPageMapEntries(notesByPage, fromIdx, toIdx)
    swapPageMapEntries(textsByPage, fromIdx, toIdx)
}

private fun remapPageAnnotationsAfterDelete(
    strokesByPage: MutableMap<Int, MutableList<PdfInkStroke>>,
    notesByPage: MutableMap<Int, MutableList<PdfStickyNote>>,
    textsByPage: MutableMap<Int, MutableList<PdfTextAnnotation>>,
    deletedIdx: Int
) {
    shiftPageMapOnDelete(strokesByPage, deletedIdx)
    shiftPageMapOnDelete(notesByPage, deletedIdx)
    shiftPageMapOnDelete(textsByPage, deletedIdx)
}

private fun toPdfPoint(nx: Float, ny: Float, box: PDRectangle, rotationDeg: Int): Pair<Float, Float> {
    val x0 = box.lowerLeftX
    val y0 = box.lowerLeftY
    val w = box.width
    val h = box.height
    return when (((rotationDeg % 360) + 360) % 360) {
        90 -> (x0 + ny * w) to (y0 + nx * h)
        180 -> (x0 + (1f - nx) * w) to (y0 + ny * h)
        270 -> (x0 + (1f - ny) * w) to (y0 + (1f - nx) * h)
        else -> (x0 + nx * w) to (y0 + (1f - ny) * h)
    }
}

private suspend fun savePdfAnnotations(
    context: Context,
    source: ResolvedPdfSource,
    strokesByPage: Map<Int, List<PdfInkStroke>>,
    notesByPage: Map<Int, List<PdfStickyNote>>,
    textsByPage: Map<Int, List<PdfTextAnnotation>>
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(source.workingFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val allPages = (strokesByPage.keys + notesByPage.keys + textsByPage.keys).toSet()
            for (pageIdx in allPages) {
                if (pageIdx !in 0 until doc.numberOfPages) continue
                val page = doc.pages.get(pageIdx) ?: continue
                val box = page.cropBox ?: page.mediaBox
                val rotation = page.rotation

                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    strokesByPage[pageIdx].orEmpty().forEach { stroke ->
                        if (stroke.points.size > 1) {
                            if (stroke.isHighlight) {
                                cs.saveGraphicsState()
                                val gs = PDExtendedGraphicsState().apply {
                                    strokingAlphaConstant = 0.38f
                                }
                                cs.setGraphicsStateParameters(gs)
                                cs.setStrokingColor(1f, 235f / 255f, 59f / 255f)
                                cs.setLineWidth(14f)
                            } else {
                                cs.setStrokingColor(stroke.color.red, stroke.color.green, stroke.color.blue)
                                cs.setLineWidth(2.5f)
                            }
                            val (fx, fy) = toPdfPoint(stroke.points.first().x, stroke.points.first().y, box, rotation)
                            cs.moveTo(fx, fy)
                            stroke.points.drop(1).forEach { pt ->
                                val (px, py) = toPdfPoint(pt.x, pt.y, box, rotation)
                                cs.lineTo(px, py)
                            }
                            cs.stroke()
                            if (stroke.isHighlight) {
                                cs.restoreGraphicsState()
                            }
                        }
                    }

                    notesByPage[pageIdx].orEmpty().forEach { note ->
                        val wrapped = wrapLinesForPdf(note.text, maxCharsPerLine = 26, maxLines = 5)
                            .map { sanitizeWinAnsi(it) }
                            .filter { it.isNotEmpty() }
                            .ifEmpty { listOf("Note") }
                        val boxW = 148f
                        val lineH = 11f
                        val boxH = (wrapped.size * lineH + 12f).coerceAtLeast(24f)
                        val (rawX, rawY) = toPdfPoint(note.normalizedPos.x, note.normalizedPos.y, box, rotation)
                        val x = rawX.coerceIn(box.lowerLeftX + 4f, (box.upperRightX - boxW - 4f).coerceAtLeast(box.lowerLeftX + 4f))
                        val yTop = rawY.coerceIn(box.lowerLeftY + boxH + 4f, (box.upperRightY - 4f).coerceAtLeast(box.lowerLeftY + boxH + 4f))
                        val yBottom = yTop - boxH

                        // Persist real PDF sticky-note annotation
                        val annot = PDAnnotationText().apply {
                            name = PDAnnotationText.NAME_NOTE
                            contents = note.text
                            color = PDColor(floatArrayOf(1f, 0.92f, 0.23f), PDDeviceRGB.INSTANCE)
                            rectangle = PDRectangle(x, (yTop - 24f).coerceAtLeast(box.lowerLeftY + 4f), 24f, 24f)
                            setOpen(false)
                        }
                        page.annotations.add(annot)

                        // Also draw visible sticky-note card + text so Android PdfRenderer shows it
                        cs.setNonStrokingColor(1f, 245f / 255f, 157f / 255f)
                        cs.addRect(x, yBottom, boxW, boxH)
                        cs.fill()
                        cs.setStrokingColor(251f / 255f, 192f / 255f, 45f / 255f)
                        cs.setLineWidth(1f)
                        cs.addRect(x, yBottom, boxW, boxH)
                        cs.stroke()

                        cs.setNonStrokingColor(33f / 255f, 33f / 255f, 33f / 255f)
                        wrapped.forEachIndexed { lineIdx, lineText ->
                            runCatching {
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, 9f)
                                cs.newLineAtOffset(x + 6f, yTop - 13f - lineIdx * lineH)
                                cs.showText(lineText)
                                cs.endText()
                            }
                        }
                    }

                    textsByPage[pageIdx].orEmpty().forEach { textAnn ->
                        val lines = textAnn.text.split('\n')
                            .map { sanitizeWinAnsi(it) }
                            .filter { it.isNotEmpty() }
                        val (rawX, rawY) = toPdfPoint(textAnn.normalizedPos.x, textAnn.normalizedPos.y, box, rotation)
                        val x = rawX.coerceIn(box.lowerLeftX + 4f, (box.upperRightX - 24f).coerceAtLeast(box.lowerLeftX + 4f))
                        val baseY = (rawY - textAnn.fontSizePt)
                            .coerceIn(box.lowerLeftY + 8f, (box.upperRightY - 8f).coerceAtLeast(box.lowerLeftY + 8f))
                        val lineStep = textAnn.fontSizePt * 1.25f

                        cs.setNonStrokingColor(textAnn.color.red, textAnn.color.green, textAnn.color.blue)
                        lines.forEachIndexed { idx, lineText ->
                            val y = (baseY - idx * lineStep).coerceAtLeast(box.lowerLeftY + 4f)
                            runCatching {
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, textAnn.fontSizePt)
                                cs.newLineAtOffset(x, y)
                                cs.showText(lineText)
                                cs.endText()
                            }
                        }
                    }
                }
            }
            AtomicFileOperations.atomicWrite(source.workingFile) { out ->
                doc.save(out)
            }
        }
        commitWorkingPdf(context, source, "Saved annotations into PDF")
    }
}

private suspend fun deletePdfPage(
    context: Context,
    source: ResolvedPdfSource,
    pageIdx: Int
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(source.workingFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            if (doc.numberOfPages <= 1) throw IllegalStateException("Cannot delete the only page")
            doc.removePage(pageIdx)
            AtomicFileOperations.atomicWrite(source.workingFile) { out ->
                doc.save(out)
            }
        }
        commitWorkingPdf(context, source, "Deleted page ${pageIdx + 1}")
    }
}

private suspend fun reorderPdfPage(
    context: Context,
    source: ResolvedPdfSource,
    fromIdx: Int,
    toIdx: Int
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(source.workingFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val count = doc.numberOfPages
            if (fromIdx !in 0 until count || toIdx !in 0 until count) {
                return@runCatching "Page index out of bounds"
            }
            val pages = (0 until count).map { doc.getPage(it) }.toMutableList()
            val moved = pages.removeAt(fromIdx)
            pages.add(toIdx, moved)
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { newDoc ->
                pages.forEach { newDoc.addPage(it) }
                AtomicFileOperations.atomicWrite(source.workingFile) { out ->
                    newDoc.save(out)
                }
            }
        }
        val direction = if (toIdx < fromIdx) "up" else "down"
        commitWorkingPdf(context, source, "Moved page $direction")
    }
}
