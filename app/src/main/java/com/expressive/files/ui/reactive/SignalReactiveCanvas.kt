package com.expressive.files.ui.reactive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Audio-reactive waveform Canvas synchronized to Media3 playback position & activity.
 *
 * Bar heights and soft ambient glow react continuously via spring interpolation (`stiffness = 500f`,
 * `dampingRatio = 0.75f`) driven directly by Media3 playback state rather than fixed loop timers.
 */
@Composable
fun AudioReactiveWaveformBar(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    barCount: Int = 28,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    amplitudeHint: Float = if (isPlaying) 0.85f else 0.18f
) {
    val progress = (positionMs.toFloat() / durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    val bars = barCount.coerceIn(12, 48)
    val energyAnim = remember { Animatable(0.18f) }

    LaunchedEffect(isPlaying, positionMs / 180L, amplitudeHint) {
        val pulse = if (isPlaying) {
            val phase = (positionMs % 3600L) / 3600f * (2f * PI.toFloat())
            (0.62f + 0.35f * abs(sin(phase)) * amplitudeHint).coerceIn(0.25f, 1f)
        } else {
            0.18f
        }
        energyAnim.animateTo(
            targetValue = pulse,
            animationSpec = spring(
                dampingRatio = 0.75f,
                stiffness = 500f
            )
        )
    }

    val phaseRad = (positionMs / 240f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val liveEnergy = energyAnim.value
        val spacing = size.width / bars
        val barWidth = (spacing * 0.56f).coerceAtLeast(3f)
        val centerY = size.height / 2f

        for (i in 0 until bars) {
            val barRatio = i.toFloat() / bars.toFloat()
            val envelope = sin((barRatio * PI).toFloat()).coerceAtLeast(0.25f)
            val wave = if (isPlaying) {
                0.38f + 0.62f * abs(sin(phaseRad + i * 0.65f))
            } else {
                0.35f + 0.15f * sin(i * 0.8f)
            }
            val barH = (size.height * 0.86f * wave * liveEnergy * envelope).coerceIn(4f, size.height)
            val left = i * spacing + (spacing - barWidth) / 2f
            val top = centerY - barH / 2f
            val played = barRatio <= progress

            if (played && isPlaying) {
                drawRoundRect(
                    color = activeColor.copy(alpha = 0.22f * liveEnergy),
                    topLeft = Offset(left - 2f, top - 2f),
                    size = Size(barWidth + 4f, barH + 4f),
                    cornerRadius = CornerRadius(barWidth, barWidth)
                )
            }
            drawRoundRect(
                color = if (played) activeColor else inactiveColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/**
 * Speed-reactive fluid progress Canvas for live transfers.
 *
 * Wave amplitude responds smoothly to live throughput (`MB/s` derived from [speedBytesPerSec]) via
 * spring physics and flattens back cleanly to a level bar when paused or finished.
 */
@Composable
fun TransferFluidProgress(
    fraction: Float,
    speedBytesPerSec: Long,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest
) {
    val clampedProgress = fraction.coerceIn(0f, 1f)
    val speedMbps = (speedBytesPerSec.toFloat() / (1024f * 1024f)).coerceIn(0f, 120f)

    val progressAnim = remember { Animatable(clampedProgress) }
    val waveAmpAnim = remember { Animatable(0f) }

    LaunchedEffect(clampedProgress) {
        progressAnim.animateTo(
            targetValue = clampedProgress,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f)
        )
    }

    LaunchedEffect(isPaused, clampedProgress, speedMbps) {
        val targetAmp = if (isPaused || clampedProgress >= 0.999f || speedBytesPerSec <= 0L) {
            0f
        } else {
            (0.28f + (speedMbps / 45f)).coerceIn(0.28f, 1.0f)
        }
        waveAmpAnim.animateTo(
            targetValue = targetAmp,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f)
        )
    }

    val phase = (clampedProgress * 42f + speedMbps * 0.4f)
    val wavePath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val amplitudeFactor = waveAmpAnim.value
        val filledFraction = progressAnim.value
        val midY = size.height / 2f
        val strokePx = (size.height * 0.56f).coerceAtLeast(4f)

        // Track background
        drawLine(
            color = trackColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )

        val fillWidth = (size.width * filledFraction).coerceIn(0f, size.width)
        if (fillWidth > 1f) {
            if (amplitudeFactor <= 0.04f) {
                drawLine(
                    color = activeColor,
                    start = Offset(0f, midY),
                    end = Offset(fillWidth, midY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
            } else {
                val maxWavePx = (size.height * 0.28f) * amplitudeFactor
                wavePath.rewind()
                wavePath.moveTo(0f, midY)
                val step = 10f
                var x = 0f
                while (x <= fillWidth) {
                    val edgeTaper = sin(((x / fillWidth) * PI).toFloat()).coerceIn(0.2f, 1f)
                    val y = midY + sin((x * 0.08f) + phase) * maxWavePx * edgeTaper
                    wavePath.lineTo(x, y)
                    x += step
                }
                drawPath(
                    path = wavePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(activeColor.copy(alpha = 0.85f), activeColor)
                    ),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
    }
}
