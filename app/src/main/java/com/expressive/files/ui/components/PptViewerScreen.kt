package com.expressive.files.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.ExpressiveRadius
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen PowerPoint (.ppt / .pptx) slide deck viewer with 16:9 slide stage,
 * pinch-to-zoom, thumbnail filmstrip, expandable Speaker Notes bottom sheet,
 * and Landscape Presentation Mode toggle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PptViewerScreen(
    file: FileItem,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current
    val scope = rememberCoroutineScope()

    var deck by remember(file.path) { mutableStateOf<PresentationDeck?>(null) }
    var parseError by remember(file.path) { mutableStateOf<String?>(null) }
    var zoom by remember(file.path) { mutableFloatStateOf(1f) }
    var landscapeMode by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(pageCount = { deck?.slides?.size ?: 0 })

    DisposableEffect(landscapeMode) {
        val activity = context as? Activity
        if (landscapeMode) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(file.path) {
        parseError = null
        withContext(Dispatchers.IO) {
            runCatching { PowerPointParser.parsePresentation(file.path) }
        }.onSuccess { deck = it }
            .onFailure { parseError = it.message ?: "Unable to decode presentation" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BouncyIconButton(
                onClick = onDismiss,
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back"
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = file.sizeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    val totalSlides = deck?.slides?.size ?: 0
                    Text(
                        text = if (totalSlides > 0) "Slide ${pagerState.currentPage + 1} of $totalSlides"
                        else if (file.extension == "ppt") "PowerPoint 97–2003" else "PowerPoint Deck",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            BouncyIconButton(
                onClick = { showNotesSheet = true },
                icon = Icons.AutoMirrored.Rounded.Notes,
                contentDescription = "Speaker notes",
                active = showNotesSheet,
                size = 40.dp
            )
            BouncyIconButton(
                onClick = { landscapeMode = !landscapeMode },
                icon = Icons.Rounded.ScreenRotation,
                contentDescription = "Toggle landscape presentation",
                active = landscapeMode,
                size = 40.dp
            )
            BouncyIconButton(
                onClick = { zoom = (zoom - 0.25f).coerceAtLeast(1f) },
                icon = Icons.Rounded.ZoomOut,
                contentDescription = "Zoom out",
                size = 38.dp
            )
            BouncyIconButton(
                onClick = { zoom = (zoom + 0.25f).coerceAtMost(3f) },
                icon = Icons.Rounded.ZoomIn,
                contentDescription = "Zoom in",
                size = 38.dp
            )
            BouncyIconButton(
                onClick = {
                    FileOpener.openExternally(context, file).onFailure {
                        onStatusMessage(it.message ?: "Unable to open externally")
                    }
                },
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open externally",
                active = true,
                size = 40.dp
            )
        }

        val currentDeck = deck
        when {
            parseError != null -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Slideshow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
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
            }
            currentDeck == null -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Decoding slides…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            currentDeck.slides.isEmpty() -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No slides found in presentation.")
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        pageSpacing = 14.dp
                    ) { idx ->
                        val slide = currentDeck.slides[idx]
                        var panX by remember(idx) { mutableFloatStateOf(0f) }
                        var panY by remember(idx) { mutableFloatStateOf(0f) }
                        val parsedBg = slide.bgColorHex?.let {
                            runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull()
                        } ?: MaterialTheme.colorScheme.surfaceContainerLow

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(idx) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val next = (zoom * gestureZoom).coerceIn(1f, 3f)
                                        zoom = next
                                        if (next > 1f) {
                                            panX += pan.x
                                            panY += pan.y
                                        } else {
                                            panX = 0f
                                            panY = 0f
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(corner),
                                color = parsedBg,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(currentDeck.aspectRatio)
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = panX
                                        translationY = panY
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
                                            fontSize = 20.sp,
                                            lineHeight = 25.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    slide.bodyBlocks.forEach { block ->
                                        val blockColor = block.colorHex?.let {
                                            runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull()
                                        } ?: MaterialTheme.colorScheme.onSurfaceVariant
                                        val indent = (block.level * 14).dp
                                        Text(
                                            text = "• ${block.text}",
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
                                                .clip(RoundedCornerShape(12.dp))
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                        ) {
                                            table.forEachIndexed { rIdx, row ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(
                                                            if (rIdx == 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                                            else Color.Transparent
                                                        )
                                                        .padding(8.dp)
                                                ) {
                                                    row.forEach { cell ->
                                                        Text(
                                                            text = cell,
                                                            style = MaterialTheme.typography.bodyMedium,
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
                                                        .height(115.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom scrollable thumbnail/number filmstrip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(currentDeck.slides, key = { idx, _ -> "slide_thumb_$idx" }) { idx, slide ->
                        val selected = idx == pagerState.currentPage
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .size(width = 102.dp, height = 60.dp)
                                .then(
                                    if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                    else Modifier
                                )
                                .bouncyClick(pressedScale = 0.92f) {
                                    scope.launch { pagerState.animateScrollToPage(idx) }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${slide.index}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = slide.title.ifBlank { "Slide ${slide.index}" },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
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
