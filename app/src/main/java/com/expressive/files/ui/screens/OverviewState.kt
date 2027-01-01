package com.expressive.files.ui.screens

import com.expressive.files.data.FileManagerUiState

// Preserve HomeScreen's signature (including its profile) without retaining an old
// directory, search results, player, or transfer state in a precomposed Overview.
private val emptyOverview = FileManagerUiState()

internal fun FileManagerUiState.overviewState(): FileManagerUiState = emptyOverview.copy(
    hasAllFilesAccess = hasAllFilesAccess,
    hasMediaAccess = hasMediaAccess,
    recentFiles = recentFiles,
    volumes = volumes,
    categoryBuckets = categoryBuckets,
    categoryOrder = categoryOrder,
    homeSectionOrder = homeSectionOrder,
    cleanupSuggestions = cleanupSuggestions,
    cleanupScanStatus = cleanupScanStatus,
    isStorageCardExpanded = isStorageCardExpanded,
    isVaultUnlocked = isVaultUnlocked,
    appearance = appearance
)
