package com.expressive.files.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.expressive.files.data.FileItem
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.ExpressiveRadius
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-featured PowerPoint (.ppt / .pptx) reader matching PdfViewerAndAnnotator's exact layout:
 * - Hosted inside UniversalFileViewerDialog's consistent header
 * - Compact search/zoom/notes/landscape toolbar
 * - SurfaceContainerLow rounded slide canvas with pinch-to-zoom & pan
 * - Miniature preview filmstrip with search hit highlights
 * - Pill-shaped Slide X of Y pager footer
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PptViewerScreen(
    file: FileItem,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current
    val scope = rememberCoroutineScope()

    var deck by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<PresentationDeck?>(null) }
    var parseError by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<String?>(null) }
    var zoomScale by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableFloatStateOf(1f) }
    var panOffset by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf(Offset.Zero) }
    var landscapeMode by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchText by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf("") }

    val pagerState = rememberPagerState(pageCount = { deck?.slides?.size ?: 0 })

    DisposableEffect(deck) {
        val rendered = deck
        onDispose { rendered?.slides?.forEach { slide -> slide.images.forEach { it.recycle() } } }
    }

    DisposableEffect(landscapeMode) {
        val activity = context as? Activity
        if (landscapeMode) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) {
        parseError = null
        var pending: PresentationDeck? = null
        try {
            withContext(Dispatchers.IO) { pending = PowerPointParser.parsePresentation(file.path) }
            deck = pending
            pending = null
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            val msg = failure.message ?: "Unable to decode presentation"
            parseError = msg
            onStatusMessage(msg)
        } finally {
            pending?.slides?.forEach { slide -> slide.images.forEach { it.recycle() } }
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    val matchingSlides = remember(searchText, deck) {
        val needle = searchText.trim().lowercase()
        val slides = deck?.slides.orEmpty()
        if (needle.length < 2) emptySet()
        else {
            slides.mapIndexedNotNull { idx, slide ->
                val hit = slide.title.lowercase().contains(needle) ||
                    slide.bodyBlocks.any { it.text.lowercase().contains(needle) } ||
                    slide.tables.any { tbl -> tbl.any { row -> row.any { it.lowercase().contains(needle) } } } ||
                    slide.speakerNotes.lowercase().contains(needle)
                if (hit) idx else null
            }.toSet()
        }
    }

    val totalSlides = deck?.slides?.size ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        // Toolbar matching PdfViewerAndAnnotator
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "ppt_search") {
                BouncyIconButton(
                    onClick = { showSearchBar = !showSearchBar },
                    icon = Icons.Rounded.Search,
                    contentDescription = "Search inside presentation",
                    active = showSearchBar,
                    size = 40.dp
                )
            }
            item(key = "ppt_notes") {
                val hasNotes = deck?.slides?.getOrNull(pagerState.currentPage)?.speakerNotes?.isNotBlank() == true
                BouncyFilterChip(
                    selected = showNotesSheet || hasNotes,
                    onClick = { showNotesSheet = true },
                    label = if (hasNotes) "Notes" else "No Notes",
                    leadingIcon = Icons.AutoMirrored.Rounded.Notes
                )
            }
            item(key = "ppt_landscape") {
                BouncyFilterChip(
                    selected = landscapeMode,
                    onClick = { landscapeMode = !landscapeMode },
                    label = "Landscape",
                    leadingIcon = Icons.Rounded.ScreenRotation
                )
            }
            item(key = "ppt_zoom_out") {
                BouncyIconButton(
                    onClick = {
                        val next = (zoomScale - 0.25f).coerceAtLeast(1f)
                        zoomScale = next
                        if (next <= 1f) panOffset = Offset.Zero
                    },
                    icon = Icons.Rounded.ZoomOut,
                    contentDescription = "Zoom out",
                    size = 40.dp
                )
            }
            item(key = "ppt_zoom_reset") {
                BouncyFilterChip(
                    selected = zoomScale > 1.01f,
                    onClick = {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                    },
                    label = "${(zoomScale * 100).toInt()}%"
                )
            }
            item(key = "ppt_zoom_in") {
                BouncyIconButton(
                    onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(4f) },
                    icon = Icons.Rounded.ZoomIn,
                    contentDescription = "Zoom in",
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
                            if (matchingSlides.isEmpty()) "Find text in slides"
                            else "Found on ${matchingSlides.size} slide(s): ${matchingSlides.joinToString { (it + 1).toString() }}"
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Main Slide Canvas Card (exact PdfViewerAndAnnotator SurfaceContainerLow frame)
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(corner))
        ) {
            val currentDeck = deck
            when {
                parseError != null -> Box(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Slideshow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp)
                        )
                        Text("Could not parse slide deck", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = parseError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                currentDeck == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Rendering Slides…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                currentDeck.slides.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No slides found in presentation.")
                }
                else -> {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(pagerState.currentPage) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val next = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = next
                                    panOffset = if (next > 1f) panOffset + pan else Offset.Zero
                                }
                            },
                        pageSpacing = 12.dp
                    ) { idx ->
                        val slide = currentDeck.slides[idx]
                        val isMatchedSlide = idx in matchingSlides
                        val defaultPaper = Color(0xFFFFFFFF)
                        val parsedBg = slide.bgColorHex?.let {
                            runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull()
                        } ?: defaultPaper
                        val bgLuminance = ColorUtils.calculateLuminance(parsedBg.toArgb())
                        val slideTitleColor = if (bgLuminance > 0.45) Color(0xFF15171F) else Color(0xFFF6F7FB)
                        val slideBodyFallback = if (bgLuminance > 0.45) Color(0xFF2D3140) else Color(0xFFDDE1EC)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = parsedBg,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(currentDeck.aspectRatio)
                                    .then(
                                        if (isMatchedSlide) Modifier.border(3.dp, Color(0xFFFBC02D), RoundedCornerShape(16.dp))
                                        else Modifier
                                    )
                                    .graphicsLayer {
                                        scaleX = zoomScale
                                        scaleY = zoomScale
                                        translationX = panOffset.x
                                        translationY = panOffset.y
                                    }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(18.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (slide.title.isNotBlank()) {
                                        Text(
                                            text = slide.title,
                                            fontSize = 19.sp,
                                            lineHeight = 24.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = slideTitleColor
                                        )
                                    }
                                    slide.bodyBlocks.forEach { block ->
                                        val parsedColor = block.colorHex?.let {
                                            runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull()
                                        }
                                        val blockColor = if (parsedColor != null && kotlin.math.abs(ColorUtils.calculateLuminance(parsedColor.toArgb()) - bgLuminance) > 0.18) {
                                            parsedColor
                                        } else {
                                            slideBodyFallback
                                        }
                                        val indent = (block.level * 14).dp
                                        val prefix = if (block.level > 0 || slide.bodyBlocks.size > 1) "• " else ""
                                        Text(
                                            text = "$prefix${block.text}",
                                            fontSize = (14 - block.level.coerceAtMost(2)).sp,
                                            lineHeight = 20.sp,
                                            fontWeight = if (block.isBold) FontWeight.SemiBold else FontWeight.Normal,
                                            color = blockColor,
                                            modifier = Modifier.padding(start = indent)
                                        )
                                    }
                                    slide.tables.forEach { table ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .border(1.dp, slideBodyFallback.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                        ) {
                                            table.forEachIndexed { rIdx, row ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(
                                                            if (rIdx == 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                            else Color.Transparent
                                                        )
                                                        .padding(8.dp)
                                                ) {
                                                    row.forEach { cell ->
                                                        Text(
                                                            text = cell,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = slideBodyFallback,
                                                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (slide.images.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            slide.images.take(3).forEach { bmp ->
                                                Image(
                                                    bitmap = bmp.asImageBitmap(),
                                                    contentDescription = "Slide image",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(110.dp)
                                                        .clip(RoundedCornerShape(10.dp))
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

        // Thumbnail Filmstrip matching PdfViewerAndAnnotator
        val slides = deck?.slides.orEmpty()
        if (slides.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                itemsIndexed(
                    items = slides,
                    key = { idx, _ -> "slide_thumb_$idx" },
                    contentType = { _, _ -> "slide_thumb" }
                ) { idx, slide ->
                    val selected = idx == pagerState.currentPage
                    val highlighted = idx in matchingSlides
                    val thumbBg = slide.bgColorHex?.let {
                        runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull()
                    } ?: MaterialTheme.colorScheme.surfaceContainerLow
                    val thumbTextColor = if (ColorUtils.calculateLuminance(thumbBg.toArgb()) > 0.45) {
                        Color(0xFF1A1B23)
                    } else {
                        Color(0xFFE3E2EC)
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = thumbBg,
                        modifier = Modifier
                            .size(width = 88.dp, height = 56.dp)
                            .then(
                                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                else if (highlighted) Modifier.border(2.dp, Color(0xFFFBC02D), RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .bouncyClick(pressedScale = 0.90f) {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(7.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${slide.index}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = slide.title.ifBlank { slide.bodyBlocks.firstOrNull()?.text ?: "Slide ${slide.index}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = thumbTextColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Bottom Pill Pager Footer matching PdfViewerAndAnnotator
        if (totalSlides > 0) {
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
                        onClick = {
                            if (pagerState.currentPage > 0) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        icon = Icons.Rounded.ChevronLeft,
                        contentDescription = "Previous slide",
                        size = 38.dp
                    )
                    Text(
                        text = "Slide ${pagerState.currentPage + 1} of $totalSlides",
                        style = MaterialTheme.typography.titleSmall
                    )
                    BouncyIconButton(
                        onClick = {
                            if (pagerState.currentPage < totalSlides - 1) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        icon = Icons.Rounded.ChevronRight,
                        contentDescription = "Next slide",
                        size = 38.dp
                    )
                }
            }
        }
    }

    val activeSlide = deck?.slides?.getOrNull(pagerState.currentPage)
    if (showNotesSheet && activeSlide != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNotesSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(
                topStart = ExpressiveRadius.Sheet,
                topEnd = ExpressiveRadius.Sheet
            ),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Speaker Notes • Slide ${activeSlide.index}",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = activeSlide.speakerNotes.ifBlank { "No speaker notes attached to this slide." },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BouncyButton(
                    onClick = { showNotesSheet = false },
                    text = "Close",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
