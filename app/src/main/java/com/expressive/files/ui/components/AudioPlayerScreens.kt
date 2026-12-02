package com.expressive.files.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.expressive.files.data.AudioPlaybackState
import com.expressive.files.data.FileItem
import com.expressive.files.service.AudioPaletteColors
import com.expressive.files.service.AudioTrackDetails
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.ExpressiveRadius
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.sin

/**
 * PixelPlayer-inspired persistent Mini-Player pill docked above bottom navigation bar.
 */
@Composable
fun AudioMiniPlayerBar(
    audioState: AudioPlaybackState,
    trackDetails: AudioTrackDetails?,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = audioState.currentTrack ?: return
    val palette = if (trackDetails?.path == track.path) trackDetails.palette else AudioPaletteColors()

    val containerColor by animateColorAsState(
        targetValue = palette.backdrop,
        animationSpec = MotionSpecs.colorSpring(),
        label = "miniBg"
    )
    val accentColor by animateColorAsState(
        targetValue = palette.accentPill,
        animationSpec = MotionSpecs.colorSpring(),
        label = "miniAccent"
    )
    val onAccentColor by animateColorAsState(
        targetValue = palette.onAccentPill,
        animationSpec = MotionSpecs.colorSpring(),
        label = "miniOnAccent"
    )

    val title = remember(track.path) { track.name.substringBeforeLast('.') }
    val subtitle = trackDetails?.takeIf { it.path == track.path }?.artist
        ?: track.artist
        ?: track.formattedSize

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        contentColor = Color.White,
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .bouncyClick(pressedScale = 0.97f, onClick = onExpand)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val art = trackDetails?.takeIf { it.path == track.path }?.artwork
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(palette.pillContainer),
                contentAlignment = Alignment.Center
            ) {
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
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                shape = CircleShape,
                color = accentColor,
                contentColor = onAccentColor,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .bouncyClick(pressedScale = 0.88f, onClick = onTogglePlayPause)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            Surface(
                shape = CircleShape,
                color = palette.pillContainer,
                contentColor = Color.White,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .bouncyClick(pressedScale = 0.88f, onClick = onSkipNext)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full-screen PixelPlayer-inspired Now Playing interface with dynamic artwork tinting,
 * interactive wavy seekbar, morphing Play/Pause squircle, Shuffle/Repeat/Favorite capsule,
 * Queue sheet, and Lyrics / ID3 metadata inspector sheet.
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
    onSelectQueueIndex: (Int) -> Unit
) {
    val track = audioState.currentTrack ?: return
    val details = trackDetails?.takeIf { it.path == track.path }
    val palette = details?.palette ?: AudioPaletteColors()
    val isFavorite = track.path in bookmarks

    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }

    BackHandler(onBack = onCollapse)

    val bgColor by animateColorAsState(
        targetValue = palette.backdrop,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npBg"
    )
    val pillBg by animateColorAsState(
        targetValue = palette.pillContainer,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npPill"
    )
    val dockBg by animateColorAsState(
        targetValue = palette.bottomDock,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npDock"
    )
    val accentBg by animateColorAsState(
        targetValue = palette.accentPill,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npAccent"
    )
    val onAccent by animateColorAsState(
        targetValue = palette.onAccentPill,
        animationSpec = MotionSpecs.colorSpring(),
        label = "npOnAccent"
    )

    val playPauseCorner by animateDpAsState(
        targetValue = if (audioState.isPlaying) 24.dp else 38.dp,
        animationSpec = MotionSpecs.dpSpring(),
        label = "playCorner"
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(56f),
        color = bgColor,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top App Header: Collapse + "Now Playing" + Lyrics/Info + Queue
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = pillBg,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onCollapse)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.94f),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = pillBg,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .bouncyClick(pressedScale = 0.88f) { showLyricsSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Lyrics and track info",
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = pillBg,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .bouncyClick(pressedScale = 0.88f) { showQueueSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Up next queue",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.9f))

            // Hero Rounded Album Cover
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = pillBg,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 310.dp)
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
                                    listOf(pillBg, dockBg)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = accentBg.copy(alpha = 0.85f),
                            modifier = Modifier.size(110.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.75f))

            // Centered Track Title & Artist
            Text(
                text = details?.title ?: track.name.substringBeforeLast('.'),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = details?.artist ?: track.artist ?: track.album ?: "Unknown Artist",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Interactive Animated Wavy Seekbar
            val durationMs = audioState.durationMs.coerceAtLeast(1L)
            val progress = (audioState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

            WavyAudioSeekbar(
                progress = progress,
                isPlaying = audioState.isPlaying,
                waveColor = accentBg,
                trackColor = Color.White.copy(alpha = 0.25f),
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
                    color = Color.White.copy(alpha = 0.85f)
                )
                Text(
                    text = formatPlayerMs(durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }

            Spacer(modifier = Modifier.weight(0.65f))

            // Big Expressive Transport Row: Previous + Morphing Play/Pause + Next
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = pillBg,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onSkipPrevious)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous track",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Surface(
                    shape = RoundedCornerShape(playPauseCorner),
                    color = accentBg,
                    contentColor = onAccent,
                    modifier = Modifier
                        .size(width = 84.dp, height = 76.dp)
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
                    color = pillBg,
                    contentColor = Color.White,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .bouncyClick(pressedScale = 0.88f, onClick = onSkipNext)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next track",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.7f))

            // Bottom 3-Button Capsule: Shuffle | Repeat | Favorite
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = dockBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 310.dp)
            ) {
                Row(
                    modifier = Modifier.padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockToggleButton(
                        active = audioState.isShuffled,
                        activeBg = accentBg,
                        inactiveBg = pillBg.copy(alpha = 0.55f),
                        activeTint = onAccent,
                        inactiveTint = Color.White.copy(alpha = 0.90f),
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        onClick = onToggleShuffle,
                        modifier = Modifier.weight(1f)
                    )
                    DockToggleButton(
                        active = audioState.repeatMode != Player.REPEAT_MODE_OFF,
                        activeBg = accentBg,
                        inactiveBg = pillBg.copy(alpha = 0.55f),
                        activeTint = onAccent,
                        inactiveTint = Color.White.copy(alpha = 0.90f),
                        icon = if (audioState.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Repeat",
                        onClick = onCycleRepeat,
                        modifier = Modifier.weight(1f)
                    )
                    DockToggleButton(
                        active = isFavorite,
                        activeBg = accentBg,
                        inactiveBg = pillBg.copy(alpha = 0.55f),
                        activeTint = onAccent,
                        inactiveTint = Color.White.copy(alpha = 0.90f),
                        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        onClick = { onToggleFavorite(track.path) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    if (showQueueSheet) {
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
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLyricsSheet) {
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
                Text("Lyrics & Track Details", style = MaterialTheme.typography.titleLarge)

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (details?.lyrics != null) "Lyrics" else "Lyrics Not Embedded",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = details?.lyrics ?: "No synced .lrc file or ID3 USLT lyrics found for this audio file.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Audio Specs", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Artist: ${details?.artist ?: track.artist ?: "Unknown"}", style = MaterialTheme.typography.bodyMedium)
                        Text("Album: ${details?.album ?: track.album ?: "Unknown"}", style = MaterialTheme.typography.bodyMedium)
                        val codecMeta = listOfNotNull(
                            track.extension.uppercase(),
                            details?.bitrateKbps?.takeIf { it.isNotBlank() },
                            details?.sampleRateHz?.takeIf { it.isNotBlank() },
                            track.formattedSize
                        ).joinToString(" • ")
                        Text("Format: $codecMeta", style = MaterialTheme.typography.bodyMedium)
                    }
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

        // Straight remaining track
        drawLine(
            color = trackColor,
            start = Offset(splitX, midY),
            end = Offset(size.width, midY),
            strokeWidth = 6f,
            cap = StrokeCap.Round
        )

        // Animated sine-wave played segment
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

        // Thumb dot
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
    activeBg: Color,
    inactiveBg: Color,
    activeTint: Color,
    inactiveTint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (active) activeBg else inactiveBg,
        contentColor = if (active) activeTint else inactiveTint,
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(18.dp))
            .bouncyClick(pressedScale = 0.90f, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(22.dp))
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
