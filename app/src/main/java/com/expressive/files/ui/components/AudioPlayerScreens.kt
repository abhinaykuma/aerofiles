package com.expressive.files.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.sin

/**
 * Integrated in-app Mini-Player docked cleanly above AeroFiles' bottom navigation bar.
 * Uses AeroFiles' Material 3 color scheme & corner radius so it blends natively with Light, Dark,
 * AMOLED Black, and Dynamic Color themes.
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
    val corner = LocalExpressiveCornerRadius.current.coerceAtMost(24.dp)
    val details = trackDetails?.takeIf { it.path == track.path }
    val hasArtwork = details?.artwork != null

    val baseSurface = MaterialTheme.colorScheme.surfaceContainerHigh
    val tintedSurface = if (hasArtwork) {
        lerp(baseSurface, details!!.palette.accentPill, 0.08f)
    } else {
        baseSurface
    }
    val containerColor by animateColorAsState(
        targetValue = tintedSurface,
        animationSpec = MotionSpecs.colorSpring(),
        label = "miniSurface"
    )

    val title = remember(track.path) { track.name.substringBeforeLast('.') }
    val subtitle = details?.artist
        ?: track.artist
        ?: track.formattedSize

    Surface(
        shape = RoundedCornerShape(corner),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .bouncyClick(pressedScale = 0.98f, onClick = onExpand)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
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
                            modifier = Modifier.size(21.dp)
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

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onTogglePlayPause)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                if (audioState.queue.size > 1) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.88f, onClick = onSkipNext)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next track",
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onStop)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Stop playback",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Subtle progress indicator strip along bottom edge of mini-player
            val progress = (audioState.positionMs.toFloat() / audioState.durationMs.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

/**
 * Integrated full-screen Audio Player matching AeroFiles' Material 3 theme & controls.
 * Only renders functional controls (hides Lyrics when unavailable and Queue when single-track).
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    val playPauseCorner by animateDpAsState(
        targetValue = if (audioState.isPlaying) 22.dp else 38.dp,
        animationSpec = MotionSpecs.dpSpring(),
        label = "playCorner"
    )

    val surfaceAccent = if (details?.artwork != null) {
        lerp(MaterialTheme.colorScheme.surfaceContainerLow, details.palette.accentPill, 0.10f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val bgTop by animateColorAsState(
        targetValue = surfaceAccent,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npBgTop"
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
                .background(
                    Brush.verticalGradient(
                        listOf(bgTop, MaterialTheme.colorScheme.background)
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Header: Collapse + Title + Functional Actions Only
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BouncyIconButton(
                    onClick = onCollapse,
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Minimize player",
                    size = 42.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Now Playing",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = details?.album ?: track.parentPath.substringAfterLast('/').ifBlank { "Device Audio" },
                        style = MaterialTheme.typography.labelSmall,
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
                        size = 42.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }

                BouncyIconButton(
                    onClick = { onOpenTrackDetails(track) },
                    icon = Icons.Rounded.Info,
                    contentDescription = "File details",
                    size = 42.dp
                )

                if (hasQueue) {
                    Spacer(modifier = Modifier.width(6.dp))
                    BouncyIconButton(
                        onClick = { showQueueSheet = true },
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Playing queue",
                        size = 42.dp
                    )
                }
            }

            Spacer(modifier = Modifier.weight(0.9f))

            // Hero Album Cover matching AeroFiles rounded corner radius
            Surface(
                shape = RoundedCornerShape(corner.coerceAtLeast(20.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 300.dp)
                    .aspectRatio(1f)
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
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.secondaryContainer
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier.size(104.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.75f))

            // Track Title, Artist & Audio Format Meta
            Text(
                text = details?.title ?: track.name.substringBeforeLast('.'),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = details?.artist ?: track.artist ?: "Unknown Artist",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            val specsLine = listOfNotNull(
                track.extension.uppercase().takeIf { it.isNotBlank() },
                details?.bitrateKbps?.takeIf { it.isNotBlank() },
                track.formattedSize.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            if (specsLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = specsLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Interactive Animated Wavy Seekbar
            val durationMs = audioState.durationMs.coerceAtLeast(1L)
            val progress = (audioState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

            WavyAudioSeekbar(
                progress = progress,
                isPlaying = audioState.isPlaying,
                waveColor = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                onSeekFraction = { frac ->
                    onSeekTo((frac * durationMs).toLong())
                }
            )

            Spacer(modifier = Modifier.height(4.dp))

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

            Spacer(modifier = Modifier.weight(0.65f))

            // Primary Transport Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onSkipPrevious)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous track",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Surface(
                    shape = RoundedCornerShape(playPauseCorner),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .size(width = 86.dp, height = 74.dp)
                        .clip(RoundedCornerShape(playPauseCorner))
                        .bouncyClick(pressedScale = 0.88f, onClick = onTogglePlayPause)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(72.dp)
                        .alpha(if (hasQueue) 1f else 0.38f)
                        .clip(CircleShape)
                        .bouncyClick(enabled = hasQueue, pressedScale = 0.88f, onClick = onSkipNext)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next track",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.7f))

            // Integrated Bottom Action Dock: Shuffle (when queued) | Repeat | Bookmark
            Surface(
                shape = RoundedCornerShape(corner.coerceAtMost(26.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 320.dp)
            ) {
                Row(
                    modifier = Modifier.padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasQueue) {
                        DockToggleButton(
                            active = audioState.isShuffled,
                            label = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            onClick = onToggleShuffle,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val repeatLabel = when (audioState.repeatMode) {
                        Player.REPEAT_MODE_ALL -> "Repeat All"
                        Player.REPEAT_MODE_ONE -> "Repeat One"
                        else -> "Repeat Off"
                    }
                    DockToggleButton(
                        active = audioState.repeatMode != Player.REPEAT_MODE_OFF,
                        label = repeatLabel,
                        icon = if (audioState.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = repeatLabel,
                        onClick = onCycleRepeat,
                        modifier = Modifier.weight(1f)
                    )
                    DockToggleButton(
                        active = isBookmarked,
                        label = if (isBookmarked) "Bookmarked" else "Bookmark",
                        icon = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "Bookmark audio file",
                        onClick = { onToggleFavorite(track.path) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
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
                                .bouncyClick(pressedScale = 0.97f) {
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
private fun WavyAudioSeekbar(
    progress: Float,
    isPlaying: Boolean,
    waveColor: Color,
    trackColor: Color,
    onSeekFraction: (Float) -> Unit
) {
    var wavePhase by remember { mutableFloatStateOf(0f) }
    var dragFraction by remember { mutableFloatStateOf(-1f) }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            wavePhase += 0.24f
            delay(32L)
        }
    }

    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying) 6.5f else 1.5f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "waveAmp"
    )

    val displayedProgress = if (dragFraction >= 0f) dragFraction else progress

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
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
        val splitX = (size.width * displayedProgress).coerceIn(0f, size.width)

        drawLine(
            color = trackColor,
            start = Offset(splitX, midY),
            end = Offset(size.width, midY),
            strokeWidth = 6f,
            cap = StrokeCap.Round
        )

        if (splitX > 2f) {
            val path = Path()
            path.moveTo(0f, midY)
            var x = 0f
            while (x <= splitX) {
                val edgeTaper = (x / 18f).coerceIn(0f, 1f) * ((splitX - x) / 14f).coerceIn(0f, 1f)
                val y = midY + sin((x * 0.085f) + wavePhase) * amplitude * edgeTaper
                path.lineTo(x, y)
                x += 5f
            }
            drawPath(
                path = path,
                color = waveColor,
                style = Stroke(width = 7f, cap = StrokeCap.Round)
            )
        }

        drawCircle(
            color = waveColor,
            radius = 9.5f,
            center = Offset(splitX, midY)
        )
    }
}

@Composable
private fun DockToggleButton(
    active: Boolean,
    label: String,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        animationSpec = MotionSpecs.colorSpring(),
        label = "dockBtnBg"
    )
    val fg by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = MotionSpecs.colorSpring(),
        label = "dockBtnFg"
    )
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bg,
        contentColor = fg,
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .bouncyClick(pressedScale = 0.92f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
