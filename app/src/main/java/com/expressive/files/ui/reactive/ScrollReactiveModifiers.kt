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
import androidx.compose.ui.draw.clip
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

/**
 * Scroll-velocity & scroll-offset state holder powered by [NestedScrollConnection].
 *
 * ### Architecture notes:
 * - **Zero recomposition during active scrolling:** [scrollVelocity] and [collapseProgress] animate via [Animatable]
 *   and are sampled inside [Modifier.graphicsLayer] (`velocityTilt`) or `layout` (`scrollLinkedCollapse`), keeping
 *   parent screens completely free of per-frame recompositions while scrolling at 120Hz.
 * - **Spring velocity handoff:** During user drag frames, raw scroll deltas update `tiltAnim` smoothly; on pre-fling,
 *   the fling velocity (`available.y`) seeds the spring return to neutral tilt so fast flicks feel fluid and physical.
 */
@Stable
class ReactiveScrollController(
    private val scope: CoroutineScope,
    private val maxCollapsePx: Float = 160f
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
        get() = tiltAnim.value.coerceIn(-3f, 3f)

    /** 1:1 normalized header collapse progress in `[0f..1f]` driven directly by scroll offset. */
    val collapseFraction: Float
        get() = (collapseOffsetPx / maxCollapsePx.coerceAtLeast(1f)).coerceIn(0f, 1f)

    private var collapseOffsetPx by mutableFloatStateOf(0f)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val dy = available.y
        if (dy != 0f) {
            isScrollingDown = dy < 0f
            _scrollOffset = (_scrollOffset - dy).coerceAtLeast(0f)
            collapseOffsetPx = (collapseOffsetPx - dy).coerceIn(0f, maxCollapsePx)

            // Instantaneous velocity proxy for drag frames (px delta scaled to subtle [-3f..3f] tilt)
            val dragVelocity = (-dy * 38f).coerceIn(-4800f, 4800f)
            _scrollVelocity = dragVelocity
            val targetTilt = (dragVelocity / 1600f).coerceIn(-3f, 3f)
            scope.launch {
                tiltAnim.snapTo(targetTilt)
            }
            scheduleSettle()
        }
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) {
            _scrollOffset = (_scrollOffset - consumed.y).coerceAtLeast(0f)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        settleJob?.cancel()
        val vy = -available.y
        _scrollVelocity = vy
        isScrollingDown = vy > 0f
        val targetTilt = (vy / 1600f).coerceIn(-3f, 3f)
        scope.launch {
            tiltAnim.animateTo(
                targetValue = targetTilt,
                animationSpec = SpringSettleSpec
            )
            tiltAnim.animateTo(
                targetValue = 0f,
                animationSpec = SpringSettleSpec
            )
            _scrollVelocity = 0f
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        scope.launch {
            tiltAnim.animateTo(0f, animationSpec = SpringSettleSpec)
            _scrollVelocity = 0f
        }
        return Velocity.Zero
    }

    private fun scheduleSettle() {
        settleJob?.cancel()
        settleJob = scope.launch {
            delay(75L)
            tiltAnim.animateTo(0f, animationSpec = SpringSettleSpec)
            _scrollVelocity = 0f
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
    val progress = controller.collapseFraction
    val morphedCorner = (expandedCorner - (expandedCorner - collapsedCorner) * progress).coerceAtLeast(0.dp)
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val minRatio = minScaleY.coerceIn(0.65f, 1f)
            val heightFactor = 1f - ((1f - minRatio) * progress)
            val targetHeight = (placeable.height * heightFactor).roundToInt().coerceAtLeast(1)
            layout(placeable.width, targetHeight) {
                placeable.placeRelative(0, 0)
            }
        }
        .clip(RoundedCornerShape(morphedCorner))
        .graphicsLayer {
            val scale = 1f - (progress * 0.025f)
            scaleX = scale
            alpha = 1f - (progress * 0.06f)
        }
}
