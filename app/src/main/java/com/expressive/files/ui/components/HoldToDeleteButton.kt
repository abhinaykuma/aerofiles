package com.expressive.files.ui.components

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.ui.motion.MotionSpecs
import kotlinx.coroutines.isActive

const val HOLD_TO_DELETE_DURATION_MS: Long = 3_000L

enum class HoldToDeletePhase {
    IDLE,
    HOLDING,
    DELETING
}

data class BinDeletionTarget(
    val path: String,
    val sizeBytes: Long,
    val modifiedMillis: Long
)

data class BinDeletionScope(
    val isEnabled: Boolean,
    val isFilteredOrAmbiguous: Boolean,
    val isEmpty: Boolean,
    val frozenTargets: List<BinDeletionTarget>,
    val signature: String
)

/**
 * Resolves exact Bin items eligible for Delete All. If any filter or search is active—or if
 * [visibleItems] diverges from [directoryItems]—permanent bulk deletion is disabled so extra
 * files can never be deleted unexpectedly.
 */
fun resolveBinDeletionScope(
    isTrashVolume: Boolean,
    searchQuery: String,
    activeColorTagFilter: ColorTag?,
    activeCategoryFilter: FileCategory,
    visibleItems: List<FileItem>,
    directoryItems: List<FileItem>,
    hasTrashAccess: Boolean,
    isDeletionInProgress: Boolean
): BinDeletionScope {
    val visiblePaths = visibleItems.map { it.path }
    val dirPaths = directoryItems.map { it.path }
    val filteredOrAmbiguous = searchQuery.isNotBlank() ||
        activeColorTagFilter != null ||
        activeCategoryFilter != FileCategory.ALL ||
        visiblePaths.size != dirPaths.size ||
        visiblePaths.toSet() != dirPaths.toSet()

    val targets = visibleItems.map {
        BinDeletionTarget(
            path = it.path,
            sizeBytes = it.sizeBytes,
            modifiedMillis = it.modifiedMillis
        )
    }
    val signature = targets.joinToString("\n") { "${it.path}|${it.sizeBytes}|${it.modifiedMillis}" }
    val isEmpty = visibleItems.isEmpty()
    val enabled = isTrashVolume &&
        hasTrashAccess &&
        !isEmpty &&
        !filteredOrAmbiguous &&
        !isDeletionInProgress

    return BinDeletionScope(
        isEnabled = enabled,
        isFilteredOrAmbiguous = filteredOrAmbiguous,
        isEmpty = isEmpty,
        frozenTargets = targets,
        signature = signature
    )
}

fun isPointerWithinButtonBounds(position: Offset, size: Size): Boolean =
    size.width > 0f &&
        size.height > 0f &&
        position.x in 0f..size.width &&
        position.y in 0f..size.height

fun computeProgressFillBounds(
    width: Float,
    progress: Float,
    isRtl: Boolean
): Pair<Float, Float> {
    val w = width.coerceAtLeast(0f)
    val clamped = progress.coerceIn(0f, 1f)
    val fillWidth = w * clamped
    return if (isRtl) (w - fillWidth) to w else 0f to fillWidth
}

/**
 * Pure monotonic state machine driving the 3-second hold-to-delete gesture.
 * Progress strictly reflects monotonic elapsed time ([HOLD_TO_DELETE_DURATION_MS] = 3,000 ms),
 * freezes exact target paths on press, and aborts cleanly if Bin contents or permissions change.
 */
@Stable
class HoldToDeleteCoordinator(
    private val clockMillis: () -> Long = { SystemClock.elapsedRealtime() },
    private val durationMs: Long = HOLD_TO_DELETE_DURATION_MS
) {
    var phase by mutableStateOf(HoldToDeletePhase.IDLE)
        private set

    var progress by mutableFloatStateOf(0f)
        private set

    var remainingSeconds by mutableIntStateOf(3)
        private set

    private var frozenPaths: List<String> = emptyList()
    private var frozenSignature: String = ""
    private var holdStartMillis: Long = 0L
    private var commitDispatchedForHold: Boolean = false

    fun beginHold(scope: BinDeletionScope): Boolean {
        if (!scope.isEnabled ||
            scope.isEmpty ||
            scope.isFilteredOrAmbiguous ||
            phase != HoldToDeletePhase.IDLE
        ) {
            return false
        }
        val paths = scope.frozenTargets.map { it.path }
        if (paths.isEmpty()) return false
        frozenPaths = paths
        frozenSignature = scope.signature
        holdStartMillis = clockMillis()
        commitDispatchedForHold = false
        progress = 0f
        remainingSeconds = 3
        phase = HoldToDeletePhase.HOLDING
        return true
    }

    fun stepFrame(currentScope: BinDeletionScope): List<String>? {
        if (phase != HoldToDeletePhase.HOLDING) return null
        if (!currentScope.isEnabled ||
            currentScope.isEmpty ||
            currentScope.isFilteredOrAmbiguous ||
            currentScope.signature != frozenSignature
        ) {
            cancelHold()
            return null
        }

        val elapsed = (clockMillis() - holdStartMillis).coerceAtLeast(0L)
        val fraction = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        progress = fraction
        val remainingMs = (durationMs - elapsed).coerceAtLeast(0L)
        remainingSeconds = if (remainingMs == 0L) 0 else ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 3)

        if (elapsed >= durationMs && !commitDispatchedForHold) {
            val targets = frozenPaths
            if (targets.isEmpty()) {
                cancelHold()
                return null
            }
            commitDispatchedForHold = true
            phase = HoldToDeletePhase.DELETING
            progress = 1f
            remainingSeconds = 0
            return targets
        }
        return null
    }

    fun onExternalStateChanged(currentScope: BinDeletionScope) {
        if (phase == HoldToDeletePhase.HOLDING &&
            (!currentScope.isEnabled || currentScope.isEmpty || currentScope.isFilteredOrAmbiguous || currentScope.signature != frozenSignature)
        ) {
            cancelHold()
        }
    }

    fun cancelHold() {
        if (phase == HoldToDeletePhase.DELETING) return
        phase = HoldToDeletePhase.IDLE
        progress = 0f
        remainingSeconds = 3
        frozenPaths = emptyList()
        frozenSignature = ""
        commitDispatchedForHold = false
    }

    fun startAccessibleConfirmedDelete(scope: BinDeletionScope): List<String>? {
        if (!scope.isEnabled ||
            scope.isEmpty ||
            scope.isFilteredOrAmbiguous ||
            phase == HoldToDeletePhase.DELETING
        ) {
            return null
        }
        val targets = scope.frozenTargets.map { it.path }
        if (targets.isEmpty()) return null
        frozenPaths = targets
        frozenSignature = scope.signature
        commitDispatchedForHold = true
        progress = 1f
        remainingSeconds = 0
        phase = HoldToDeletePhase.DELETING
        return targets
    }

    fun onDeletionFinished() {
        phase = HoldToDeletePhase.IDLE
        progress = 0f
        remainingSeconds = 3
        frozenPaths = emptyList()
        frozenSignature = ""
        commitDispatchedForHold = false
    }
}

private fun performConfirmHaptic(view: View, haptic: HapticFeedback) {
    val didConfirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    } else {
        false
    }
    if (!didConfirm) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
}

/**
 * Full-width Material 3 Expressive pill button requiring a continuous 3-second hold to delete
 * frozen Bin targets, paired with an accessible confirmation dialog for TalkBack & keyboard users.
 */
@Composable
fun HoldToDeleteButton(
    scope: BinDeletionScope,
    isDeleting: Boolean,
    onCommitDelete: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val coordinator = remember { HoldToDeleteCoordinator() }
    val latestScope by rememberUpdatedState(scope)
    val latestOnCommit by rememberUpdatedState(onCommitDelete)

    var buttonSize by remember { mutableStateOf(IntSize.Zero) }
    var showAccessibleConfirmDialog by remember { mutableStateOf(false) }
    var accessibleConfirmTargets by remember { mutableStateOf<List<String>>(emptyList()) }

    val resetAnimatable: Animatable<Float, AnimationVector1D> = remember { Animatable(0f) }
    var previousPhase by remember { mutableStateOf(HoldToDeletePhase.IDLE) }
    var lastHeldProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isDeleting) {
        if (!isDeleting && coordinator.phase == HoldToDeletePhase.DELETING) {
            coordinator.onDeletionFinished()
        }
    }

    LaunchedEffect(scope) {
        coordinator.onExternalStateChanged(scope)
    }

    LaunchedEffect(coordinator.phase) {
        when (coordinator.phase) {
            HoldToDeletePhase.HOLDING -> {
                previousPhase = HoldToDeletePhase.HOLDING
                resetAnimatable.stop()
                while (isActive && coordinator.phase == HoldToDeletePhase.HOLDING) {
                    withFrameNanos {
                        lastHeldProgress = coordinator.progress
                        val committed = coordinator.stepFrame(latestScope)
                        if (committed != null && committed.isNotEmpty()) {
                            performConfirmHaptic(view, haptic)
                            latestOnCommit(committed)
                        }
                    }
                }
            }
            HoldToDeletePhase.IDLE -> {
                if (previousPhase == HoldToDeletePhase.HOLDING && lastHeldProgress > 0.01f) {
                    resetAnimatable.snapTo(lastHeldProgress)
                    resetAnimatable.animateTo(
                        targetValue = 0f,
                        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.002f)
                    )
                } else {
                    resetAnimatable.snapTo(0f)
                }
                lastHeldProgress = 0f
                previousPhase = HoldToDeletePhase.IDLE
            }
            HoldToDeletePhase.DELETING -> {
                previousPhase = HoldToDeletePhase.DELETING
                resetAnimatable.snapTo(1f)
            }
        }
    }

    DisposableEffect(lifecycleOwner, coordinator) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                coordinator.cancelHold()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            coordinator.cancelHold()
        }
    }

    val effectivePhase = if (isDeleting) HoldToDeletePhase.DELETING else coordinator.phase
    val pressScale by animateFloatAsState(
        targetValue = if (effectivePhase == HoldToDeletePhase.HOLDING) 0.975f else 1f,
        animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.002f),
        label = "holdDeletePressScale"
    )
    val fillProgress = when (effectivePhase) {
        HoldToDeletePhase.HOLDING -> coordinator.progress
        HoldToDeletePhase.DELETING -> 1f
        HoldToDeletePhase.IDLE -> resetAnimatable.value
    }.coerceIn(0f, 1f)

    val labelText = when {
        effectivePhase == HoldToDeletePhase.DELETING -> "Deleting…"
        effectivePhase == HoldToDeletePhase.HOLDING -> "Keep holding • ${coordinator.remainingSeconds.coerceAtLeast(1)}s"
        scope.isEmpty -> "Bin is empty"
        scope.isFilteredOrAmbiguous -> "Clear filters to delete all • ${scope.frozenTargets.size}"
        else -> "Hold to delete all • 3s"
    }

    val openAccessibleDialog: () -> Unit = {
        val s = latestScope
        if (s.isEnabled && !s.isEmpty && !s.isFilteredOrAmbiguous && !isDeleting) {
            accessibleConfirmTargets = s.frozenTargets.map { it.path }
            if (accessibleConfirmTargets.isNotEmpty()) {
                showAccessibleConfirmDialog = true
            }
        }
    }

    val fillColor = MaterialTheme.colorScheme.error
    val containerColor = MaterialTheme.colorScheme.errorContainer
    val inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest

    val baseContentColor = if (scope.isEnabled || effectivePhase != HoldToDeletePhase.IDLE) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    }

    Surface(
        shape = CircleShape,
        color = if (scope.isEnabled || effectivePhase != HoldToDeletePhase.IDLE) containerColor else inactiveContainerColor,
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .onSizeChanged { buttonSize = it }
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (scope.isEnabled) {
                    "Hold for 3 seconds to permanently delete ${scope.frozenTargets.size} items in Bin. Activate for confirmation dialog."
                } else {
                    labelText
                }
                if (scope.isEnabled) {
                    onClick(label = "Delete all items permanently") {
                        openAccessibleDialog()
                        true
                    }
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (scope.isEnabled &&
                    keyEvent.type == KeyEventType.KeyUp &&
                    (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter || keyEvent.key == Key.Spacebar)
                ) {
                    openAccessibleDialog()
                    true
                } else {
                    false
                }
            }
            .pointerInput(scope.isEnabled, isDeleting) {
                if (!scope.isEnabled || isDeleting) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val sz = Size(buttonSize.width.toFloat(), buttonSize.height.toFloat())
                    if (!isPointerWithinButtonBounds(down.position, sz)) return@awaitEachGesture
                    if (!coordinator.beginHold(latestScope)) return@awaitEachGesture
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                coordinator.cancelHold()
                                break
                            }
                            val pointer = event.changes.firstOrNull { it.id == down.id }
                            if (pointer == null || !pointer.pressed || pointer.isConsumed) {
                                coordinator.cancelHold()
                                break
                            }
                            val liveSize = Size(buttonSize.width.toFloat(), buttonSize.height.toFloat())
                            if (!isPointerWithinButtonBounds(pointer.position, liveSize)) {
                                coordinator.cancelHold()
                                break
                            }
                            if (coordinator.phase != HoldToDeletePhase.HOLDING) {
                                break
                            }
                        }
                    } finally {
                        if (coordinator.phase == HoldToDeletePhase.HOLDING) {
                            coordinator.cancelHold()
                        }
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (fillProgress > 0f) {
                        val (startX, endX) = computeProgressFillBounds(size.width, fillProgress, isRtl)
                        val barWidth = (endX - startX).coerceAtLeast(0f)
                        if (barWidth > 0f) {
                            drawRect(
                                color = fillColor,
                                topLeft = Offset(startX, 0f),
                                size = Size(barWidth, size.height)
                            )
                        }
                    }
                }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            val activeTextColor: Color = if (fillProgress >= 0.45f) {
                MaterialTheme.colorScheme.onError
            } else {
                baseContentColor
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = activeTextColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = activeTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showAccessibleConfirmDialog) {
        val count = accessibleConfirmTargets.size
        AlertDialog(
            onDismissRequest = { showAccessibleConfirmDialog = false },
            icon = {
                Icon(
                    Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Delete all $count Bin item(s)?") },
            text = {
                Text("All $count item(s) currently shown in Bin will be permanently shredded and cannot be recovered.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccessibleConfirmDialog = false
                        val targets = coordinator.startAccessibleConfirmedDelete(latestScope)
                        if (targets != null && targets.isNotEmpty() && targets == accessibleConfirmTargets) {
                            performConfirmHaptic(view, haptic)
                            latestOnCommit(targets)
                        } else {
                            coordinator.cancelHold()
                        }
                    }
                ) {
                    Text("Delete permanently", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibleConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
