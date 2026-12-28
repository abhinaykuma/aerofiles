package com.expressive.files.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expressive.files.ui.reactive.reactiveTransform
import com.expressive.files.ui.reactive.rememberReactiveGestureState

/**
 * Gesture-reactive file row container backed by [rememberReactiveGestureState].
 *
 * - Swipe right continuously reveals a Material 3 pill for **Vault / Pin** (or **Recover** in Bin).
 * - Swipe left continuously reveals **Move to Bin** (or **Shred** in Bin).
 * - Dynamically scales the revealed icon (`0.6f -> 1.15f`) and morphs corner radius as drag approaches the
 *   armed threshold, triggering a haptic tick once armed and preserving release velocity via spring physics.
 */
@Composable
fun ReactiveFileRow(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    isTrashMode: Boolean = false,
    isVaultMode: Boolean = false,
    baseCorner: Dp = 22.dp,
    rightActionLabel: String = if (isTrashMode) "Recover" else if (isVaultMode) "Pin" else "Vault",
    rightActionIcon: ImageVector = if (isTrashMode) Icons.Rounded.RestoreFromTrash else if (isVaultMode) Icons.Rounded.Bookmark else Icons.Rounded.Lock,
    leftActionLabel: String = if (isTrashMode || isVaultMode) "Delete" else "Bin",
    leftActionIcon: ImageVector = Icons.Rounded.DeleteOutline,
    onSwipeRightCommit: () -> Unit,
    onSwipeLeftCommit: () -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    if (!enabled) {
        content(modifier)
        return
    }

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val maxDragPx = with(density) { 128.dp.toPx() }
    val gestureState = rememberReactiveGestureState(
        maxDragPx = maxDragPx,
        triggerThresholdFraction = 0.65f,
        hapticFeedback = haptic
    )

    val swipeDir by remember(gestureState) {
        derivedStateOf {
            when {
                gestureState.offsetPx > 2f -> 1
                gestureState.offsetPx < -2f -> -1
                else -> 0
            }
        }
    }
    val thresholdCrossed by remember(gestureState) {
        derivedStateOf { gestureState.isThresholdCrossed }
    }
    val pillShape = remember(baseCorner) { RoundedCornerShape(baseCorner) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(pillShape)
            .pointerInput(enabled) {
                detectHorizontalDragGestures(
                    onDragStart = { gestureState.startDrag() },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        gestureState.onDragDelta(
                            deltaPx = dragAmount,
                            uptimeMillis = change.uptimeMillis,
                            positionX = change.position.x,
                            positionY = change.position.y
                        )
                    },
                    onDragCancel = { gestureState.cancel() },
                    onDragEnd = {
                        when (gestureState.release()) {
                            1 -> onSwipeRightCommit()
                            -1 -> onSwipeLeftCommit()
                        }
                    }
                )
            }
    ) {
        // Revealed directional Material 3 Expressive backdrop pill (visible only while dragged;
        // scale/alpha updates happen strictly inside graphicsLayer to avoid drag recomposition).
        if (swipeDir > 0) {
            Surface(
                modifier = Modifier.matchParentSize(),
                shape = pillShape,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Icon(
                        imageVector = rightActionIcon,
                        contentDescription = rightActionLabel,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                val s = 0.60f + (gestureState.normalizedProgress * 0.55f)
                                scaleX = s
                                scaleY = s
                            }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (thresholdCrossed) "Release to $rightActionLabel" else rightActionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.graphicsLayer {
                            alpha = (0.4f + gestureState.normalizedProgress * 0.6f).coerceIn(0f, 1f)
                        }
                    )
                }
            }
        } else if (swipeDir < 0) {
            Surface(
                modifier = Modifier.matchParentSize(),
                shape = pillShape,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = if (thresholdCrossed) "Release for $leftActionLabel" else leftActionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.graphicsLayer {
                            alpha = (0.4f + gestureState.normalizedProgress * 0.6f).coerceIn(0f, 1f)
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = leftActionIcon,
                        contentDescription = leftActionLabel,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                val s = 0.60f + (gestureState.normalizedProgress * 0.55f)
                                scaleX = s
                                scaleY = s
                            }
                    )
                }
            }
        }

        content(Modifier.reactiveTransform(gestureState))
    }
}
