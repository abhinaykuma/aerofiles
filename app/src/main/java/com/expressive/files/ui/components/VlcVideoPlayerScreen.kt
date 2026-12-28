package com.expressive.files.ui.components

import androidx.core.net.toUri
import com.expressive.files.data.VideoBookmarks
import com.expressive.files.data.videoBookmarkKey
import com.expressive.files.data.videoCheckpoint
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.app.Activity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.util.Rational
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import com.expressive.files.data.DateFormatUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// A codec can initialize successfully, then fail on the first input buffer.
// Keep the retry scoped to this player. Media3 queries codecs on its playback thread.
internal class VideoDecoderFallback {
    @Volatile
    var softwareOnly = false
        private set

    fun retry(errorCode: Int): Boolean {
        if (softwareOnly || (errorCode != PlaybackException.ERROR_CODE_DECODING_FAILED &&
                errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)) return false
        softwareOnly = true
        return true
    }
}

@OptIn(UnstableApi::class)
private enum class VlcAspectMode(val label: String, val resizeMode: Int, val fixedRatio: Float?) {
    BEST_FIT("Best Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT, null),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM, null),
    STRETCH("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL, null),
    RATIO_16_9("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIT, 16f / 9f),
    RATIO_4_3("4:3", AspectRatioFrameLayout.RESIZE_MODE_FIT, 4f / 3f)
}

private enum class VlcOrientationMode(val label: String, val activityFlag: Int) {
    AUTO("Auto", ActivityInfo.SCREEN_ORIENTATION_SENSOR),
    LANDSCAPE("Landscape", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    PORTRAIT("Portrait", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT)
}

private data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

/**
 * Full-screen VLC-inspired Material 3 Media3 Video Player with:
 * - Left vertical swipe brightness + HUD
 * - Right vertical swipe media volume + HUD
 * - Horizontal swipe seek + delta preview
 * - Double-tap -10s / Play-Pause / +10s with spring feedback + Long-press 2.0x boost
 * - Auto-hiding VLC top/bottom control bars, Track Selection, PiP, Screen Lock, Aspect Cycler, Orientation Toggle
 */
@OptIn(UnstableApi::class)
@Composable
fun VlcVideoPlayerScreen(
    file: FileItem,
    identity: String,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val batteryManager = remember { context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val bookmarks = remember(context) { VideoBookmarks(context) }
    val key = remember(identity, file.sizeBytes) { videoBookmarkKey(identity, file.sizeBytes) }
    val fallback = remember(file.path, file.contentUri, key) { VideoDecoderFallback() }
    val exoPlayer = remember(fallback) {
        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val available = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (fallback.softwareOnly && MimeTypes.isVideo(mime)) {
                    available.filter { it.softwareOnly }.ifEmpty { available }
                } else available
            }
        ExoPlayer.Builder(context, renderers).build()
    }

    var isPlaying by remember(exoPlayer) { mutableStateOf(false) }
    val hostView = androidx.compose.ui.platform.LocalView.current
    val videoBounds = remember { android.graphics.Rect() }
    if (isPlaying) {
        DisposableEffect(hostView) {
            val original = hostView.keepScreenOn
            hostView.keepScreenOn = true
            onDispose { hostView.keepScreenOn = original }
        }
    }
    var durationMs by remember { mutableLongStateOf(1L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedFraction by remember { mutableFloatStateOf(0f) }

    fun checkpoint() {
        if (exoPlayer.playbackState == Player.STATE_IDLE) return
        videoCheckpoint(exoPlayer.currentPosition, exoPlayer.duration, exoPlayer.playbackState == Player.STATE_ENDED)
            ?.let { bookmarks.save(key, it) }
    }

    DisposableEffect(lifecycle, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
                checkpoint()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(exoPlayer, file.path, file.contentUri) {
        val (videoUri, subtitleConfigs) = withContext(Dispatchers.IO) {
            val uri = FileOpener.resolveContentUri(context, file)
                ?: if (file.path.startsWith("content://")) file.path.toUri() else Uri.fromFile(File(file.path))
            val subs = findMatchingSubtitles(file.path)
            uri to subs
        }
        val mediaItem = MediaItem.Builder()
            .setUri(videoUri)
            .setSubtitleConfigurations(subtitleConfigs)
            .build()
        val start = withContext(Dispatchers.IO) { bookmarks.read(key) }
        exoPlayer.setMediaItem(mediaItem, start)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (fallback.retry(error.errorCode)) {
                    // Reprepare the same item at its current position, keeping pause state.
                    exoPlayer.prepare()
                } else {
                    onStatusMessage("Couldn’t play this video. Check file access and format.")
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (!playing) checkpoint()
                isPlaying = playing
                val dur = exoPlayer.duration.coerceAtLeast(1L)
                durationMs = dur
                positionMs = exoPlayer.currentPosition.coerceIn(0L, dur)
                bufferedFraction = (exoPlayer.bufferedPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) checkpoint()
                isPlaying = exoPlayer.isPlaying
                val dur = exoPlayer.duration.coerceAtLeast(1L)
                durationMs = dur
                positionMs = exoPlayer.currentPosition.coerceIn(0L, dur)
                bufferedFraction = (exoPlayer.bufferedPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                val dur = exoPlayer.duration.coerceAtLeast(1L)
                durationMs = dur
                positionMs = exoPlayer.currentPosition.coerceIn(0L, dur)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(VlcAspectMode.BEST_FIT) }
    var orientationMode by remember { mutableStateOf(VlcOrientationMode.AUTO) }
    var selectedSpeed by remember { mutableFloatStateOf(1.0f) }
    var isLongPress2x by remember { mutableStateOf(false) }

    var showTrackDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }

    // HUD indicators
    var brightnessPercent by remember { mutableFloatStateOf(-1f) }
    var volumePercent by remember { mutableFloatStateOf(-1f) }
    var seekPreviewMs by remember { mutableLongStateOf(-1L) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }
    var skipFeedbackLabel by remember { mutableStateOf<String?>(null) }
    var hudStamp by remember { mutableLongStateOf(0L) }

    var containerSize by remember { mutableStateOf(IntSize(1080, 1920)) }
    var batteryPct by remember { mutableIntStateOf(100) }
    var clockText by remember { mutableStateOf("12:00") }

    DisposableEffect(exoPlayer) {
        val window = activity?.window
        val prevCutoutMode: Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
            val prev = window.attributes.layoutInDisplayCutoutMode
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            prev
        } else {
            null
        }

        onDispose {
            checkpoint()
            runCatching { exoPlayer.release() }
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            if (window != null) {
                runCatching {
                    WindowCompat.getInsetsController(window, window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && prevCutoutMode != null) {
                        window.attributes = window.attributes.apply {
                            layoutInDisplayCutoutMode = prevCutoutMode
                        }
                    }
                }
            }
        }
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    LaunchedEffect(controlsVisible, isLandscape) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (!controlsVisible || isLandscape) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(orientationMode) {
        activity?.requestedOrientation = orientationMode.activityFlag
    }

    LaunchedEffect(selectedSpeed, isLongPress2x) {
        val activeSpeed = if (isLongPress2x) 2.0f else selectedSpeed
        exoPlayer.playbackParameters = PlaybackParameters(activeSpeed)
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (isPlaying && isActive) {
            delay(5000L)
            checkpoint()
        }
    }

    // Poll playback progress ONLY while actively playing
    LaunchedEffect(exoPlayer, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            val dur = exoPlayer.duration.coerceAtLeast(1L)
            durationMs = dur
            positionMs = exoPlayer.currentPosition.coerceIn(0L, dur)
            bufferedFraction = (exoPlayer.bufferedPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            delay(250L)
        }
    }

    // Update battery & clock only while controls HUD is visible
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) return@LaunchedEffect
        while (isActive) {
            batteryPct = runCatching {
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(100).coerceIn(0, 100)
            clockText = DateFormatUtils.formatClockTime(System.currentTimeMillis())
            delay(15_000L)
        }
    }

    // Auto-hide controls after 3s while playing
    LaunchedEffect(controlsVisible, isPlaying, isLocked, showTrackDialog, showSpeedDialog, hudStamp) {
        if (controlsVisible && isPlaying && !isLocked && !showTrackDialog && !showSpeedDialog) {
            delay(3000L)
            controlsVisible = false
        }
    }

    // Auto-clear transient skip badge & brightness/volume pills
    LaunchedEffect(hudStamp) {
        if (hudStamp > 0L) {
            delay(1100L)
            brightnessPercent = -1f
            volumePercent = -1f
            skipFeedbackLabel = null
        }
    }

    val isInPip = activity?.isInPictureInPictureMode == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                    },
                    onDoubleTap = { offset ->
                        if (isLocked) return@detectTapGestures
                        val w = containerSize.width.toFloat().coerceAtLeast(1f)
                        when {
                            offset.x < w * 0.35f -> {
                                val next = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                exoPlayer.seekTo(next)
                                skipFeedbackLabel = "-10s"
                                hudStamp = System.currentTimeMillis()
                            }
                            offset.x > w * 0.65f -> {
                                val next = (exoPlayer.currentPosition + 10_000L)
                                    .coerceAtMost(exoPlayer.duration.coerceAtLeast(0L))
                                exoPlayer.seekTo(next)
                                skipFeedbackLabel = "+10s"
                                hudStamp = System.currentTimeMillis()
                            }
                            else -> {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                controlsVisible = true
                            }
                        }
                    },
                    onPress = {
                        if (!isLocked) {
                            val longPressJob = try {
                                // Long press threshold: wait slightly if held -> temporary 2.0x boost
                                withTimeoutOrNullOrAwaitRelease(
                                    onLongTriggered = { isLongPress2x = true },
                                    awaitRelease = { tryAwaitRelease() }
                                )
                            } finally {
                                isLongPress2x = false
                            }
                            @Suppress("UNUSED_VARIABLE")
                            val unused = longPressJob
                        }
                    }
                )
            }
            .pointerInput(isLocked, containerSize) {
                if (isLocked) return@pointerInput
                var activeMode = 0 // 0=none, 1=seek, 2=brightness, 3=volume
                var dragStartPosMs = 0L
                var dragAccumSeekMs = 0L
                var currentBright = activity?.window?.attributes?.screenBrightness
                    ?.takeIf { it in 0f..1f } ?: 0.5f
                var volumeAccum = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    activeMode = 0
                    val startX = down.position.x
                    val isLeftHalf = startX < containerSize.width / 2f
                    dragStartPosMs = exoPlayer.currentPosition
                    dragAccumSeekMs = 0L
                    currentBright = activity?.window?.attributes?.screenBrightness
                        ?.takeIf { it in 0f..1f } ?: 0.5f
                    volumeAccum = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                    var totalDx = 0f
                    var totalDy = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break

                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (activeMode == 0 && (abs(totalDx) > 18f || abs(totalDy) > 18f)) {
                            activeMode = when {
                                abs(totalDx) > abs(totalDy) -> 1
                                isLeftHalf -> 2
                                else -> 3
                            }
                        }

                        when (activeMode) {
                            1 -> {
                                change.consume()
                                val widthPx = containerSize.width.toFloat().coerceAtLeast(300f)
                                val deltaMs = ((delta.x / widthPx) * 90_000f).toLong()
                                dragAccumSeekMs += deltaMs
                                val maxDur = exoPlayer.duration.coerceAtLeast(1L)
                                seekPreviewMs = (dragStartPosMs + dragAccumSeekMs).coerceIn(0L, maxDur)
                                seekDeltaMs = seekPreviewMs - dragStartPosMs
                            }
                            2 -> {
                                change.consume()
                                val heightPx = containerSize.height.toFloat().coerceAtLeast(400f)
                                currentBright = (currentBright - (delta.y / (heightPx * 0.7f))).coerceIn(0.02f, 1.0f)
                                activity?.window?.let { win ->
                                    val attrs = win.attributes
                                    attrs.screenBrightness = currentBright
                                    win.attributes = attrs
                                }
                                brightnessPercent = currentBright
                                hudStamp = System.currentTimeMillis()
                            }
                            3 -> {
                                change.consume()
                                val heightPx = containerSize.height.toFloat().coerceAtLeast(400f)
                                volumeAccum = (volumeAccum - (delta.y / (heightPx * 0.65f)) * maxVolume)
                                    .coerceIn(0f, maxVolume.toFloat())
                                val targetInt = volumeAccum.roundToInt().coerceIn(0, maxVolume)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetInt, 0)
                                volumePercent = volumeAccum / maxVolume.toFloat()
                                hudStamp = System.currentTimeMillis()
                            }
                        }
                    }

                    if (activeMode == 1 && seekPreviewMs >= 0L) {
                        exoPlayer.seekTo(seekPreviewMs)
                    }
                    seekPreviewMs = -1L
                    seekDeltaMs = 0L
                }
            }
    ) {
        // Video Surface (fills full horizontal width/height in landscape, respects 16:9 / 4:3 ratios)
        val fixedRatio = aspectMode.fixedRatio
        val surfaceModifier = if (fixedRatio != null) {
            if (isLandscape) {
                Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .aspectRatio(fixedRatio)
            } else {
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .aspectRatio(fixedRatio)
            }
        } else {
            Modifier.fillMaxSize()
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = aspectMode.resizeMode
                }
            },
            update = { pv ->
                if (pv.resizeMode != aspectMode.resizeMode) {
                    pv.resizeMode = aspectMode.resizeMode
                    pv.requestLayout()
                }
            },
            modifier = surfaceModifier.onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                videoBounds.set(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
            }
        )

        if (!isInPip) {
            // Left Brightness Pill HUD
            AnimatedVisibility(
                visible = brightnessPercent >= 0f,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
            ) {
                VerticalHudPill(
                    fraction = brightnessPercent.coerceIn(0f, 1f),
                    icon = when {
                        brightnessPercent > 0.66f -> Icons.Rounded.BrightnessHigh
                        brightnessPercent > 0.33f -> Icons.Rounded.BrightnessMedium
                        else -> Icons.Rounded.BrightnessLow
                    },
                    label = "${(brightnessPercent * 100f).roundToInt()}%"
                )
            }

            // Right Volume Pill HUD
            AnimatedVisibility(
                visible = volumePercent >= 0f,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp)
            ) {
                VerticalHudPill(
                    fraction = volumePercent.coerceIn(0f, 1f),
                    icon = if (volumePercent <= 0.01f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "${(volumePercent * 100f).roundToInt()}%"
                )
            }

            // Horizontal Seek Preview Center HUD
            AnimatedVisibility(
                visible = seekPreviewMs >= 0L,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier.align(Alignment.Center)
            ) {
                val sign = if (seekDeltaMs >= 0L) "+" else "-"
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    contentColor = Color.White
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = formatClock(seekPreviewMs.coerceAtLeast(0L)),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "($sign${formatClock(abs(seekDeltaMs))})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Double-Tap Skip Ripple Badge
            AnimatedVisibility(
                visible = skipFeedbackLabel != null,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier
                    .align(
                        if (skipFeedbackLabel == "-10s") Alignment.CenterStart else Alignment.CenterEnd
                    )
                    .padding(horizontal = 44.dp)
            ) {
                val scale by animateFloatAsState(
                    targetValue = if (skipFeedbackLabel != null) 1.08f else 0.85f,
                    animationSpec = spring(dampingRatio = 0.5f, stiffness = 400f),
                    label = "skipPulse"
                )
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.65f),
                    contentColor = Color.White,
                    modifier = Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (skipFeedbackLabel == "-10s") Icons.Rounded.Replay10 else Icons.Rounded.Forward10,
                            contentDescription = null
                        )
                        Text(skipFeedbackLabel.orEmpty(), fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Temporary 2.0x Hold Speed Pill
            AnimatedVisibility(
                visible = isLongPress2x,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 66.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.72f),
                    contentColor = Color.White
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("2.0x Speed", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Top VLC Control Bar
            AnimatedVisibility(
                visible = controlsVisible && !isLocked,
                enter = MotionSpecs.BouncyEnter,
                exit = MotionSpecs.BouncyExit,
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.80f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BouncyIconButton(
                        onClick = onDismiss,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                        size = 42.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.name,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryStd,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "$batteryPct% • $clockText",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    BouncyIconButton(
                        onClick = { showTrackDialog = true },
                        icon = Icons.Rounded.Subtitles,
                        contentDescription = "Audio and Subtitle tracks",
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                        size = 40.dp
                    )

                    BouncyIconButton(
                        onClick = {
                            val params = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 9))
                                .apply {
                                    if (!videoBounds.isEmpty) setSourceRectHint(videoBounds)
                                    // PiP remains an explicit action, including when the user presses Home.
                                    if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(false)
                                }
                                .build()
                            val ok = runCatching { activity?.enterPictureInPictureMode(params) == true }
                                .getOrDefault(false)
                            if (!ok) onStatusMessage("Picture-in-Picture unavailable")
                        },
                        icon = Icons.Rounded.PictureInPictureAlt,
                        contentDescription = "Picture in Picture",
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                        size = 40.dp
                    )
                }
            }

            // Center-Left Screen Lock Button (always visible briefly on tap even when locked)
            AnimatedVisibility(
                visible = controlsVisible,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp)
            ) {
                BouncyIconButton(
                    onClick = {
                        isLocked = !isLocked
                        controlsVisible = true
                    },
                    icon = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (isLocked) "Unlock screen" else "Lock screen",
                    containerColor = if (isLocked) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.56f),
                    contentColor = if (isLocked) MaterialTheme.colorScheme.onPrimary else Color.White,
                    size = 44.dp
                )
            }

            // Bottom VLC Control Bar (safe against navigation bars, gesture pill & landscape cutouts)
            AnimatedVisibility(
                visible = controlsVisible && !isLocked,
                enter = MotionSpecs.BouncyEnter,
                exit = MotionSpecs.BouncyExit,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(
                            horizontal = if (isLandscape) 20.dp else 14.dp,
                            vertical = if (isLandscape) 8.dp else 12.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 8.dp)
                ) {
                    // Inline Time + Buffered Precision Seekbar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatClock(positionMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.24f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(bufferedFraction)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.45f))
                                )
                            }
                            Slider(
                                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                onValueChange = { frac ->
                                    val target = (frac * durationMs).toLong()
                                    positionMs = target
                                    exoPlayer.seekTo(target)
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.Transparent
                                )
                            )
                        }

                        Text(
                            text = if (showRemainingTime) "-${formatClock((durationMs - positionMs).coerceAtLeast(0L))}"
                            else formatClock(durationMs),
                            color = Color.White.copy(alpha = 0.88f),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .bouncyClick(pressedScale = 0.92f) { showRemainingTime = !showRemainingTime }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }

                    if (isLandscape) {
                        // Single sleek horizontal bar for landscape (fits comfortably without vertical crowding)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                VlcToolChip(
                                    icon = Icons.Rounded.Speed,
                                    label = "${selectedSpeed}x",
                                    onClick = { showSpeedDialog = true }
                                )
                                VlcToolChip(
                                    icon = Icons.Rounded.Subtitles,
                                    label = "Tracks",
                                    onClick = { showTrackDialog = true }
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BouncyIconButton(
                                    onClick = {
                                        exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                    },
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "Skip back 10 seconds",
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    contentColor = Color.White,
                                    size = 38.dp
                                )
                                BouncyIconButton(
                                    onClick = {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    },
                                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    size = 46.dp
                                )
                                BouncyIconButton(
                                    onClick = {
                                        val next = (exoPlayer.currentPosition + 10_000L)
                                            .coerceAtMost(exoPlayer.duration.coerceAtLeast(0L))
                                        exoPlayer.seekTo(next)
                                    },
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "Skip forward 10 seconds",
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    contentColor = Color.White,
                                    size = 38.dp
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VlcToolChip(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = aspectMode.label,
                                    onClick = {
                                        val all = VlcAspectMode.entries
                                        aspectMode = all[(all.indexOf(aspectMode) + 1) % all.size]
                                        onStatusMessage("Aspect: ${aspectMode.label}")
                                    }
                                )
                                BouncyIconButton(
                                    onClick = {
                                        val all = VlcOrientationMode.entries
                                        orientationMode = all[(all.indexOf(orientationMode) + 1) % all.size]
                                        onStatusMessage("Orientation: ${orientationMode.label}")
                                    },
                                    icon = Icons.Rounded.ScreenRotation,
                                    contentDescription = "Toggle screen orientation",
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    contentColor = Color.White,
                                    size = 38.dp
                                )
                            }
                        }
                    } else {
                        // Two spacious rows in Portrait so buttons never crush horizontally or clip off-screen
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BouncyIconButton(
                                onClick = {
                                    exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                },
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Skip back 10 seconds",
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = Color.White,
                                size = 44.dp
                            )
                            Spacer(modifier = Modifier.width(18.dp))
                            BouncyIconButton(
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                },
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                size = 54.dp
                            )
                            Spacer(modifier = Modifier.width(18.dp))
                            BouncyIconButton(
                                onClick = {
                                    val next = (exoPlayer.currentPosition + 10_000L)
                                        .coerceAtMost(exoPlayer.duration.coerceAtLeast(0L))
                                    exoPlayer.seekTo(next)
                                },
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Skip forward 10 seconds",
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = Color.White,
                                size = 44.dp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VlcToolChip(
                                icon = Icons.Rounded.Speed,
                                label = "${selectedSpeed}x",
                                onClick = { showSpeedDialog = true }
                            )
                            VlcToolChip(
                                icon = Icons.Rounded.AspectRatio,
                                label = aspectMode.label,
                                onClick = {
                                    val all = VlcAspectMode.entries
                                    aspectMode = all[(all.indexOf(aspectMode) + 1) % all.size]
                                    onStatusMessage("Aspect: ${aspectMode.label}")
                                }
                            )
                            VlcToolChip(
                                icon = Icons.Rounded.ScreenRotation,
                                label = orientationMode.label,
                                onClick = {
                                    val all = VlcOrientationMode.entries
                                    orientationMode = all[(all.indexOf(orientationMode) + 1) % all.size]
                                    onStatusMessage("Orientation: ${orientationMode.label}")
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback Speed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    speeds.forEach { spd ->
                        val active = spd == selectedSpeed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .bouncyClick {
                                    selectedSpeed = spd
                                    showSpeedDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${spd}x", fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                            if (active) Icon(Icons.Rounded.Check, contentDescription = null)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Close") }
            }
        )
    }

    if (showTrackDialog) {
        TrackSelectionDialog(
            tracks = exoPlayer.currentTracks,
            onSelectTrack = { trackType, opt ->
                val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                if (opt == null) {
                    paramsBuilder.setTrackTypeDisabled(trackType, true)
                } else {
                    paramsBuilder.setTrackTypeDisabled(trackType, false)
                    val grp = exoPlayer.currentTracks.groups.getOrNull(opt.groupIndex)
                    if (grp != null) {
                        paramsBuilder.setOverrideForType(
                            TrackSelectionOverride(grp.mediaTrackGroup, listOf(opt.trackIndex))
                        )
                    }
                }
                exoPlayer.trackSelectionParameters = paramsBuilder.build()
                showTrackDialog = false
            },
            onDismiss = { showTrackDialog = false }
        )
    }
}

@Composable
private fun VerticalHudPill(
    fraction: Float,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.68f),
        contentColor = Color.White,
        modifier = Modifier.width(56.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(120.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.25f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction.coerceIn(0f, 1f))
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun VlcToolChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = 0.16f),
        contentColor = Color.White,
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .bouncyClick(pressedScale = 0.92f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TrackSelectionDialog(
    tracks: Tracks,
    onSelectTrack: (trackType: Int, option: TrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val audioTracks = remember(tracks) { extractTrackOptions(tracks, C.TRACK_TYPE_AUDIO) }
    val subtitleTracks = remember(tracks) { extractTrackOptions(tracks, C.TRACK_TYPE_TEXT) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio & Subtitles") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "hdr_audio", contentType = "section_hdr") {
                    Text("Audio Tracks", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (audioTracks.isEmpty()) {
                    item(key = "empty_audio", contentType = "empty_opt") {
                        Text("Default audio track", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    items(
                        items = audioTracks,
                        key = { "aud_${it.groupIndex}_${it.trackIndex}" },
                        contentType = { "track_opt" }
                    ) { opt ->
                        TrackChoiceRow(opt.label, opt.selected) { onSelectTrack(C.TRACK_TYPE_AUDIO, opt) }
                    }
                }

                item(key = "hdr_subs", contentType = "section_hdr") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Subtitles (.srt / .vtt / embedded)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                item(key = "sub_off", contentType = "track_opt") {
                    val noneSelected = subtitleTracks.none { it.selected }
                    TrackChoiceRow("Off (No Subtitles)", noneSelected) { onSelectTrack(C.TRACK_TYPE_TEXT, null) }
                }
                items(
                    items = subtitleTracks,
                    key = { "sub_${it.groupIndex}_${it.trackIndex}" },
                    contentType = { "track_opt" }
                ) { opt ->
                    TrackChoiceRow(opt.label, opt.selected) { onSelectTrack(C.TRACK_TYPE_TEXT, opt) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun TrackChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(UnstableApi::class)
private fun extractTrackOptions(tracks: Tracks, trackType: Int): List<TrackOption> {
    val result = mutableListOf<TrackOption>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type == trackType) {
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }
                val label = listOfNotNull(
                    fmt.label?.takeIf { it.isNotBlank() },
                    lang?.uppercase(Locale.US)
                ).joinToString(" • ").ifBlank {
                    if (trackType == C.TRACK_TYPE_AUDIO) "Audio Track ${result.size + 1}"
                    else "Subtitle ${result.size + 1}"
                }
                result += TrackOption(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    label = label,
                    selected = group.isTrackSelected(tIdx)
                )
            }
        }
    }
    return result
}

private fun findMatchingSubtitles(videoPath: String): List<MediaItem.SubtitleConfiguration> {
    if (videoPath.startsWith("content://")) return emptyList()
    val videoFile = File(videoPath)
    val parent = videoFile.parentFile ?: return emptyList()
    if (!parent.exists() || !parent.canRead()) return emptyList()
    val base = videoFile.nameWithoutExtension
    return listOf(
        File(parent, "$base.srt") to MimeTypes.APPLICATION_SUBRIP,
        File(parent, "$base.vtt") to MimeTypes.TEXT_VTT
    ).filter { (f, _) -> f.exists() && f.isFile }.map { (subFile, mime) ->
        MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subFile))
            .setMimeType(mime)
            .setLanguage("und")
            .setLabel(subFile.name)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
    }
}

private suspend fun withTimeoutOrNullOrAwaitRelease(
    onLongTriggered: () -> Unit,
    awaitRelease: suspend () -> Boolean
) {
    coroutineScope {
        var released = false
        val timer = launch {
            delay(360L)
            if (!released) onLongTriggered()
        }
        try {
            awaitRelease()
        } finally {
            released = true
            timer.cancel()
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
