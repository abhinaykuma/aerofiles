package com.expressive.files.perf

import androidx.compose.runtime.Composable
import com.expressive.files.data.FileManagerUiState

// The compiler inlines the work itself in all production distributions.
internal inline fun <T> traceWork(name: String, block: () -> T): T = block()

@Composable
internal fun TrackPerformance(state: FileManagerUiState) = Unit
