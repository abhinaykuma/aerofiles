package com.expressive.files.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.expressive.files.data.AudioPlaybackState
import com.expressive.files.data.FileItem
import com.expressive.files.service.AudioTrackDetails
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.ExpressiveRadius
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import java.util.Locale

/**
 * Integrated in-app Mini-Player styled with AeroFiles' exact surface, corner, and button tokens.
 */
@Composable
fun AudioMiniPlayerBar(
    audioState: AudioPlaybackState,
    trackDetails: AudioTrackDetails?,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = audioState.currentTrack ?: return
    val corner = LocalExpressiveCornerRadius.current
    val details = trackDetails?.takeIf { it.path == track.path }

    val thumbScale by animateFloatAsState(
        targetValue = if (audioState.isPlaying) 1f else 0.92f,
        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
        label = "miniThumbBounce"
    )

    val title = remember(track.path) { track.name.substringBeforeLast('.') }
    val subtitle = details?.artist
        ?: track.artist
        ?: track.formattedSize

    val shape = RoundedCornerShape(corner)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .bouncyClick(pressedScale = 0.95f, onClick = onExpand)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    val art = details?.artwork
                    if (art != null) {
                        Image(
                            bitmap = art.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                BouncyIconButton(
                    onClick = onTogglePlayPause,
                    icon = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                    active = true,
                    size = 38.dp
                )

                if (audioState.queue.size > 1) {
                    Spacer(modifier = Modifier.width(6.dp))
                    BouncyIconButton(
                        onClick = onSkipNext,
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        size = 38.dp
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                BouncyIconButton(
                    onClick = onStop,
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close player",
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 34.dp
                )
            }

            val progress = (audioState.positionMs.toFloat() / audioState.durationMs.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
            BouncyProgressBar(
                fraction = progress,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                height = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 6.dp)
            )
        }
    }
}

/**
 * Full-screen Audio Player built strictly with AeroFiles' native design language:
 * surfaceContainerLow rounded cards, CircleShape metadata badges, BouncyButton,
 * BouncyIconButton, and BouncyFilterChip — zero foreign theme deviations or dead buttons.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioNowPlayingScreen(
    audioState: AudioPlaybackState,
    trackDetails: AudioTrackDetails?,
    bookmarks: Set<String>,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenTrackDetails: (FileItem) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit
) {
    val track = audioState.currentTrack ?: return
    val details = trackDetails?.takeIf { it.path == track.path }
    val corner = LocalExpressiveCornerRadius.current
    val isBookmarked = track.path in bookmarks
    val hasQueue = audioState.queue.size > 1
    val hasLyrics = !details?.lyrics.isNullOrBlank()

    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }

    BackHandler(onBack = onCollapse)

    val artworkBounce by animateFloatAsState(
        targetValue = if (audioState.isPlaying) 1f else 0.93f,
        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
        label = "artworkBounce"
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(56f),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top App Header matching UniversalFileViewer / PdfViewerAndAnnotator
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BouncyIconButton(
                    onClick = onCollapse,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to files"
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = details?.title ?: track.name.substringBeforeLast('.'),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = details?.album ?: track.parentPath.substringAfterLast('/').ifBlank { "Audio" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (hasLyrics) {
                    BouncyIconButton(
                        onClick = { showLyricsSheet = true },
                        icon = Icons.Rounded.Lyrics,
                        contentDescription = "Lyrics",
                        size = 40.dp
                    )
                }

                BouncyIconButton(
                    onClick = { onOpenTrackDetails(track) },
                    icon = Icons.Rounded.Info,
                    contentDescription = "File details",
                    size = 40.dp
                )

                if (hasQueue) {
                    BouncyIconButton(
                        onClick = { showQueueSheet = true },
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Playing queue",
                        active = showQueueSheet,
                        size = 40.dp
                    )
                }
            }

            // Main Stage Card (same RoundedCornerShape(corner) + surfaceContainerLow language as PDF / Home cards)
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .widthIn(max = 260.dp)
                            .aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = artworkBounce
                                scaleY = artworkBounce
                            }
                            .bouncyClick(pressedScale = 0.94f, onClick = onTogglePlayPause)
                    ) {
                        val art = details?.artwork
                        if (art != null) {
                            Image(
                                bitmap = art.asImageBitmap(),
                                contentDescription = track.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                    modifier = Modifier.size(92.dp)
                                )
                            }
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = details?.title ?: track.name.substringBeforeLast('.'),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = details?.artist ?: track.artist ?: "Unknown Artist",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOfNotNull(
                                track.extension.uppercase().takeIf { it.isNotBlank() },
                                details?.bitrateKbps?.takeIf { it.isNotBlank() },
                                track.formattedSize.takeIf { it.isNotBlank() }
                            ).forEach { badge ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Interactive Spring Progress Track matching AeroFiles BouncyProgressBar style
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val durationMs = audioState.durationMs.coerceAtLeast(1L)
                        val progress = (audioState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                        AeroAudioSeekbar(
                            progress = progress,
                            activeColor = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            onSeekFraction = { frac ->
                                onSeekTo((frac * durationMs).toLong())
                            }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatPlayerMs(audioState.positionMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatPlayerMs(durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Bottom Control Card using AeroFiles' exact BouncyButton + BouncyIconButton + BouncyFilterChip
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BouncyIconButton(
                            onClick = onSkipPrevious,
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous track",
                            size = 48.dp
                        )

                        BouncyButton(
                            onClick = onTogglePlayPause,
                            leadingIcon = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            text = if (audioState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.widthIn(min = 136.dp)
                        )

                        Box(modifier = Modifier.alpha(if (hasQueue) 1f else 0.38f)) {
                            BouncyIconButton(
                                onClick = { if (hasQueue) onSkipNext() },
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Next track",
                                size = 48.dp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasQueue) {
                            BouncyFilterChip(
                                selected = audioState.isShuffled,
                                onClick = onToggleShuffle,
                                label = "Shuffle",
                                leadingIcon = Icons.Rounded.Shuffle
                            )
                        }

                        val repeatLabel = when (audioState.repeatMode) {
                            Player.REPEAT_MODE_ALL -> "Repeat All"
                            Player.REPEAT_MODE_ONE -> "Repeat One"
                            else -> "Repeat Off"
                        }
                        BouncyFilterChip(
                            selected = audioState.repeatMode != Player.REPEAT_MODE_OFF,
                            onClick = onCycleRepeat,
                            label = repeatLabel,
                            leadingIcon = if (audioState.repeatMode == Player.REPEAT_MODE_ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                        )

                        BouncyFilterChip(
                            selected = isBookmarked,
                            onClick = { onToggleFavorite(track.path) },
                            label = if (isBookmarked) "Bookmarked" else "Bookmark",
                            leadingIcon = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder
                        )
                    }
                }
            }
        }
    }

    if (showQueueSheet && hasQueue) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = ExpressiveRadius.Sheet, topEnd = ExpressiveRadius.Sheet),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Playing Queue (${audioState.queue.size})",
                    style = MaterialTheme.typography.titleLarge
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(audioState.queue, key = { idx, item -> "q_${idx}_${item.path}" }) { idx, item ->
                        val active = idx == audioState.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer
                                )
                                .then(
                                    if (active) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                                    else Modifier
                                )
                                .bouncyClick(pressedScale = 0.96f) {
                                    onSelectQueueIndex(idx)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumbnailBox(file = item, size = 44.dp, decodeSizePx = 128)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name.substringBeforeLast('.'),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(item.artist, item.durationLabel ?: item.formattedSize)
                                        .joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (active) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                                    Text(
                                        text = "Playing",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            } else {
                                BouncyIconButton(
                                    onClick = { onRemoveQueueIndex(idx) },
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Remove from queue",
                                    size = 34.dp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLyricsSheet && hasLyrics) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLyricsSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = ExpressiveRadius.Sheet, topEnd = ExpressiveRadius.Sheet),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Lyrics", style = MaterialTheme.typography.titleLarge)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = details?.lyrics.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AeroAudioSeekbar(
    progress: Float,
    activeColor: Color,
    trackColor: Color,
    onSeekFraction: (Float) -> Unit
) {
    var dragFraction by remember { mutableFloatStateOf(-1f) }
    val targetFraction = if (dragFraction >= 0f) dragFraction else progress
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = 460f,
            visibilityThreshold = 0.001f
        ),
        label = "seekbarSpring"
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (dragFraction >= 0f) 1.35f else 1f,
        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
        label = "seekThumbScale"
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        if (dragFraction >= 0f) onSeekFraction(dragFraction)
                        dragFraction = -1f
                    },
                    onDragCancel = {
                        dragFraction = -1f
                    }
                )
            }
    ) {
        val midY = size.height / 2f
        val barH = 8.dp.toPx()
        val splitX = (size.width * animatedFraction).coerceIn(0f, size.width)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, midY - barH / 2f),
            size = Size(size.width, barH),
            cornerRadius = CornerRadius(barH / 2f, barH / 2f)
        )
        if (splitX > 0f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(0f, midY - barH / 2f),
                size = Size(splitX, barH),
                cornerRadius = CornerRadius(barH / 2f, barH / 2f)
            )
        }
        drawCircle(
            color = activeColor,
            radius = 8.dp.toPx() * thumbScale,
            center = Offset(splitX, midY)
        )
    }
}

private fun formatPlayerMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
