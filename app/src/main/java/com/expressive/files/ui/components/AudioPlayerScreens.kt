package com.expressive.files.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.LaunchedEffect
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
import com.expressive.files.service.SyncedLyricLine
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture
import com.expressive.files.ui.reactive.AudioReactiveWaveformBar
import com.expressive.files.ui.theme.ExpressiveRadius
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import java.util.Locale

/**
 * Thicker, integrated in-app Mini-Player styled with AeroFiles' exact surface, corner, and button tokens.
 */
@Composable
fun AudioMiniPlayerBar(
    audioState: AudioPlaybackState,
    trackDetails: AudioTrackDetails?,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    positionMs: Long = audioState.positionMs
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        shadowElevation = 3.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .bouncyClick(pressedScale = 0.95f, onClick = onExpand)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                        .clip(RoundedCornerShape(16.dp))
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
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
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
                    size = 46.dp
                )

                if (audioState.queue.size > 1) {
                    Spacer(modifier = Modifier.width(8.dp))
                    BouncyIconButton(
                        onClick = onSkipNext,
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        size = 46.dp
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                BouncyIconButton(
                    onClick = onStop,
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close player",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 40.dp
                )
            }

            AudioReactiveWaveformBar(
                isPlaying = audioState.isPlaying,
                positionMs = positionMs,
                durationMs = audioState.durationMs,
                barCount = 30,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 10.dp)
                    .height(16.dp)
            )
        }
    }
}

/**
 * Full-screen Audio Player matching AeroFiles' design language with thicker seekbar/buttons
 * and live synced .lrc lyrics stage (auto-scrolling & tap-to-seek when lyrics exist on device).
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
    onRemoveQueueIndex: (Int) -> Unit,
    onScanDeviceLyrics: () -> Unit = {},
    onImportLyricsUri: (Uri) -> Unit = {},
    positionMs: Long = audioState.positionMs
) {
    val track = audioState.currentTrack ?: return
    val details = trackDetails?.takeIf { it.path == track.path }
    val corner = LocalExpressiveCornerRadius.current
    val isBookmarked = track.path in bookmarks
    val hasQueue = audioState.queue.size > 1
    val syncedLyrics = details?.syncedLyrics.orEmpty()
    val plainLyrics = details?.lyrics.orEmpty()
    val hasLyrics = syncedLyrics.isNotEmpty() || plainLyrics.isNotBlank()

    var showQueueSheet by remember { mutableStateOf(false) }
    var showSyncedLyricsStage by remember(track.path) { mutableStateOf(false) }
    var dragDownOffsetY by remember { mutableFloatStateOf(0f) }

    val lrcPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLyricsUri(uri)
            showSyncedLyricsStage = true
        }
    }

    val animatedSwipeOffsetY by animateFloatAsState(
        targetValue = dragDownOffsetY,
        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.5f),
        label = "playerSwipeCollapse"
    )

    val artworkBounce by animateFloatAsState(
        targetValue = if (audioState.isPlaying) 1f else 0.92f,
        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
        label = "artworkBounce"
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(56f)
            .graphicsLayer {
                translationY = animatedSwipeOffsetY
                val dragFrac = (animatedSwipeOffsetY / 700f).coerceIn(0f, 0.14f)
                val s = 1f - dragFrac * 0.5f
                scaleX = s
                scaleY = s
            }
            .predictiveBackGesture {
                if (showSyncedLyricsStage) showSyncedLyricsStage = false
                else onCollapse()
            },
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
            // Top Header (supports smooth swipe-down to collapse)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                dragDownOffsetY = (dragDownOffsetY + dragAmount).coerceIn(0f, 360f)
                            },
                            onDragEnd = {
                                if (dragDownOffsetY > 150f) {
                                    dragDownOffsetY = 0f
                                    onCollapse()
                                } else {
                                    dragDownOffsetY = 0f
                                }
                            },
                            onDragCancel = { dragDownOffsetY = 0f }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BouncyIconButton(
                    onClick = onCollapse,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to files",
                    size = 44.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = details?.title ?: track.name.substringBeforeLast('.'),
                        style = MaterialTheme.typography.titleMedium,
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

                BouncyIconButton(
                    onClick = { showSyncedLyricsStage = !showSyncedLyricsStage },
                    icon = Icons.Rounded.Lyrics,
                    contentDescription = "Synced lyrics",
                    active = showSyncedLyricsStage || hasLyrics,
                    size = 44.dp
                )

                BouncyIconButton(
                    onClick = { onOpenTrackDetails(track) },
                    icon = Icons.Rounded.Info,
                    contentDescription = "File details",
                    size = 44.dp
                )

                if (hasQueue) {
                    BouncyIconButton(
                        onClick = { showQueueSheet = true },
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Playing queue",
                        active = showQueueSheet,
                        size = 44.dp
                    )
                }
            }

            // Main Stage Card: Album Art & Track Info OR Live Synced Lyrics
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
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (showSyncedLyricsStage) {
                        SyncedLyricsStage(
                            syncedLyrics = syncedLyrics,
                            plainLyrics = plainLyrics,
                            positionMs = positionMs,
                            onSeekTo = onSeekTo,
                            onScanDeviceLyrics = onScanDeviceLyrics,
                            onPickLrcFile = {
                                lrcPickerLauncher.launch(arrayOf("*/*"))
                            },
                            onCloseLyrics = { showSyncedLyricsStage = false },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    } else {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Surface(
                                shape = RoundedCornerShape(corner),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .widthIn(max = 250.dp)
                                    .aspectRatio(1f)
                                    .graphicsLayer {
                                        scaleX = artworkBounce
                                        scaleY = artworkBounce
                                    }
                                    .bouncyClick(pressedScale = 0.93f, onClick = onTogglePlayPause)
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
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Thicker Interactive Spring Seekbar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        val durationMs = audioState.durationMs.coerceAtLeast(1L)
                        val progress = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                        AudioReactiveWaveformBar(
                            isPlaying = audioState.isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            barCount = 34,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .height(22.dp)
                        )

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
                                text = formatPlayerMs(positionMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatPlayerMs(durationMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Bottom Control Card with Chunky Transport & Chip Controls
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BouncyIconButton(
                            onClick = onSkipPrevious,
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous track",
                            size = 56.dp
                        )

                        BouncyButton(
                            onClick = onTogglePlayPause,
                            leadingIcon = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            text = if (audioState.isPlaying) "Pause" else "Play",
                            modifier = Modifier
                                .widthIn(min = 160.dp)
                                .defaultMinSize(minHeight = 56.dp)
                        )

                        Box(modifier = Modifier.alpha(if (hasQueue) 1f else 0.38f)) {
                            BouncyIconButton(
                                onClick = { if (hasQueue) onSkipNext() },
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = "Next track",
                                size = 56.dp
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BouncyFilterChip(
                            selected = showSyncedLyricsStage,
                            onClick = { showSyncedLyricsStage = !showSyncedLyricsStage },
                            label = when {
                                syncedLyrics.isNotEmpty() -> "Synced Lyrics"
                                plainLyrics.isNotBlank() -> "Lyrics"
                                else -> "Get Synced Lyrics"
                            },
                            leadingIcon = Icons.Rounded.Lyrics
                        )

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
                    itemsIndexed(
                        items = audioState.queue,
                        key = { idx, item -> "q_${idx}_${item.path}" },
                        contentType = { _, _ -> "queue_track" }
                    ) { idx, item ->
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
}

@Composable
private fun SyncedLyricsStage(
    syncedLyrics: List<SyncedLyricLine>,
    plainLyrics: String,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onScanDeviceLyrics: () -> Unit,
    onPickLrcFile: () -> Unit,
    onCloseLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val activeIdx = remember(syncedLyrics, positionMs) {
        syncedLyrics.indexOfLast { it.timeMs <= positionMs + 150L }
    }

    LaunchedEffect(activeIdx) {
        if (syncedLyrics.isNotEmpty() && activeIdx >= 0) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    syncedLyrics.isNotEmpty() -> "Synced Lyrics • Tap line to seek"
                    plainLyrics.isNotBlank() -> "Lyrics"
                    else -> "Get Synchronized Lyrics"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            BouncyIconButton(
                onClick = onCloseLyrics,
                icon = Icons.Rounded.Close,
                contentDescription = "Show cover art",
                size = 32.dp
            )
        }

        if (syncedLyrics.isEmpty() && plainLyrics.isBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "No lyrics loaded for this track yet",
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Scan your device folders for a matching .lrc file or import a .lrc / .txt lyrics file directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                BouncyButton(
                    onClick = onScanDeviceLyrics,
                    leadingIcon = Icons.Rounded.Search,
                    text = "Scan Device for .lrc",
                    modifier = Modifier.fillMaxWidth()
                )
                BouncyButton(
                    onClick = onPickLrcFile,
                    leadingIcon = Icons.Rounded.FileOpen,
                    text = "Import .lrc / Lyrics File",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else if (syncedLyrics.isNotEmpty()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = syncedLyrics,
                    key = { idx, item -> "lyr_${idx}_${item.timeMs}" },
                    contentType = { _, _ -> "lyric_line" }
                ) { idx, line ->
                    val isActive = idx == activeIdx
                    val bg by animateColorAsState(
                        targetValue = if (isActive) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        animationSpec = MotionSpecs.colorSpring(),
                        label = "lyricBg"
                    )
                    val scale by animateFloatAsState(
                        targetValue = if (isActive) 1.02f else 1f,
                        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
                        label = "lyricScale"
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = bg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .clip(RoundedCornerShape(16.dp))
                            .bouncyClick(pressedScale = 0.96f) { onSeekTo(line.timeMs) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = formatPlayerMs(line.timeMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                            Text(
                                text = line.text,
                                style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = plainLyrics,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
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
        targetValue = if (dragFraction >= 0f) 1.32f else 1f,
        animationSpec = MotionSpecs.bouncyPlaySpring(visibilityThreshold = 0.001f),
        label = "seekThumbScale"
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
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
        val barH = 14.dp.toPx()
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
            radius = 12.dp.toPx() * thumbScale,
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
