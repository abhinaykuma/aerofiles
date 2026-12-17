package com.expressive.files.ui.reactive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tracks each nested scroll step once and returns the card tilt to rest with a spring. */
@Stable
class ReactiveScrollController(
    private val scope: CoroutineScope,
    private val maxCollapsePx: Float = 160f,
    private val clockNanos: () -> Long = System::nanoTime
) : NestedScrollConnection {

    private var _scrollOffset by mutableFloatStateOf(0f)
    val scrollOffset: Float get() = _scrollOffset

    private var _scrollVelocity by mutableFloatStateOf(0f)
    val scrollVelocity: Float get() = _scrollVelocity

    var isScrollingDown: Boolean by mutableStateOf(false)
        private set

    private val tiltAnim = Animatable(0f)
    private var settleJob: Job? = null

    /** Current spring-smoothed tilt angle in `[-3f..3f]` degrees, read in `graphicsLayer`. */
    val tiltDegrees: Float
        get() = if (returning) tiltAnim.value else (_scrollVelocity / 1600f).coerceIn(-3f, 3f)

    /** 1:1 normalized header collapse progress in `[0f..1f]` driven directly by scroll offset. */
    val collapseFraction: Float
        get() = (collapseOffsetPx / maxCollapsePx.coerceAtLeast(1f)).coerceIn(0f, 1f)

    private var collapseOffsetPx by mutableFloatStateOf(0f)

    private var lastSample: Long? = null
    private var returning by mutableStateOf(false)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val dy = available.y
        if (dy == 0f) return Offset.Zero
        isScrollingDown = dy < 0f
        _scrollOffset = (_scrollOffset - dy).coerceAtLeast(0f)
        collapseOffsetPx = (collapseOffsetPx - dy).coerceIn(0f, maxCollapsePx)

        val now = clockNanos()
        val elapsed = lastSample?.let { now - it }
        lastSample = now
        if (elapsed != null && elapsed in 1_000_000L..75_000_000L) {
            val speed = (-dy * 1_000_000_000f / elapsed).coerceIn(-4800f, 4800f)
            // A time-based filter keeps tilt consistent as the display changes cadence.
            val blend = elapsed / (elapsed + 28_000_000f)
            _scrollVelocity += (speed - _scrollVelocity) * blend
        } else if (elapsed == null || elapsed > 75_000_000L) {
            _scrollVelocity = 0f
        }
        scheduleSettle()
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        _scrollVelocity = (-available.y).coerceIn(-4800f, 4800f)
        isScrollingDown = _scrollVelocity > 0f
        lastSample = clockNanos()
        scheduleSettle()
        return Velocity.Zero
    }

    // One idle watcher per gesture. Do not launch/cancel coroutines for each scroll delta.
    private fun scheduleSettle() {
        if (!returning && settleJob?.isActive == true) return
        settleJob?.cancel()
        returning = false
        settleJob = scope.launch {
            do {
                val sample = lastSample
                delay(75L)
            } while (sample != lastSample)
            tiltAnim.snapTo(tiltDegrees)
            returning = true
            lastSample = null
            _scrollVelocity = 0f
            tiltAnim.animateTo(0f, animationSpec = SpringSettleSpec)
            returning = false
        }
    }

    companion object {
        private val SpringSettleSpec = spring<Float>(
            dampingRatio = 0.76f,
            stiffness = 360f,
            visibilityThreshold = 0.005f
        )
    }
}

@Composable
fun rememberReactiveScrollController(maxCollapsePx: Float = 160f): ReactiveScrollController {
    val scope = rememberCoroutineScope()
    return remember(scope, maxCollapsePx) {
        ReactiveScrollController(scope = scope, maxCollapsePx = maxCollapsePx)
    }
}

/**
 * Tilts/scales cards proportionally to real-time scroll velocity (`clamp(-3f, 3f)` degrees) inside
 * [Modifier.graphicsLayer] so scrolling settles smoothly via spring physics without relayout or recomposition.
 */
fun Modifier.velocityTilt(
    controller: ReactiveScrollController,
    tiltFactor: Float = 1f,
    subtleScaleAmount: Float = 0.012f
): Modifier = this.graphicsLayer {
    val deg = (controller.tiltDegrees * tiltFactor).coerceIn(-3f, 3f)
    rotationX = deg
    val absRatio = (abs(deg) / 3f).coerceIn(0f, 1f)
    val scale = 1f - (absRatio * subtleScaleAmount)
    scaleX = scale
    scaleY = scale
    transformOrigin = TransformOrigin(0.5f, 0.5f)
}

/**
 * Smoothly morphs a top breadcrumb / search header's height, corner radius, and scale 1:1 with
 * finger scroll delta exposed by [ReactiveScrollController].
 */
fun Modifier.scrollLinkedCollapse(
    controller: ReactiveScrollController,
    minScaleY: Float = 0.92f,
    expandedCorner: Dp = 24.dp,
    collapsedCorner: Dp = 14.dp
): Modifier {
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val minRatio = minScaleY.coerceIn(0.65f, 1f)
            val heightFactor = 1f - ((1f - minRatio) * controller.collapseFraction)
            val targetHeight = (placeable.height * heightFactor).roundToInt()
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(placeable.width, targetHeight) {
                placeable.placeRelative(0, 0)
            }
        }
        .graphicsLayer {
            val fraction = controller.collapseFraction
            shape = RoundedCornerShape((expandedCorner - (expandedCorner - collapsedCorner) * fraction).coerceAtLeast(0.dp))
            clip = true
            scaleX = 1f - fraction * 0.018f
            alpha = 1f - fraction * 0.035f
        }
}
