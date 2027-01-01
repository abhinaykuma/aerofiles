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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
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

@Composable
internal fun Modifier.captureRootCenter(category: FileCategory, onCenter: (Offset) -> Unit): Modifier {
    val target = LocalReturnTile.current
    return onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val bounds = coords.boundsInRoot()
            onCenter(bounds.center)
            if (!bounds.isEmpty) target?.report(category, bounds.center)
        }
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

    private var lastOpened: CategoryRevealRequest? = null
    private var afterReturn: (() -> Unit)? = null
    internal var returning by mutableStateOf(false)
        private set

    fun requestReveal(category: FileCategory, originInRoot: Offset?): CategoryRevealRequest {
        cancelAll()
        return CategoryRevealRequest(++nextToken, category, originInRoot).also { activeRequest = it }
    }

    internal fun opened(token: Long) {
        if (!isCurrent(token) || returning) return
        lastOpened = activeRequest
        activeRequest = null
    }

    internal fun beginReturn(category: FileCategory, commit: () -> Unit): Boolean {
        val request = activeRequest ?: lastOpened ?: return false
        if (request.category != category || request.originInRoot == null) return false
        if (returning) return true
        afterReturn = commit
        returning = true
        activeRequest = request
        return true
    }

    internal fun commitReturn(token: Long) {
        if (!returning || !isCurrent(token)) return
        val commit = afterReturn ?: return
        // Hold the zero-radius frame until the destination changes. A second Back
        // must never pop a second entry while the view model is publishing it.
        afterReturn = null
        commit()
    }

    internal fun discardIfDifferent(destination: AppDestination, category: FileCategory) {
        val request = activeRequest ?: lastOpened ?: return
        if (destination != AppDestination.BROWSE || request.category != category) cancelAll()
    }

    fun finishIfMatch(token: Long) {
        if (isCurrent(token)) cancelAll()
    }

    fun onCaptureFailed(token: Long) = finishIfMatch(token)
    fun onDestinationChanged(destination: AppDestination) {
        if (destination != AppDestination.BROWSE) cancelAll()
    }

    fun cancelAll(cause: CancellationException? = null) {
        activeRequest = null
        returning = false
        lastOpened = null
        afterReturn = null
    }
}

/**
 * Reveal the live browser above the original Overview. The browser stays at the
 * same composition position after the animation, so its paging job survives.
 * The clip invalidates drawing only. On return, resolve the visible tile before
 * committing navigation. No bitmap readback or horizontal pager jump is needed.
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
    val returning = request != null && coordinator.returning
    // Keeping the token across an interrupted opening reverses from its actual radius.
    val fraction = remember(request?.token) { Animatable(if (returning || request == null) 1f else 0f) }
    val tile = remember(request?.token, returning) {
        if (request != null && returning) ReturnTile(request) else null
    }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    var returnOrigin by remember(tile) { mutableStateOf<Offset?>(null) }

    LaunchedEffect(browserOpen, request?.token, returning) {
        if (!browserOpen || request == null) return@LaunchedEffect
        // Allow both layers to measure once, including restored Overview scroll.
        withFrameNanos { }
        if (returning) {
            // A freshly restored lazy grid may not be placed on the first frame.
            if (tile?.center == null) withFrameNanos { }
            val point = tile?.center
            if (point != null && bounds?.contains(point) == true) {
                returnOrigin = point
                fraction.animateTo(0f, categoryRevealSpring(motionFeel))
            }
            coordinator.commitReturn(request.token)
        } else {
            fraction.animateTo(1f, categoryRevealSpring(motionFeel))
            coordinator.opened(request.token)
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }) {
        if (!browserOpen || request != null) {
            saved.SaveableStateProvider("main-tabs") {
                if (com.expressive.files.BuildConfig.ENABLE_COLD_START_OPT) {
                    CompositionLocalProvider(LocalReturnTile provides tile) {
                        val layer = if (request != null) Modifier.graphicsLayer() else Modifier
                        Box(Modifier.fillMaxSize().then(layer)) { roots() }
                    }
                } else {
                    roots()
                }
            }
        }
        if (browserOpen) {
            val mask = if (request == null) Modifier else Modifier.drawWithCache {
                val center = convertRootOriginToHost(returnOrigin ?: request.originInRoot, bounds ?: Rect(Offset.Zero, size))
                val radius = revealRadiusForHost(size.width, size.height, center)
                val circle = Path()
                onDrawWithContent {
                    val t = fraction.value.coerceIn(0f, 1f)
                    if (t >= 1f) {
                        drawContent()
                    } else if (t > 0f) {
                        circle.reset()
                        circle.addOval(Rect(center, radius * t))
                        clipPath(circle) { this@onDrawWithContent.drawContent() }
                    }
                }
            }.graphicsLayer()
            Box(
                Modifier.fillMaxSize()
                    .then(mask)
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) {
                        // Empty browser space must never pass taps through to Overview.
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    }
            ) { browser() }
            if (request != null) {
                // A draw clip does not clip hit targets. Intercept the entire pointer
                // sequence so a double tap on a tile can't also launch a file.
                // System Back and the navigation bar remain outside this surface.
                Box(Modifier.matchParentSize().pointerInput(request.token) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                })
            }
        }
    }
}
