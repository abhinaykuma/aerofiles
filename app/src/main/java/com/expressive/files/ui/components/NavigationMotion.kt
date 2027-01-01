package com.expressive.files.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.MotionFeel
import com.expressive.files.ui.motion.MotionSpecs
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

internal fun swipeTarget(index: Int, count: Int, dx: Float, threshold: Float, rtl: Boolean): Int {
    val logical = if (rtl) dx else -dx
    val step = when {
        logical >= threshold -> 1
        logical <= -threshold -> -1
        else -> 0
    }
    return (index + step).coerceIn(0, (count - 1).coerceAtLeast(0))
}

internal fun revealRadius(width: Float, height: Float, x: Float, y: Float): Float =
    hypot(max(x, width - x), max(y, height - y))

internal fun canPull(page: AppDestination, current: AppDestination, enabled: Boolean) =
    enabled && page == current && page != AppDestination.TOOLS

@Composable
internal fun Modifier.swipeTabs(index: Int, count: Int, select: (Int) -> Unit): Modifier {
    if (count <= 1) return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val onSelect by rememberUpdatedState(select)
    return pointerInput(index, count, rtl) {
        val threshold = 36.dp.toPx()
        var dx = 0f
        detectHorizontalDragGestures(
            onDragStart = { dx = 0f },
            onDragEnd = {
                val next = swipeTarget(index, count, dx, threshold, rtl)
                if (next != index) onSelect(next)
            }
        ) { _, distance -> dx += distance }
    }
}

internal fun navigationTabs(standaloneBrowser: Boolean): List<AppDestination> =
    if (standaloneBrowser) listOf(AppDestination.HOME, AppDestination.TOOLS) else AppDestination.entries

// Files is a child of Overview on GitHub. Enum ordinals are not pager positions.
internal fun rootPage(route: AppDestination, tabs: List<AppDestination>) =
    tabs.indexOf(route).coerceAtLeast(0)

@Composable
internal fun DestinationPager(
    pager: PagerState,
    tabs: List<AppDestination>,
    current: AppDestination,
    category: FileCategory,
    motionFeel: MotionFeel,
    reveal: CategoryRevealCoordinator,
    enabled: Boolean,
    refreshing: Boolean,
    select: (AppDestination) -> Unit,
    refresh: () -> Unit,
    beyondViewportPageCount: Int = 0,
    content: @Composable (AppDestination) -> Unit
) {
    val browserOpen = current !in tabs
    val onSelect by rememberUpdatedState(select)
    val request = if (browserOpen) reveal.requestFor(current, category) else null
    val target = rootPage(current, tabs)
    val standalone = AppDestination.BROWSE !in tabs
    LaunchedEffect(current, category) {
        if (standalone) reveal.discardIfDifferent(current, category)
    }

    LaunchedEffect(pager, current) {
        if (browserOpen) return@LaunchedEffect
        if (pager.currentPage != target || pager.currentPageOffsetFraction != 0f) {
            // Finger input may interrupt the child animation. Keep observing the final page.
            launch { pager.animateScrollToPage(target, animationSpec = MotionSpecs.effectsSpring()) }.join()
        }
        snapshotFlow { if (pager.isScrollInProgress) null else pager.settledPage }.collect { settled ->
            if (settled != null && settled != target) onSelect(tabs[settled])
        }
    }

    CategoryRevealHost(
        coordinator = reveal,
        browserOpen = browserOpen,
        request = request,
        motionFeel = motionFeel,
        roots = {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = rootPrefetch(beyondViewportPageCount, standalone, request != null),
                userScrollEnabled = enabled && !browserOpen,
                flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = MotionSpecs.effectsSpring())
            ) { index ->
                val page = tabs[index]
                RefreshablePage(page, current, enabled, refreshing, refresh, content)
            }
        },
        browser = {
            RefreshablePage(AppDestination.BROWSE, current, enabled, refreshing, refresh, content)
        }
    )
}

@Composable
private fun RefreshablePage(
    page: AppDestination,
    current: AppDestination,
    enabled: Boolean,
    refreshing: Boolean,
    refresh: () -> Unit,
    content: @Composable (AppDestination) -> Unit
) {
    val pull = rememberPullToRefreshState()
    val active = canPull(page, current, enabled)
    val busy = active && refreshing
    PullToRefreshBox(
        isRefreshing = busy,
        onRefresh = { if (active && !busy) refresh() },
        state = pull,
        enabled = active,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                isRefreshing = busy,
                state = pull
            )
        }
    ) { content(page) }
}
