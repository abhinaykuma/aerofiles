package com.expressive.files.ui.reactive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Reusable physics-driven gesture state holder backed by Compose [Animatable] and [VelocityTracker].
 *
 * ### How `Modifier.graphicsLayer` & `VelocityTracker` work together:
 * - **Zero recomposition during 120Hz drags:** Calling `Modifier.offset {}` or changing `Dp` modifiers inside a drag
 *   callback forces Jetpack Compose to re-run Layout measurement on every frame. Reading `offsetPx` and derived
 *   scale/rotation/alpha strictly inside a `Modifier.graphicsLayer { ... }` lambda skips both Composition and Layout,
 *   applying GPU display-list transforms directly during the Draw phase.
 * - **Velocity-preserving spring handoffs:** While the user's finger moves, pointer coordinates + timestamps are fed
 *   into [VelocityTracker]. When the pointer lifts, `calculateVelocity().x` (in px/sec) is passed as `initialVelocity`
 *   into `Animatable.animateTo(..., spring(dampingRatio = 0.76f, stiffness = 360f))` so fast flicks carry natural
 *   momentum smoothly across the spring curve instead of snapping from zero speed.
 */
@Stable
class ReactiveGestureState(
    private val scope: CoroutineScope,
    private val hapticFeedback: HapticFeedback?,
    val maxDragPx: Float = 260f,
    val triggerThresholdFraction: Float = 0.42f
) {
    private val offsetAnim = Animatable(0f)
    private val velocityTracker = VelocityTracker()
    private var armedDirection by mutableFloatStateOf(0f)

    /** Live horizontal drag translation in pixels, read in draw/graphicsLayer without triggering recomposition. */
    val offsetPx: Float
        get() = offsetAnim.value

    /** Normalized absolute drag progress in `[0f..1f]` relative to [maxDragPx]. */
    val normalizedProgress: Float
        get() = (abs(offsetAnim.value) / maxDragPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

    /** Instantaneous tracked pointer X velocity (px/sec) from the latest gesture sample. */
    var lastVelocityPxPerSec: Float by mutableFloatStateOf(0f)
        private set

    /** True once drag exceeds [triggerThresholdFraction] in either direction. */
    var isThresholdCrossed: Boolean by mutableStateOf(false)
        private set

    fun startDrag() {
        velocityTracker.resetTracking()
        armedDirection = 0f
        isThresholdCrossed = false
    }

    fun onDragDelta(deltaPx: Float, uptimeMillis: Long, positionX: Float, positionY: Float) {
        velocityTracker.addPosition(
            uptimeMillis,
            androidx.compose.ui.geometry.Offset(positionX, positionY)
        )
        val rawTarget = (offsetAnim.value + deltaPx)
        // Soft rubber-band resistance beyond 80% of maxDragPx
        val clamped = if (abs(rawTarget) > maxDragPx) {
            val overflow = abs(rawTarget) - maxDragPx
            val sign = if (rawTarget >= 0f) 1f else -1f
            sign * (maxDragPx + overflow * 0.25f)
        } else {
            rawTarget
        }

        scope.launch {
            offsetAnim.snapTo(clamped)
        }

        val norm = (abs(clamped) / maxDragPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val dir = when {
            clamped > 1f -> 1f
            clamped < -1f -> -1f
            else -> 0f
        }
        val crossed = norm >= triggerThresholdFraction
        if (crossed && (!isThresholdCrossed || dir != armedDirection)) {
            armedDirection = dir
            isThresholdCrossed = true
            hapticFeedback?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else if (!crossed && isThresholdCrossed) {
            isThresholdCrossed = false
            armedDirection = 0f
        }
    }

    /**
     * Ends an active drag, computing pointer velocity via [VelocityTracker] and handing it off into a
     * spring settle animation. Returns the commit direction (`+1` right, `-1` left, `0` settle back).
     */
    fun release(): Int {
        val velX = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
        lastVelocityPxPerSec = velX

        val progress = normalizedProgress
        val committed = swipeCommits(progress, triggerThresholdFraction, velX)
        val committedDir = when {
            committed && offsetAnim.value > 0f -> 1
            committed && offsetAnim.value < 0f -> -1
            else -> 0
        }

        isThresholdCrossed = false
        armedDirection = 0f

        scope.launch {
            if (committedDir != 0) {
                // Brief expressive snap toward armed stop, then rebound cleanly back to rest
                offsetAnim.animateTo(
                    targetValue = committedDir * maxDragPx * 0.56f,
                    animationSpec = ReactiveReleaseSpring,
                    initialVelocity = velX
                )
            }
            offsetAnim.animateTo(
                targetValue = 0f,
                animationSpec = ReactiveReleaseSpring,
                initialVelocity = if (committedDir == 0) velX else 0f
            )
        }
        return committedDir
    }

    fun cancel() {
        isThresholdCrossed = false
        armedDirection = 0f
        scope.launch {
            offsetAnim.animateTo(
                targetValue = 0f,
                animationSpec = ReactiveReleaseSpring
            )
        }
    }

    companion object {
        val ReactiveReleaseSpring: SpringSpec<Float> = spring(
            dampingRatio = 0.76f,
            stiffness = 360f,
            visibilityThreshold = 0.01f
        )
    }
}

@Composable
fun rememberReactiveGestureState(
    maxDragPx: Float = 260f,
    triggerThresholdFraction: Float = 0.42f,
    hapticFeedback: HapticFeedback? = null
): ReactiveGestureState {
    val scope = rememberCoroutineScope()
    return remember(scope, hapticFeedback, maxDragPx, triggerThresholdFraction) {
        ReactiveGestureState(
            scope = scope,
            hapticFeedback = hapticFeedback,
            maxDragPx = maxDragPx,
            triggerThresholdFraction = triggerThresholdFraction
        )
    }
}

/**
 * Applies gesture-driven transforms inside a single [Modifier.graphicsLayer] pass so 120Hz drags trigger
 * GPU layer updates without re-running Composition or Layout measurement.
 */
fun Modifier.reactiveTransform(
    state: ReactiveGestureState,
    scaleMultiplier: Float = 0.03f,
    rotationDegreesAtMax: Float = 1.8f,
    fadeAtMax: Float = 0.12f
): Modifier = this.graphicsLayer {
    val dx = state.offsetPx
    val norm = state.normalizedProgress
    translationX = dx
    val scale = 1f - (norm * scaleMultiplier)
    scaleX = scale
    scaleY = scale
    rotationZ = (dx / state.maxDragPx.coerceAtLeast(1f)) * rotationDegreesAtMax
    alpha = (1f - norm * fadeAtMax).coerceIn(0.6f, 1f)
}

internal fun swipeCommits(progress: Float, threshold: Float, velocity: Float): Boolean =
    progress >= threshold && velocity.isFinite()
