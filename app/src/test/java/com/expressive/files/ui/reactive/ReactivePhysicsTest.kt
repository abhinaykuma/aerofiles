package com.expressive.files.ui.reactive

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactivePhysicsTest {

    private class RecordingHaptic : HapticFeedback {
        val events = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events += hapticFeedbackType
        }
    }

    @Test
    fun gestureState_tracksNormalizedProgressAndFiresSingleHapticAtThreshold() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val haptic = RecordingHaptic()
        val state = ReactiveGestureState(
            scope = scope,
            hapticFeedback = haptic,
            maxDragPx = 200f,
            triggerThresholdFraction = 0.5f
        )

        state.startDrag()
        state.onDragDelta(deltaPx = 50f, uptimeMillis = 10L, positionX = 50f, positionY = 0f)
        assertFalse(state.isThresholdCrossed)
        assertEquals(0.25f, state.normalizedProgress, 0.01f)
        assertEquals(0, haptic.events.size)

        // Cross 50% threshold (100px+)
        state.onDragDelta(deltaPx = 70f, uptimeMillis = 24L, positionX = 120f, positionY = 0f)
        assertTrue(state.isThresholdCrossed)
        assertEquals(1, haptic.events.size)
        assertEquals(HapticFeedbackType.TextHandleMove, haptic.events.first())

        // Drag further without re-firing duplicate haptic on same side
        state.onDragDelta(deltaPx = 40f, uptimeMillis = 40L, positionX = 160f, positionY = 0f)
        assertEquals(1, haptic.events.size)

        scope.cancel()
    }

    @Test
    fun scrollController_tracksOffsetDirectionAndCollapseFraction() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ReactiveScrollController(scope = scope, maxCollapsePx = 100f)

        controller.onPreScroll(Offset(0f, -60f), NestedScrollSource.UserInput)
        assertTrue(controller.isScrollingDown)
        assertEquals(60f, controller.scrollOffset, 0.01f)
        assertEquals(0.6f, controller.collapseFraction, 0.01f)
        assertTrue(controller.tiltDegrees in -3f..3f)

        controller.onPreScroll(Offset(0f, 30f), NestedScrollSource.UserInput)
        assertFalse(controller.isScrollingDown)
        assertEquals(30f, controller.scrollOffset, 0.01f)
        assertEquals(0.3f, controller.collapseFraction, 0.01f)

        scope.cancel()
    }
}
