package com.expressive.files.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.MotionFeel
import kotlinx.coroutines.CancellationException

fun Modifier.captureRootCenter(onCenter: (Offset) -> Unit): Modifier = this.onGloballyPositioned { coords ->
    if (coords.isAttached) {
        onCenter(coords.boundsInRoot().center)
    }
}

/**
 * Converts a category tile center measured via `boundsInRoot()` into coordinates local
 * to [CategoryRevealHost], safely clamping for cutouts/insets and falling back to center when null.
 */
fun convertRootOriginToHost(
    originInRoot: Offset?,
    hostBoundsInRoot: Rect?
): Offset {
    if (hostBoundsInRoot == null || hostBoundsInRoot.width <= 0f || hostBoundsInRoot.height <= 0f) {
        return Offset.Zero
    }
    if (originInRoot == null) {
        return Offset(hostBoundsInRoot.width / 2f, hostBoundsInRoot.height / 2f)
    }
    val localX = (originInRoot.x - hostBoundsInRoot.left).coerceIn(0f, hostBoundsInRoot.width)
    val localY = (originInRoot.y - hostBoundsInRoot.top).coerceIn(0f, hostBoundsInRoot.height)
    return Offset(localX, localY)
}

/**
 * Calculates the exact circular reveal radius required to reach the farthest host corner
 * from [localOrigin], delegating to the shared geometry helper used by theme reveal.
 */
fun revealRadiusForHost(
    hostWidth: Float,
    hostHeight: Float,
    localOrigin: Offset
): Float = revealRadius(
    width = hostWidth,
    height = hostHeight,
    x = localOrigin.x,
    y = localOrigin.y
)

/**
 * Physics-based spring specs tailored per [MotionFeel] so circular reveal remains snappy,
 * expressive, or gentle without fixed-duration interpolation curves.
 */
fun categoryRevealSpring(feel: MotionFeel): SpringSpec<Float> = when (feel) {
    MotionFeel.SNAPPY -> spring(dampingRatio = 1f, stiffness = 360f, visibilityThreshold = 0.001f)
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 1f, stiffness = 210f, visibilityThreshold = 0.001f)
    MotionFeel.GENTLE -> spring(dampingRatio = 1f, stiffness = 130f, visibilityThreshold = 0.001f)
}

/**
 * Ensures reveal progress is strictly non-decreasing so a spring never shrinks the revealed circle
 * near settling.
 */
class MonotonicRevealProgress {
    var current: Float = 0f
        private set

    fun update(rawValue: Float): Float {
        val clamped = rawValue.coerceIn(0f, 1f)
        if (clamped > current) {
            current = clamped
        }
        return current
    }

    fun reset() {
        current = 0f
    }
}

fun canStartCategoryReveal(
    enableOpt: Boolean,
    isVaultVisible: Boolean,
    hostWidth: Float,
    hostHeight: Float
): Boolean = enableOpt && !isVaultVisible && hostWidth > 0f && hostHeight > 0f

data class CategoryRevealRequest(
    val token: Long,
    val category: FileCategory,
    val originInRoot: Offset?
)

/**
 * State machine coordinating one-shot circular category transitions, suppressing simultaneous
 * horizontal pager slides and cleaning up cleanly on rapid taps, Back, rotation, or failures.
 */
@Stable
class CategoryRevealCoordinator {
    private var nextToken = 0L
    var activeRequest by mutableStateOf<CategoryRevealRequest?>(null)
        private set

    val isRevealingOrPending get() = activeRequest != null
    fun isCurrent(token: Long) = activeRequest?.token == token
    fun shouldSuppressHorizontalSlide(targetDestination: AppDestination) =
        isRevealingOrPending && targetDestination == AppDestination.BROWSE

    fun requestFor(destination: AppDestination, category: FileCategory): CategoryRevealRequest? =
        activeRequest?.takeIf { shouldSuppressHorizontalSlide(destination) && it.category == category }

    fun requestReveal(category: FileCategory, originInRoot: Offset?): CategoryRevealRequest =
        CategoryRevealRequest(++nextToken, category, originInRoot).also { activeRequest = it }

    fun finishIfMatch(token: Long) {
        if (isCurrent(token)) activeRequest = null
    }

    fun onCaptureFailed(token: Long) = finishIfMatch(token)
    fun onDestinationChanged(destination: AppDestination) {
        if (destination != AppDestination.BROWSE) activeRequest = null
    }

    fun cancelAll(cause: CancellationException? = null) {
        activeRequest = null
    }

}

/**
 * Reveal the live browser above the original Overview. The browser stays at the
 * same composition position after the animation, so its paging job survives.
 * No bitmap readback, navigation callback or horizontal pager jump is involved.
 */
@Composable
internal fun CategoryRevealHost(
    coordinator: CategoryRevealCoordinator,
    browserOpen: Boolean,
    request: CategoryRevealRequest?,
    motionFeel: MotionFeel,
    roots: @Composable () -> Unit,
    browser: @Composable () -> Unit
) {
    val saved = rememberSaveableStateHolder()
    val radiusFraction = remember(request?.token) { Animatable(if (request == null) 1f else 0f) }
    val circle = remember { Path() }
    var bounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(browserOpen, request?.token) {
        if (!browserOpen || request == null) {
            if (browserOpen) coordinator.cancelAll()
            return@LaunchedEffect
        }
        try {
            // Let the browser measure before starting the animation clock.
            withFrameNanos { }
            radiusFraction.animateTo(1f, categoryRevealSpring(motionFeel))
        } finally {
            coordinator.finishIfMatch(request.token)
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }) {
        if (!browserOpen || request != null) {
            saved.SaveableStateProvider("main-tabs") { roots() }
        }
        if (browserOpen) {
            Box(
                Modifier.fillMaxSize()
                    .drawWithContent {
                        val t = radiusFraction.value.coerceIn(0f, 1f)
                        if (request == null || t >= 1f) {
                            drawContent()
                        } else if (t > 0f) {
                            val center = convertRootOriginToHost(request.originInRoot, bounds ?: Rect(Offset.Zero, size))
                            val r = revealRadiusForHost(size.width, size.height, center) * t
                            circle.reset()
                            circle.addOval(Rect(center, r))
                            clipPath(circle) { this@drawWithContent.drawContent() }
                        }
                    }
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) {
                        // Empty browser space must never pass taps through to Overview.
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    }
            ) { browser() }
        }
    }
}
