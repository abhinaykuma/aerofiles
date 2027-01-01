package com.expressive.files.perf

import androidx.activity.compose.LocalActivity
import android.os.Build
import android.os.Trace
import android.util.Log
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeKind
import java.util.concurrent.atomic.AtomicInteger

private const val SCREEN = "AeroSurface"
private const val TAG = "AeroPhase1"
private val cookies = AtomicInteger()

// Async slices can span a coroutine suspension and a change of dispatcher.
internal suspend fun <T> traceWork(name: String, block: suspend () -> T): T {
    if (Build.VERSION.SDK_INT < 29 || !Trace.isEnabled()) return block()
    val cookie = cookies.incrementAndGet()
    Trace.beginAsyncSection(name, cookie)
    return try {
        block()
    } finally {
        Trace.endAsyncSection(name, cookie)
    }
}

private fun screen(state: FileManagerUiState): SurfaceTag = when {
    !state.launchReady -> SurfaceTag.STARTUP
    state.showSettings -> SurfaceTag.SETTINGS
    state.showGlobalSearch -> SurfaceTag.SEARCH
    state.currentDestination == AppDestination.HOME -> SurfaceTag.OVERVIEW
    state.currentDestination == AppDestination.TOOLS -> SurfaceTag.TOOLS
    state.currentVolumeKind == StorageVolumeKind.VAULT -> SurfaceTag.OTHER
    state.activeCategoryFilter == FileCategory.IMAGES -> SurfaceTag.IMAGES
    state.activeCategoryFilter == FileCategory.VIDEOS -> SurfaceTag.VIDEOS
    state.activeCategoryFilter != FileCategory.ALL -> SurfaceTag.CATEGORY
    else -> SurfaceTag.FILES
}

@Composable
internal fun TrackPerformance(state: FileManagerUiState) {
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    val holder = remember(view) { PerformanceMetricsState.getHolderForHierarchy(view) }
    val surface = screen(state)

    // First usable Overview may be cached. No need to wait for the full refresh.
    ReportDrawnWhen {
        state.launchReady && when (state.currentDestination) {
            AppDestination.HOME -> (!state.hasAllFilesAccess && !state.hasMediaAccess) || state.categoryBuckets.isNotEmpty()
            AppDestination.BROWSE -> !state.isLoading
            AppDestination.TOOLS -> true
        }
    }
    DisposableEffect(owner, window) {
        val counts = FrameSummary()
        val tracker = JankStats.createAndTrack(window) { frame ->
            val label = frame.states.lastOrNull { it.key == SCREEN }?.value
            counts.record(SurfaceTag.fromLabel(label), frame.frameDurationUiNanos, frame.isJank)
        }
        fun stop() {
            tracker.isTrackingEnabled = false
            for ((tag, total) in counts.drain()) {
                Log.i(TAG, "surface=$tag frames=${total.frames} janky=${total.janky} maxUiNs=${total.maxUiNs}")
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> tracker.isTrackingEnabled = true
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            stop()
            holder.state?.removeState(SCREEN)
        }
    }
    DisposableEffect(surface, holder) {
        holder.state?.putState(SCREEN, surface.name)
        onDispose { holder.state?.removeState(SCREEN) }
    }
}
