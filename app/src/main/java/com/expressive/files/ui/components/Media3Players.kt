package com.expressive.files.ui.components

import android.content.ComponentName
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.service.PlaybackService
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.sin

/**
 * Media3 (ExoPlayer) Video Player supporting MP4, MKV, WEBM, MOV, 3GP.
 */
@OptIn(UnstableApi::class)
@Composable
fun Media3VideoPlayer(file: FileItem) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current

    val exoPlayer = remember(file.path, file.contentUri) {
        ExoPlayer.Builder(context).build()
    }

    LaunchedEffect(exoPlayer, file.path, file.contentUri) {
        val uri = withContext(Dispatchers.IO) {
            FileOpener.resolveContentUri(context, file)
                ?: if (file.path.startsWith("content://")) Uri.parse(file.path) else Uri.fromFile(File(file.path))
        }
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Surface(
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxSize()
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(corner))
        )
    }
}

/**
 * PixelPlayer-inspired Media3 Audio Player connected to PlaybackService (MediaSessionService)
 * for background playback & lock-screen notification controls, with a wavy progress visualizer.
 */
@Composable
fun Media3AudioPlayer(file: FileItem) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current

    var resolvedUri by remember(file.path, file.contentUri) { mutableStateOf<Uri?>(null) }
    var controller by remember { mutableStateOf<Player?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var wavePhase by remember { mutableStateOf(0f) }

    LaunchedEffect(file.path, file.contentUri) {
        resolvedUri = withContext(Dispatchers.IO) {
            FileOpener.resolveContentUri(context, file)
                ?: if (file.path.startsWith("content://")) Uri.parse(file.path) else Uri.fromFile(File(file.path))
        }
    }

    DisposableEffect(file.path, file.contentUri) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val mc = runCatching { future.get() }.getOrNull()
            if (mc != null) {
                controller = mc
                isPlaying = mc.isPlaying
                durationMs = mc.duration.coerceAtLeast(1L)
                positionMs = mc.currentPosition.coerceAtLeast(0L)
            }
        }, context.mainExecutor)

        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }

    LaunchedEffect(controller, resolvedUri) {
        val mc = controller ?: return@LaunchedEffect
        val uri = resolvedUri ?: return@LaunchedEffect
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(file.name.substringBeforeLast('.'))
                    .setArtist("AeroFiles Audio")
                    .build()
            )
            .build()
        mc.setMediaItem(item)
        mc.prepare()
        mc.play()
        isPlaying = mc.isPlaying
    }

    DisposableEffect(controller) {
        val p = controller
        if (p == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    durationMs = p.duration.coerceAtLeast(1L)
                    positionMs = p.currentPosition.coerceAtLeast(0L)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    isPlaying = p.isPlaying
                    durationMs = p.duration.coerceAtLeast(1L)
                    positionMs = p.currentPosition.coerceAtLeast(0L)
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int
                ) {
                    durationMs = p.duration.coerceAtLeast(1L)
                    positionMs = p.currentPosition.coerceAtLeast(0L)
                }
            }
            p.addListener(listener)
            onDispose {
                p.removeListener(listener)
            }
        }
    }

    // Poll progress & animate wave ONLY while playing
    LaunchedEffect(controller, isPlaying, file.path) {
        val p = controller ?: return@LaunchedEffect
        durationMs = p.duration.coerceAtLeast(1L)
        positionMs = p.currentPosition.coerceAtLeast(0L)
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            durationMs = p.duration.coerceAtLeast(1L)
            positionMs = p.currentPosition.coerceAtLeast(0L)
            wavePhase += 0.35f
            delay(120L)
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .clip(RoundedCornerShape(corner))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(52.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = file.name.substringBeforeLast('.'),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${file.sizeLabel} • Background playback active",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(22.dp))

                // PixelPlayer-inspired wavy progress indicator
                val progress = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                ) {
                    val midY = size.height / 2f
                    val splitX = size.width * progress
                    drawLine(
                        color = trackColor,
                        start = Offset(splitX, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 6f,
                        cap = StrokeCap.Round
                    )
                    if (splitX > 2f) {
                        val path = Path()
                        var x = 0f
                        path.moveTo(0f, midY)
                        while (x <= splitX) {
                            val amp = if (isPlaying) 7f else 2f
                            val y = midY + sin((x * 0.08f) + wavePhase) * amp
                            path.lineTo(x, y)
                            x += 6f
                        }
                        drawPath(
                            path = path,
                            color = primaryColor,
                            style = Stroke(width = 7f, cap = StrokeCap.Round)
                        )
                    }
                }

                Slider(
                    value = progress,
                    onValueChange = { frac ->
                        val target = (frac * durationMs).toLong()
                        positionMs = target
                        controller?.seekTo(target)
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatAudioMs(positionMs), style = MaterialTheme.typography.labelMedium)
                    Text(formatAudioMs(durationMs), style = MaterialTheme.typography.labelMedium)
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    BouncyIconButton(
                        onClick = {
                            controller?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }
                        },
                        icon = Icons.Rounded.Replay10,
                        contentDescription = "Rewind 10s",
                        size = 52.dp
                    )
                    BouncyFab(
                        onClick = {
                            controller?.let {
                                if (it.isPlaying) it.pause() else it.play()
                            }
                        },
                        icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        label = if (isPlaying) "Pause" else "Play"
                    )
                    BouncyIconButton(
                        onClick = {
                            controller?.let {
                                it.seekTo((it.currentPosition + 10_000L).coerceAtMost(durationMs))
                            }
                        },
                        icon = Icons.Rounded.Forward10,
                        contentDescription = "Forward 10s",
                        size = 52.dp
                    )
                }
            }
        }
    }
}

private fun formatAudioMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
