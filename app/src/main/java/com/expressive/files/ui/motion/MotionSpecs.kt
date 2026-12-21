package com.expressive.files.ui.motion

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.expressive.files.data.MotionFeel
import kotlinx.coroutines.Job
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.ScrollableState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Standardized Material 3 Expressive Motion Scheme (Spatial vs Effects spring physics).
 * Motion uses physics-based springs.
 */
object MotionSpecs {
    const val STANDARD_DAMPING: Float = 0.76f
    const val STANDARD_STIFFNESS: Float = 520f
    const val PRESS_DAMPING: Float = 0.66f
    const val CLICK_STIFFNESS: Float = 1850f
    const val PRESSED_SCALE: Float = 0.96f

    @Volatile
    var currentFeel: MotionFeel = MotionFeel.EXPRESSIVE

    private fun stiffnessMul(): Float = when (currentFeel) {
        MotionFeel.SNAPPY -> 1.7f
        MotionFeel.EXPRESSIVE -> 1.08f
        MotionFeel.GENTLE -> 0.74f
    }

    private fun dampingOverride(base: Float): Float = when (currentFeel) {
        MotionFeel.SNAPPY -> (base + 0.19f).coerceIn(0.88f, 1f)
        MotionFeel.EXPRESSIVE -> (base - 0.05f).coerceAtLeast(0.60f)
        MotionFeel.GENTLE -> 1f
    }

    fun <T> expressiveSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingOverride(STANDARD_DAMPING),
        stiffness = STANDARD_STIFFNESS * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> effectsSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 780f * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> snappyBouncySpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingOverride(PRESS_DAMPING),
        stiffness = CLICK_STIFFNESS * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> smoothBouncySpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingOverride(0.66f),
        stiffness = 490f * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    fun <T> contentSizeSpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingOverride(0.64f),
        stiffness = 460f * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    fun dpSpring(): SpringSpec<Dp> = expressiveSpring(visibilityThreshold = Dp.VisibilityThreshold)

    /** Critically-damped Dp spring guaranteeing corner radii and paddings never overshoot below 0.dp. */
    fun effectsDpSpring(): SpringSpec<Dp> = effectsSpring(visibilityThreshold = Dp.VisibilityThreshold)

    fun intOffsetSpring(): SpringSpec<IntOffset> =
        expressiveSpring(visibilityThreshold = IntOffset.VisibilityThreshold)

    fun intSizeSpring(): SpringSpec<IntSize> =
        contentSizeSpring(visibilityThreshold = IntSize.VisibilityThreshold)

    fun colorSpring(): SpringSpec<Color> = effectsSpring()

    val BouncyEnter: EnterTransition
        get() = fadeIn(animationSpec = effectsSpring()) +
            scaleIn(initialScale = 0.94f, animationSpec = smoothBouncySpring()) +
            expandVertically(animationSpec = intSizeSpring())

    val BouncyExit: ExitTransition
        get() = fadeOut(animationSpec = effectsSpring()) +
            scaleOut(targetScale = 0.94f, animationSpec = effectsSpring()) +
            shrinkVertically(animationSpec = effectsSpring(visibilityThreshold = IntSize.VisibilityThreshold))

    val PopEnter: EnterTransition
        get() = fadeIn(animationSpec = effectsSpring()) +
            scaleIn(initialScale = 0.92f, animationSpec = smoothBouncySpring())

    val PopExit: ExitTransition
        get() = fadeOut(animationSpec = effectsSpring()) +
            scaleOut(targetScale = 0.92f, animationSpec = effectsSpring())

    fun <T> bouncyPlaySpring(visibilityThreshold: T? = null): SpringSpec<T> = spring(
        dampingRatio = dampingOverride(0.65f),
        stiffness = 340f * stiffnessMul(),
        visibilityThreshold = visibilityThreshold
    )

    val MiniPlayerEnter: EnterTransition
        get() = slideInVertically(
            initialOffsetY = { it },
            animationSpec = expressiveSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        ) + scaleIn(
            initialScale = 0.92f,
            animationSpec = expressiveSpring()
        ) + fadeIn(animationSpec = effectsSpring())

    val MiniPlayerExit: ExitTransition
        get() = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = expressiveSpring(visibilityThreshold = IntOffset.VisibilityThreshold)
        ) + scaleOut(
            targetScale = 0.92f,
            animationSpec = expressiveSpring()
        ) + fadeOut(animationSpec = effectsSpring())

    val ExpressivePlayerEnter: EnterTransition
        get() = slideInVertically(
            initialOffsetY = { (it * 0.65f).toInt() },
            animationSpec = spring(
                dampingRatio = dampingOverride(0.74f),
                stiffness = 380f * stiffnessMul(),
                visibilityThreshold = IntOffset.VisibilityThreshold
            )
        ) + scaleIn(
            initialScale = 0.92f,
            animationSpec = smoothBouncySpring()
        ) + fadeIn(animationSpec = effectsSpring())

    val ExpressivePlayerExit: ExitTransition
        get() = slideOutVertically(
            targetOffsetY = { (it * 0.75f).toInt() },
            animationSpec = spring(
                dampingRatio = dampingOverride(0.85f),
                stiffness = 460f * stiffnessMul(),
                visibilityThreshold = IntOffset.VisibilityThreshold
            )
        ) + scaleOut(
            targetScale = 0.90f,
            animationSpec = expressiveSpring()
        ) + fadeOut(animationSpec = effectsSpring())
}

/**
 * Zero-allocation Compose [Modifier.Node] implementation for press spring scaling + haptics.
 * Avoids `Modifier.composed`, `LaunchedEffect`, and `animateFloatAsState` per card/row during scrolling.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bouncyClick(
    enabled: Boolean = true,
    pressedScale: Float = MotionSpecs.PRESSED_SCALE,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
    showIndication: Boolean = true,
    hapticOnPress: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val indication: Indication? = if (showIndication) LocalIndication.current else null

    val clickableModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = resolvedInteractionSource,
            indication = indication,
            enabled = enabled,
            role = role,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongClick()
            },
            onClick = onClick
        )
    } else {
        Modifier.clickable(
            interactionSource = resolvedInteractionSource,
            indication = indication,
            enabled = enabled,
            role = role,
            onClick = onClick
        )
    }

    this
        .then(
            BouncyScaleElement(
                interactionSource = resolvedInteractionSource,
                pressedScale = pressedScale,
                enabled = enabled,
                hapticOnPress = hapticOnPress
            )
        )
        .then(clickableModifier)
}

private data class BouncyScaleElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
    val hapticOnPress: Boolean
) : ModifierNodeElement<BouncyScaleNode>() {
    override fun create() = BouncyScaleNode(interactionSource, pressedScale, enabled, hapticOnPress)

    override fun update(node: BouncyScaleNode) {
        node.updateParams(interactionSource, pressedScale, enabled, hapticOnPress)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "bouncyScale"
        properties["pressedScale"] = pressedScale
        properties["enabled"] = enabled
    }
}

private class BouncyScaleNode(
    private var interactionSource: InteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
    private var hapticOnPress: Boolean
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {

    private val scaleAnim = Animatable(1f)
    private var observerJob: Job? = null

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        observerJob?.cancel()
        observerJob = null
    }

    fun updateParams(
        newSource: InteractionSource,
        newPressedScale: Float,
        newEnabled: Boolean,
        newHapticOnPress: Boolean
    ) {
        val sourceChanged = interactionSource != newSource
        interactionSource = newSource
        pressedScale = newPressedScale
        enabled = newEnabled
        hapticOnPress = newHapticOnPress
        if (!newEnabled) {
            coroutineScope.launch { scaleAnim.snapTo(1f) }
        }
        if (sourceChanged && isAttached) {
            startCollecting()
        }
    }

    private fun startCollecting() {
        observerJob?.cancel()
        observerJob = coroutineScope.launch {
            interactionSource.interactions.filter { it is PressInteraction }.collectLatest { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        if (enabled) {
                            if (hapticOnPress) {
                                currentValueOf(LocalHapticFeedback)
                                    .performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            scaleAnim.animateTo(
                                targetValue = pressedScale,
                                animationSpec = MotionSpecs.snappyBouncySpring(visibilityThreshold = 0.001f)
                            )
                        }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        scaleAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = MotionSpecs.snappyBouncySpring(visibilityThreshold = 0.001f)
                        )
                    }
                }
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (!scaleAnim.isRunning && scaleAnim.value == 1f) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                }
            }
        }
    }
}

fun Modifier.bouncyContentSize(): Modifier = animateContentSize(
    animationSpec = MotionSpecs.intSizeSpring()
)

fun Modifier.bouncyItemPlacement(scope: LazyItemScope): Modifier = with(scope) {
    animateItem(
        fadeInSpec = MotionSpecs.smoothBouncySpring(),
        placementSpec = MotionSpecs.intOffsetSpring(),
        fadeOutSpec = MotionSpecs.smoothBouncySpring()
    )
}

fun Modifier.bouncyGridItemPlacement(scope: LazyGridItemScope): Modifier = with(scope) {
    animateItem(
        fadeInSpec = MotionSpecs.smoothBouncySpring(),
        placementSpec = MotionSpecs.intOffsetSpring(),
        fadeOutSpec = MotionSpecs.smoothBouncySpring()
    )
}

// Integrate pixels per second on Compose's frame clock. Bound jumps after a stalled frame.
internal fun edgeScrollDistance(speedPxPerSecond: Float, elapsedNanos: Long): Float =
    speedPxPerSecond * (elapsedNanos.coerceIn(0L, 40_000_000L) / 1_000_000_000f)

private class EdgeScroll(
    private val scope: CoroutineScope,
    private val state: ScrollableState,
    private val threshold: Float,
    private val afterScroll: () -> Unit
) {
    private var job: Job? = null
    private var speed = 0f

    fun stop() {
        job?.cancel()
        job = null
    }

    fun update(y: Float, height: Float) {
        val depth = when {
            y < threshold -> (y - threshold) / threshold
            y > height - threshold -> (y - height + threshold) / threshold
            else -> return stop()
        }.coerceIn(-1f, 1f)
        speed = depth * threshold * 9f
        if (job?.isActive == true) return
        job = scope.launch {
            var previous = withFrameNanos { it }
            state.scroll {
                while (true) {
                    val frame = withFrameNanos { it }
                    val delta = edgeScrollDistance(speed, frame - previous)
                    previous = frame
                    if (scrollBy(delta) == 0f) break
                    afterScroll()
                }
            }
        }
    }
}

/**
 * Google Photos-style continuous drag-to-select for LazyColumn.
 * Long-pressing starts selection, dragging sweeps across items, and holding within
 * `64.dp` of top/bottom edges smoothly auto-scrolls the list.
 */
fun Modifier.photoListDragSelect(
    lazyListState: LazyListState,
    itemKeys: List<String>,
    selectedPaths: Set<String>,
    onSelectionChange: (Set<String>) -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 64.dp.toPx() }
    val currentKeys by rememberUpdatedState(itemKeys)
    val currentSelection by rememberUpdatedState(selectedPaths)
    val selectionCallback by rememberUpdatedState(onSelectionChange)

    pointerInput(lazyListState, edgeThresholdPx) {
        coroutineScope {
            var anchorIndex: Int? = null
            var initialSelection: Set<String> = emptySet()
            var addingMode = true
            var lastToggledIndex = -1

            fun findListIndexAt(y: Float): Int? {
                return lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                    y >= info.offset && y <= (info.offset + info.size)
                }?.index
            }

            fun applyRange(targetIdx: Int) {
                val anchor = anchorIndex ?: return
                if (targetIdx == lastToggledIndex) return
                val keys = currentKeys
                if (anchor !in keys.indices || targetIdx !in keys.indices) return
                val start = minOf(anchor, targetIdx)
                val end = maxOf(anchor, targetIdx)
                val rangeSet = keys.subList(start, end + 1).toSet()
                val updated = if (addingMode) {
                    initialSelection + rangeSet
                } else {
                    initialSelection - rangeSet
                }
                if (lastToggledIndex >= 0) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                lastToggledIndex = targetIdx
                selectionCallback(updated)
            }

            var pointer = androidx.compose.ui.geometry.Offset.Zero
            fun selectUnderPointer() {
                findListIndexAt(pointer.y)?.let { applyRange(it) }
            }
            val edgeScroll = EdgeScroll(this, lazyListState, edgeThresholdPx, ::selectUnderPointer)
            this@pointerInput.detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val idx = findListIndexAt(offset.y) ?: return@detectDragGesturesAfterLongPress
                    val keys = currentKeys
                    if (idx !in keys.indices) return@detectDragGesturesAfterLongPress
                    anchorIndex = idx
                    lastToggledIndex = -1
                    initialSelection = currentSelection
                    val hitKey = keys[idx]
                    addingMode = hitKey !in initialSelection
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    applyRange(idx)
                },
                onDragCancel = {
                    edgeScroll.stop()
                    anchorIndex = null
                },
                onDragEnd = {
                    edgeScroll.stop()
                    anchorIndex = null
                },
                onDrag = { change, _ ->
                    if (anchorIndex == null) return@detectDragGesturesAfterLongPress
                    change.consume()
                    pointer = change.position
                    edgeScroll.update(pointer.y, lazyListState.layoutInfo.viewportSize.height.toFloat())
                    selectUnderPointer()
                }
            )
        }
    }
}

/**
 * Direct drag-to-select strip for the checkbox column when Selection Mode is already active.
 */
fun Modifier.checkboxStripDragSelect(
    lazyListState: LazyListState,
    itemKeys: List<String>,
    selectedPaths: Set<String>,
    onSelectionChange: (Set<String>) -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val currentKeys by rememberUpdatedState(itemKeys)
    val currentSelection by rememberUpdatedState(selectedPaths)
    val selectionCallback by rememberUpdatedState(onSelectionChange)

    pointerInput(lazyListState) {
        var anchorIndex: Int? = null
        var initialSelection: Set<String> = emptySet()
        var addingMode = true
        var lastIdx = -1

        fun findIndex(y: Float): Int? =
            lazyListState.layoutInfo.visibleItemsInfo.firstOrNull {
                y >= it.offset && y <= (it.offset + it.size)
            }?.index

        detectDragGestures(
            onDragStart = { offset ->
                val idx = findIndex(offset.y) ?: return@detectDragGestures
                val keys = currentKeys
                if (idx !in keys.indices) return@detectDragGestures
                anchorIndex = idx
                lastIdx = idx
                initialSelection = currentSelection
                addingMode = keys[idx] !in initialSelection
                val next = if (addingMode) initialSelection + keys[idx] else initialSelection - keys[idx]
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                selectionCallback(next)
            },
            onDragEnd = { anchorIndex = null },
            onDragCancel = { anchorIndex = null },
            onDrag = { change, _ ->
                change.consume()
                val anchor = anchorIndex ?: return@detectDragGestures
                val idx = findIndex(change.position.y) ?: return@detectDragGestures
                val keys = currentKeys
                if (anchor !in keys.indices || idx !in keys.indices) return@detectDragGestures
                val start = minOf(anchor, idx)
                val end = maxOf(anchor, idx)
                val rangeSet = keys.subList(start, end + 1).toSet()
                val next = if (addingMode) initialSelection + rangeSet else initialSelection - rangeSet
                if (idx != lastIdx) {
                    lastIdx = idx
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                selectionCallback(next)
            }
        )
    }
}

/**
 * Google Photos-style continuous drag-to-select across LazyVerticalGrid columns and rows
 * with `64.dp` top/bottom edge auto-scrolling.
 */
fun Modifier.photoGridDragSelect(
    lazyGridState: LazyGridState,
    itemKeys: List<String>,
    selectedPaths: Set<String>,
    onSelectionChange: (Set<String>) -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 64.dp.toPx() }
    val currentKeys by rememberUpdatedState(itemKeys)
    val currentSelection by rememberUpdatedState(selectedPaths)
    val selectionCallback by rememberUpdatedState(onSelectionChange)

    pointerInput(lazyGridState, edgeThresholdPx) {
        coroutineScope {
            var anchorIndex: Int? = null
            var initialSelection: Set<String> = emptySet()
            var addingMode = true
            var lastToggledIndex = -1

            fun findGridIndexAt(x: Float, y: Float): Int? {
                return lazyGridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                    x >= info.offset.x &&
                        x <= (info.offset.x + info.size.width) &&
                        y >= info.offset.y &&
                        y <= (info.offset.y + info.size.height)
                }?.index
            }

            fun applyRange(targetIdx: Int) {
                val anchor = anchorIndex ?: return
                if (targetIdx == lastToggledIndex) return
                val keys = currentKeys
                if (anchor !in keys.indices || targetIdx !in keys.indices) return
                val start = minOf(anchor, targetIdx)
                val end = maxOf(anchor, targetIdx)
                val rangeSet = keys.subList(start, end + 1).toSet()
                val updated = if (addingMode) {
                    initialSelection + rangeSet
                } else {
                    initialSelection - rangeSet
                }
                if (lastToggledIndex >= 0) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                lastToggledIndex = targetIdx
                selectionCallback(updated)
            }

            var pointer = androidx.compose.ui.geometry.Offset.Zero
            fun selectUnderPointer() {
                findGridIndexAt(pointer.x, pointer.y)?.let { applyRange(it) }
            }
            val edgeScroll = EdgeScroll(this, lazyGridState, edgeThresholdPx, ::selectUnderPointer)
            this@pointerInput.detectDragGesturesAfterLongPress(
                onDragStart = { offset ->
                    val idx = findGridIndexAt(offset.x, offset.y) ?: return@detectDragGesturesAfterLongPress
                    val keys = currentKeys
                    if (idx !in keys.indices) return@detectDragGesturesAfterLongPress
                    anchorIndex = idx
                    lastToggledIndex = -1
                    initialSelection = currentSelection
                    addingMode = keys[idx] !in initialSelection
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    applyRange(idx)
                },
                onDragCancel = {
                    edgeScroll.stop()
                    anchorIndex = null
                },
                onDragEnd = {
                    edgeScroll.stop()
                    anchorIndex = null
                },
                onDrag = { change, _ ->
                    if (anchorIndex == null) return@detectDragGesturesAfterLongPress
                    change.consume()
                    pointer = change.position
                    edgeScroll.update(pointer.y, lazyGridState.layoutInfo.viewportSize.height.toFloat())
                    selectUnderPointer()
                }
            )
        }
    }
}

/**
 * Predictive Back gesture handler with Material 3 Expressive spring physics.
 * Interactively scales, translates, and rounds corners on GPU layer during system back swipes.
 */
fun Modifier.predictiveBackGesture(
    enabled: Boolean = true,
    onBack: () -> Unit
): Modifier = composed {
    val currentOnBack by rememberUpdatedState(onBack)
    val progressAnim = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val backClipShape = remember { RoundedCornerShape(28.dp) }

    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { backEvent ->
                swipeEdge = backEvent.swipeEdge
                progressAnim.snapTo(backEvent.progress.coerceIn(0f, 1f))
            }
            currentOnBack()
            progressAnim.snapTo(0f)
        } catch (_: CancellationException) {
            progressAnim.animateTo(0f, animationSpec = MotionSpecs.snappyBouncySpring(0.001f))
        }
    }

    this.graphicsLayer {
        val progress = progressAnim.value.coerceIn(0f, 1f)
        if (progress > 0.001f) {
            val dir = if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
            val scale = (1f - (progress * 0.10f)).coerceIn(0.8f, 1f)
            scaleX = scale
            scaleY = scale
            translationX = dir * (progress * size.width * 0.14f)
            alpha = (1f - (progress * 0.18f)).coerceIn(0.5f, 1f)
            shape = backClipShape
            clip = true
        }
    }
}
