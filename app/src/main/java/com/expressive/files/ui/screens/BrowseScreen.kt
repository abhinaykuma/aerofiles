package com.expressive.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.UiDensity
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.ColorTagBadge
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.components.ReactiveFileRow
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.motion.bouncyGridItemPlacement
import com.expressive.files.ui.motion.bouncyItemPlacement
import com.expressive.files.ui.motion.checkboxStripDragSelect
import com.expressive.files.ui.motion.photoGridDragSelect
import com.expressive.files.ui.motion.photoListDragSelect
import com.expressive.files.ui.reactive.rememberReactiveScrollController
import com.expressive.files.ui.reactive.scrollLinkedCollapse
import com.expressive.files.ui.reactive.velocityTilt
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.LocalUiDensity

@Composable
fun BrowseScreen(
    state: FileManagerUiState,
    pagedFiles: LazyPagingItems<FileItem>? = null,
    onRequestStoragePermission: () -> Unit,
    onSelectVolume: (StorageVolumeInfo) -> Unit,
    onSelectCategoryFilter: (FileCategory) -> Unit,
    onSelectColorTagFilter: (ColorTag?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onTogglePdfContentSearch: () -> Unit,
    onOpenSortSheet: () -> Unit,
    onToggleGridView: () -> Unit,
    onToggleDualPane: () -> Unit,
    onBreadcrumbClick: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onOpenFileOrFolder: (FileItem) -> Unit,
    onOpenFileDetails: (FileItem) -> Unit,
    onSelectionChange: (Set<String>) -> Unit,
    onToggleFileSelection: (String) -> Unit,
    onPasteClipboard: () -> Unit,
    onUnlockVault: () -> Unit,
    onPlayAudioQueue: (List<FileItem>, Int) -> Unit,
    onShuffleAudioQueue: (List<FileItem>) -> Unit,
    onAddTab: () -> Unit = {},
    onSelectTab: (Int) -> Unit = {},
    onCloseTab: (Int) -> Unit = {},
    onRecoverFile: (FileItem) -> Unit = {},
    onRecoverAllFromBin: () -> Unit = {},
    onDeleteAllFromBin: () -> Unit = {},
    onSwipeRightFile: (FileItem) -> Unit = {},
    onSwipeLeftFile: (FileItem) -> Unit = {},
    onChangeVaultLock: () -> Unit = {},
    onLockVault: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    val scrollController = rememberReactiveScrollController(maxCollapsePx = 180f)
    val isAudioMode = state.activeCategoryFilter == FileCategory.AUDIO &&
        !state.isDualPane &&
        state.currentVolumeKind == StorageVolumeKind.INTERNAL

    var activeAudioTab by remember { mutableStateOf(AudioGroupTab.SONGS) }
    var activeAudioGroupKey by remember { mutableStateOf<String?>(null) }
    var activeAudioGroupTitle by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.activeCategoryFilter) {
        if (state.activeCategoryFilter != FileCategory.AUDIO) {
            activeAudioGroupKey = null
            activeAudioGroupTitle = null
        }
    }

    BackHandler(enabled = isAudioMode && activeAudioGroupKey != null) {
        activeAudioGroupKey = null
        activeAudioGroupTitle = null
    }

    val audioBuckets = remember(state.directoryItems, isAudioMode) {
        if (!isAudioMode) Triple(emptyList<AudioGroupBucket>(), emptyList<AudioGroupBucket>(), emptyList<AudioGroupBucket>())
        else {
            val albums = state.directoryItems
                .groupBy { it.album?.takeIf { a -> a.isNotBlank() } ?: "Single / Unknown Album" }
                .entries.sortedBy { it.key.lowercase() }
                .map { (album, list) ->
                    AudioGroupBucket(
                        key = "album:$album",
                        title = album,
                        subtitle = "${list.firstOrNull()?.artist ?: "Various Artists"} • ${list.size} track(s)",
                        tracks = list
                    )
                }
            val artists = state.directoryItems
                .groupBy { it.artist?.takeIf { a -> a.isNotBlank() } ?: "Unknown Artist" }
                .entries.sortedBy { it.key.lowercase() }
                .map { (artist, list) ->
                    AudioGroupBucket(
                        key = "artist:$artist",
                        title = artist,
                        subtitle = "${list.size} track(s)",
                        tracks = list
                    )
                }
            val folders = state.directoryItems
                .groupBy { it.parentPath.ifBlank { "Device Audio" } }
                .entries.sortedBy { it.key.substringAfterLast('/').lowercase() }
                .map { (folderPath, list) ->
                    AudioGroupBucket(
                        key = "folder:$folderPath",
                        title = folderPath.substringAfterLast('/').ifBlank { "Music" },
                        subtitle = "${list.size} track(s)",
                        tracks = list
                    )
                }
            Triple(albums, artists, folders)
        }
    }

    val visibleItems = remember(state.directoryItems, isAudioMode, activeAudioGroupKey, audioBuckets) {
        val raw = if (!isAudioMode || activeAudioGroupKey == null) {
            state.directoryItems
        } else {
            (audioBuckets.first + audioBuckets.second + audioBuckets.third)
                .firstOrNull { it.key == activeAudioGroupKey }
                ?.tracks
                ?: state.directoryItems
        }
        raw.distinctBy { it.path }
    }

    val currentPlayingPath = state.audioState.currentTrack?.path
    val isPagedCandidate = !isAudioMode && state.searchQuery.isBlank() && pagedFiles != null
    val isPagedLoading = isPagedCandidate && pagedFiles?.loadState?.refresh is LoadState.Loading
    val usePagedSource = isPagedCandidate &&
        (pagedFiles?.itemCount ?: 0) > 0 &&
        !(state.isLoading && state.directoryItems.isEmpty())
    val gridColumns = state.appearance.gridColumns.coerceIn(2, 4)
    val showFileExtensions = state.appearance.showFileExtensions
    val snapshotItems = if (usePagedSource) pagedFiles?.itemSnapshotList?.items else null
    val itemKeys = remember(usePagedSource, snapshotItems, visibleItems) {
        if (usePagedSource && snapshotItems != null) {
            snapshotItems.map { it.path }
        } else {
            visibleItems.map { it.path }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 8.dp)
    ) {
        // Pill SearchBar + view controls (reactively morphs height & corner radius on scroll)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .scrollLinkedCollapse(
                    controller = scrollController,
                    minScaleY = 0.88f,
                    expandedCorner = 24.dp,
                    collapsedCorner = 14.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.pathBreadcrumbs.size > 1) {
                BouncyIconButton(
                    onClick = onNavigateUp,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Navigate up"
                )
            }
            SearchPillBar(
                query = state.searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = "Search files & documents…",
                modifier = Modifier.weight(1f)
            )
            BouncyIconButton(
                onClick = onToggleGridView,
                icon = if (state.isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                contentDescription = "Toggle grid or list",
                active = state.isGridView
            )
            BouncyIconButton(
                onClick = onToggleDualPane,
                icon = Icons.Rounded.Splitscreen,
                contentDescription = "Toggle dual-pane",
                active = state.isDualPane
            )
            BouncyIconButton(
                onClick = onOpenSortSheet,
                icon = Icons.AutoMirrored.Rounded.Sort,
                contentDescription = "Sort options"
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Multi-Tab Strip (Copy/Cut in one tab, switch tab, Paste in another)
        if (state.browserTabs.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(state.browserTabs, key = { _, tab -> tab.id }) { idx, tab ->
                    val isActive = idx == state.activeBrowserTabIndex
                    Surface(
                        shape = CircleShape,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        contentColor = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 136.dp)
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.94f) { onSelectTab(idx) }
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 12.dp,
                                end = if (state.browserTabs.size > 1) 10.dp else 16.dp,
                                top = 10.dp,
                                bottom = 10.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                contentColor = if (isActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = idx.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (state.browserTabs.size > 1) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .bouncyClick(pressedScale = 0.85f) { onCloseTab(idx) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Close tab",
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "add_browser_tab") {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.92f, onClick = onAddTab)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "New tab", modifier = Modifier.size(18.dp))
                            Text("Tab", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Physical volumes switcher only when external storage (SD/USB) is mounted — no Private Vault or Recycle Bin suggestions at top
        val switchableVolumes = remember(state.volumes) {
            state.volumes.filter {
                it.kind == StorageVolumeKind.INTERNAL || it.kind == StorageVolumeKind.REMOVABLE
            }
        }
        if (switchableVolumes.size > 1) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(switchableVolumes, key = { it.id }) { vol ->
                    BouncyFilterChip(
                        selected = state.currentVolumeId == vol.id,
                        onClick = { onSelectVolume(vol) },
                        label = vol.label
                    )
                }
            }
        }

        // Show active category reset badge only when navigated from Overview Categories
        if (state.currentVolumeKind == StorageVolumeKind.INTERNAL &&
            state.activeCategoryFilter != FileCategory.ALL &&
            state.searchQuery.isBlank()
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BouncyFilterChip(
                    selected = true,
                    onClick = { onSelectCategoryFilter(FileCategory.ALL) },
                    label = "${state.activeCategoryFilter.label}  ✕"
                )
            }
        }

        // Integrated Audio Sub-Filters (Songs / Albums / Artists / Folders + Shuffle)
        if (isAudioMode) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(AudioGroupTab.entries, key = { "aud_tab_${it.name}" }) { tab ->
                    BouncyFilterChip(
                        selected = activeAudioTab == tab && activeAudioGroupKey == null,
                        onClick = {
                            activeAudioTab = tab
                            activeAudioGroupKey = null
                            activeAudioGroupTitle = null
                        },
                        label = tab.label
                    )
                }
                if (visibleItems.isNotEmpty() && (activeAudioTab == AudioGroupTab.SONGS || activeAudioGroupKey != null)) {
                    item(key = "aud_shuffle_action") {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .bouncyClick(pressedScale = 0.93f) {
                                    onShuffleAudioQueue(visibleItems)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("Shuffle (${visibleItems.size})", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            if (activeAudioGroupKey != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.94f) {
                                activeAudioGroupKey = null
                                activeAudioGroupTitle = null
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(15.dp))
                            Text(activeAudioTab.label, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = activeAudioGroupTitle.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Breadcrumbs
        if (state.pathBreadcrumbs.isNotEmpty() && state.activeCategoryFilter == FileCategory.ALL) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(state.pathBreadcrumbs, key = { "bc_${it.path}" }) { crumb ->
                    val isCurrent = crumb.path == state.currentPath
                    val label = if (crumb == state.pathBreadcrumbs.firstOrNull()) {
                        state.volumes.firstOrNull { it.id == state.currentVolumeId }?.label ?: crumb.label
                    } else {
                        crumb.label
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.bouncyClick { onBreadcrumbClick(crumb.path) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (!isCurrent) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Unlocked Vault quick-actions banner (Change PIN/Password/Pattern or Lock anytime)
        AnimatedVisibility(
            visible = state.currentVolumeKind == StorageVolumeKind.VAULT &&
                state.isVaultUnlocked &&
                !state.isSelectionMode,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Vault (${state.vaultSettings.lockType.label})",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    BouncyButton(
                        onClick = onChangeVaultLock,
                        leadingIcon = Icons.Rounded.Security,
                        text = "Change Lock",
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    BouncyIconButton(
                        onClick = onLockVault,
                        icon = Icons.Rounded.Lock,
                        contentDescription = "Lock Vault",
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        size = 40.dp
                    )
                }
            }
        }

        // Bin quick-recovery & delete-all banner
        var showEmptyBinDialog by remember { mutableStateOf(false) }
        if (showEmptyBinDialog) {
            AlertDialog(
                onDismissRequest = { showEmptyBinDialog = false },
                title = { Text("Delete all items in Bin?") },
                text = { Text("All ${visibleItems.size} item(s) in the Bin will be permanently shredded and cannot be recovered.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showEmptyBinDialog = false
                            onDeleteAllFromBin()
                        }
                    ) {
                        Text("Delete All", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEmptyBinDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = state.currentVolumeKind == StorageVolumeKind.TRASH &&
                visibleItems.isNotEmpty() &&
                !state.isSelectionMode,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${visibleItems.size} item(s) in Bin",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BouncyButton(
                            onClick = onRecoverAllFromBin,
                            leadingIcon = Icons.Rounded.RestoreFromTrash,
                            text = "Recover All",
                            modifier = Modifier.weight(1f)
                        )
                        BouncyButton(
                            onClick = { showEmptyBinDialog = true },
                            leadingIcon = Icons.Rounded.DeleteForever,
                            text = "Delete All",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Paste clipboard banner
        AnimatedVisibility(
            visible = state.clipboard != null && !state.isSelectionMode,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            state.clipboard?.let { clip ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${clip.items.size} staged to ${clip.mode.name.lowercase()}", style = MaterialTheme.typography.labelLarge)
                        BouncyButton(onClick = onPasteClipboard, leadingIcon = Icons.Rounded.ContentPaste, text = "Paste here")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (state.currentVolumeKind == StorageVolumeKind.VAULT && !state.isVaultUnlocked) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(corner), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(30.dp))
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        val vs = state.vaultSettings
                        Text(
                            text = if (vs.isConfigured) "Vault Locked" else "Set Up Vault",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (vs.isConfigured) {
                                "Files inside Vault are AES256-GCM encrypted. Unlock with ${vs.lockType.label}."
                            } else {
                                "Create a PIN, Password, or Pattern lock to protect AES256-GCM encrypted files."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        BouncyButton(
                            onClick = onUnlockVault,
                            leadingIcon = Icons.Rounded.Lock,
                            text = if (vs.isConfigured) "Unlock Vault" else "Create Vault Lock"
                        )
                    }
                }
            }
        } else if (!state.hasAllFilesAccess &&
            (state.currentVolumeKind == StorageVolumeKind.INTERNAL || state.currentVolumeKind == StorageVolumeKind.REMOVABLE) &&
            state.activeCategoryFilter == FileCategory.ALL &&
            state.searchQuery.isBlank()
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(corner), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                        Spacer(modifier = Modifier.height(14.dp))
                        Text("All Files Access Needed", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Allow All Files Access in Settings to browse directories, search inside PDFs, and manage files.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(18.dp))
                        BouncyButton(onClick = onRequestStoragePermission, leadingIcon = Icons.Rounded.FolderOpen, text = "Grant Access")
                    }
                }
            }
        } else if (state.isDualPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .bouncyContentSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PaneColumn(
                    title = state.pathBreadcrumbs.lastOrNull()?.label ?: "Primary",
                    files = state.directoryItems,
                    selectedPaths = state.selectedPaths,
                    onClickFile = onOpenFileOrFolder,
                    onLongPressFile = { onToggleFileSelection(it.path) },
                    modifier = Modifier.weight(1f)
                )
                PaneColumn(
                    title = "Downloads",
                    files = state.secondaryPaneItems,
                    selectedPaths = state.selectedPaths,
                    onClickFile = onOpenFileOrFolder,
                    onLongPressFile = { onToggleFileSelection(it.path) },
                    modifier = Modifier.weight(1f)
                )
            }
        } else if ((state.isLoading && state.directoryItems.isEmpty()) ||
            (isPagedLoading && visibleItems.isEmpty() && !usePagedSource)
        ) {
            CategorySkeletonShimmer(
                isGridView = state.isGridView,
                gridColumns = gridColumns,
                corner = corner,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isAudioMode && activeAudioTab != AudioGroupTab.SONGS && activeAudioGroupKey == null) {
            val groups = when (activeAudioTab) {
                AudioGroupTab.ALBUMS -> audioBuckets.first
                AudioGroupTab.ARTISTS -> audioBuckets.second
                AudioGroupTab.FOLDERS -> audioBuckets.third
                AudioGroupTab.SONGS -> emptyList()
            }
            if (groups.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No audio groups found.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (state.isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items = groups, key = { it.key }, contentType = { "audio_group_grid" }) { grp ->
                        AudioGroupCard(
                            group = grp,
                            tab = activeAudioTab,
                            corner = corner,
                            onClick = {
                                activeAudioGroupKey = grp.key
                                activeAudioGroupTitle = grp.title
                            },
                            onPlayGroup = {
                                if (grp.tracks.isNotEmpty()) onPlayAudioQueue(grp.tracks, 0)
                            }
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = groups, key = { it.key }, contentType = { "audio_group_list" }) { grp ->
                        AudioGroupCard(
                            group = grp,
                            tab = activeAudioTab,
                            corner = corner,
                            onClick = {
                                activeAudioGroupKey = grp.key
                                activeAudioGroupTitle = grp.title
                            },
                            onPlayGroup = {
                                if (grp.tracks.isNotEmpty()) onPlayAudioQueue(grp.tracks, 0)
                            }
                        )
                    }
                }
            }
        } else if (state.isGridView) {
            val gridState = rememberLazyGridState()
            val pFiles = pagedFiles
            if (!usePagedSource && visibleItems.isEmpty() && !state.isLoading && !isPagedLoading) {
                Box(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No files here", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (state.searchQuery.isNotBlank()) "No filename or PDF text matched \"${state.searchQuery}\"."
                                else if (isAudioMode) "No audio files matched in this view."
                                else "Tap + to create a folder or paste copied items.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollController)
                        .photoGridDragSelect(
                            lazyGridState = gridState,
                            itemKeys = itemKeys,
                            selectedPaths = state.selectedPaths,
                            onSelectionChange = onSelectionChange
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (usePagedSource && pFiles != null) {
                        items(
                            count = pFiles.itemCount,
                            key = pFiles.itemKey { it.path },
                            contentType = pFiles.itemContentType { if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { idx ->
                            val file = pFiles[idx] ?: return@items
                            val isPlaying = file.path == currentPlayingPath
                            FileGridCard(
                                file = file,
                                corner = corner,
                                showFileExtensions = showFileExtensions,
                                selectionMode = state.isSelectionMode,
                                selected = file.path in state.selectedPaths,
                                isPlaying = isPlaying,
                                onClick = { onOpenFileOrFolder(file) },
                                onLongClick = { onToggleFileSelection(file.path) },
                                modifier = Modifier.velocityTilt(scrollController, tiltFactor = 0.55f)
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = visibleItems,
                            key = { _, it -> it.path },
                            contentType = { _, it -> if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { idx, file ->
                            val isPlaying = file.path == currentPlayingPath
                            FileGridCard(
                                file = file,
                                corner = corner,
                                showFileExtensions = showFileExtensions,
                                selectionMode = state.isSelectionMode,
                                selected = file.path in state.selectedPaths,
                                isPlaying = isPlaying,
                                onClick = {
                                    if (!state.isSelectionMode && isAudioMode) {
                                        onPlayAudioQueue(visibleItems, idx)
                                    } else {
                                        onOpenFileOrFolder(file)
                                    }
                                },
                                onLongClick = { onToggleFileSelection(file.path) },
                                modifier = Modifier
                                    .bouncyGridItemPlacement(this)
                                    .velocityTilt(scrollController, tiltFactor = 0.55f)
                            )
                        }
                    }
                }
            }
        } else {
            val listState = rememberLazyListState()
            val pFiles = pagedFiles
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollController)
                        .photoListDragSelect(
                            lazyListState = listState,
                            itemKeys = itemKeys,
                            selectedPaths = state.selectedPaths,
                            onSelectionChange = onSelectionChange
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!usePagedSource && visibleItems.isEmpty() && !state.isLoading && !isPagedLoading) {
                        item(key = "empty", contentType = "empty") {
                            Surface(
                                shape = RoundedCornerShape(corner),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("No files here", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (state.searchQuery.isNotBlank()) "No filename or PDF text matched \"${state.searchQuery}\"."
                                        else if (isAudioMode) "No audio files matched in this view."
                                        else "Tap + to create a folder or paste copied items.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else if (usePagedSource && pFiles != null) {
                        items(
                            count = pFiles.itemCount,
                            key = pFiles.itemKey { it.path },
                            contentType = pFiles.itemContentType { if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { idx ->
                            val file = pFiles[idx] ?: return@items
                            val isPlaying = file.path == currentPlayingPath
                            ReactiveFileRow(
                                enabled = !state.isSelectionMode && !isAudioMode && !file.isDirectory,
                                isTrashMode = state.currentVolumeKind == StorageVolumeKind.TRASH,
                                isVaultMode = state.currentVolumeKind == StorageVolumeKind.VAULT,
                                baseCorner = corner,
                                onSwipeRightCommit = { onSwipeRightFile(file) },
                                onSwipeLeftCommit = { onSwipeLeftFile(file) },
                                modifier = Modifier.velocityTilt(scrollController, tiltFactor = 0.55f)
                            ) { dragMod ->
                                FileListRowCard(
                                    file = file,
                                    corner = corner,
                                    showFileExtensions = showFileExtensions,
                                    selectionMode = state.isSelectionMode,
                                    selected = file.path in state.selectedPaths,
                                    isPlaying = isPlaying,
                                    onClick = { onOpenFileOrFolder(file) },
                                    onDetails = { onOpenFileDetails(file) },
                                    onRecover = { onRecoverFile(file) },
                                    onLongClick = { onToggleFileSelection(file.path) },
                                    modifier = dragMod
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = visibleItems,
                            key = { _, it -> it.path },
                            contentType = { _, it -> if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { idx, file ->
                            val isPlaying = file.path == currentPlayingPath
                            ReactiveFileRow(
                                enabled = !state.isSelectionMode && !isAudioMode && !file.isDirectory,
                                isTrashMode = state.currentVolumeKind == StorageVolumeKind.TRASH,
                                isVaultMode = state.currentVolumeKind == StorageVolumeKind.VAULT,
                                baseCorner = corner,
                                onSwipeRightCommit = { onSwipeRightFile(file) },
                                onSwipeLeftCommit = { onSwipeLeftFile(file) },
                                modifier = Modifier
                                    .bouncyItemPlacement(this)
                                    .velocityTilt(scrollController, tiltFactor = 0.55f)
                            ) { dragMod ->
                                FileListRowCard(
                                    file = file,
                                    corner = corner,
                                    showFileExtensions = showFileExtensions,
                                    selectionMode = state.isSelectionMode,
                                    selected = file.path in state.selectedPaths,
                                    isPlaying = isPlaying,
                                    onClick = {
                                        if (!state.isSelectionMode && isAudioMode) {
                                            onPlayAudioQueue(visibleItems, idx)
                                        } else {
                                            onOpenFileOrFolder(file)
                                        }
                                    },
                                    onDetails = { onOpenFileDetails(file) },
                                    onRecover = { onRecoverFile(file) },
                                    onLongClick = { onToggleFileSelection(file.path) },
                                    modifier = dragMod
                                )
                            }
                        }
                    }
                }

                // Direct drag-to-select checkbox column overlay when in Selection Mode
                if (state.isSelectionMode && itemKeys.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 16.dp)
                            .width(44.dp)
                            .fillMaxHeight()
                            .checkboxStripDragSelect(
                                lazyListState = listState,
                                itemKeys = itemKeys,
                                selectedPaths = state.selectedPaths,
                                onSelectionChange = onSelectionChange
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPillBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.height(46.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp).bouncyClick { onQueryChange("") })
            }
        }
    }
}

private fun FileItem.displayName(showFileExtensions: Boolean): String =
    if (!showFileExtensions && !isDirectory && name.contains('.')) {
        name.substringBeforeLast('.')
    } else {
        name
    }

@Composable
private fun FileListRowCard(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    showFileExtensions: Boolean = true,
    selectionMode: Boolean,
    selected: Boolean,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onRecover: () -> Unit = {},
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiDensity = LocalUiDensity.current
    val verticalPadding = when (uiDensity) {
        UiDensity.COMPACT -> 9.dp
        UiDensity.STANDARD -> 13.dp
        UiDensity.COMFORTABLE -> 17.dp
    }
    val bg by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "fileRowBg"
    )
    val rowCorner = if (selected || isPlaying) 16.dp else corner
    val shape = RoundedCornerShape(rowCorner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected || isPlaying) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .bouncyClick(
                pressedScale = if (file.category == FileCategory.AUDIO) 0.94f else 0.97f,
                onLongClick = onLongClick,
                onClick = onClick
            ),
        shape = shape,
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = verticalPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit
            ) {
                Row {
                    SquircleCheckbox(checked = selected)
                    Spacer(modifier = Modifier.width(10.dp))
                }
            }
            FileThumbnailBox(
                file = file,
                size = 46.dp,
                decodeSizePx = 256
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.displayName(showFileExtensions),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val meta = if (file.category == FileCategory.AUDIO) {
                        listOfNotNull(file.artist ?: file.album, file.durationLabel ?: file.sizeLabel).joinToString(" • ")
                    } else {
                        "${file.sizeLabel} • ${file.modifiedLabel}"
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    file.colorTag?.let { ColorTagBadge(it) }
                }
                file.matchedSnippet?.let { snippet ->
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isPlaying && !selectionMode) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Playing",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 6.dp).size(20.dp)
                )
            }
            if (!selectionMode) {
                if (file.volumeKind == StorageVolumeKind.TRASH) {
                    BouncyIconButton(
                        onClick = onRecover,
                        icon = Icons.Rounded.RestoreFromTrash,
                        contentDescription = "Recover file",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        size = 36.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                BouncyIconButton(onClick = onDetails, icon = Icons.Rounded.MoreVert, contentDescription = "Options", size = 36.dp)
            }
        }
    }
}

@Composable
private fun FileGridCard(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    showFileExtensions: Boolean = true,
    selectionMode: Boolean,
    selected: Boolean,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MotionSpecs.colorSpring(),
        label = "gridCardBg"
    )
    val shape = RoundedCornerShape(corner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected || isPlaying) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .bouncyClick(onLongClick = onLongClick, onClick = onClick),
        shape = shape,
        color = bg
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileThumbnailBox(
                    file = file,
                    size = 56.dp,
                    decodeSizePx = 256
                )
                if (selectionMode) {
                    SquircleCheckbox(checked = selected)
                } else if (isPlaying) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Playing",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = file.displayName(showFileExtensions),
                style = MaterialTheme.typography.bodyLarge,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(file.durationLabel ?: file.sizeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            file.colorTag?.let {
                Spacer(modifier = Modifier.height(6.dp))
                ColorTagBadge(it)
            }
        }
    }
}

@Composable
internal fun SquircleCheckbox(checked: Boolean) {
    val bg by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = MotionSpecs.colorSpring(),
        label = "chkBg"
    )
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.5.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PaneColumn(
    title: String,
    files: List<FileItem>,
    selectedPaths: Set<String>,
    onClickFile: (FileItem) -> Unit,
    onLongPressFile: (FileItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    val scrollController = rememberReactiveScrollController(maxCollapsePx = 180f)
    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(topStart = corner, topEnd = corner),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        LazyColumn(
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "pane_hdr_$title", contentType = "header") {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            }
            items(
                files,
                key = { "pane_${title}_${it.path}" },
                contentType = { if (it.isDirectory) "folder" else it.mimeCategory }
            ) { file ->
                val selected = file.path in selectedPaths
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bouncyClick(pressedScale = 0.95f, onLongClick = { onLongPressFile(file) }, onClick = { onClickFile(file) })
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (file.isDirectory) Icons.Rounded.Folder else categoryIcon(file.category), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(file.sizeLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private enum class AudioGroupTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders")
}

private data class AudioGroupBucket(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<FileItem>
)

@Composable
private fun AudioGroupCard(
    group: AudioGroupBucket,
    tab: AudioGroupTab,
    corner: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onPlayGroup: () -> Unit
) {
    val firstTrack = group.tracks.firstOrNull()
    val shape = RoundedCornerShape(corner)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .bouncyClick(pressedScale = 0.97f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (tab == AudioGroupTab.ALBUMS && firstTrack != null) {
                FileThumbnailBox(file = firstTrack, size = 46.dp, decodeSizePx = 128)
            } else {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (tab) {
                            AudioGroupTab.ARTISTS -> Icons.Rounded.Person
                            AudioGroupTab.FOLDERS -> Icons.Rounded.Folder
                            else -> Icons.Rounded.Album
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = group.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BouncyIconButton(
                onClick = onPlayGroup,
                icon = Icons.Rounded.PlayArrow,
                contentDescription = "Play group",
                size = 38.dp
            )
        }
    }
}

@Composable
private fun CategorySkeletonShimmer(
    isGridView: Boolean,
    gridColumns: Int = 2,
    corner: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    var pulseHigh by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(650L)
            pulseHigh = !pulseHigh
        }
    }
    val shimmerAlpha by animateFloatAsState(
        targetValue = if (pulseHigh) 0.72f else 0.34f,
        animationSpec = MotionSpecs.smoothBouncySpring(),
        label = "skeletonPulse"
    )
    val baseColor = MaterialTheme.colorScheme.surfaceContainerLow
    val placeholderColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = shimmerAlpha)

    if (isGridView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns.coerceIn(2, 4)),
            modifier = modifier,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(6, key = { "skel_g_$it" }, contentType = { "skeleton" }) {
                Surface(shape = RoundedCornerShape(corner), color = baseColor) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(placeholderColor)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(16.dp)
                                .clip(CircleShape)
                                .background(placeholderColor)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(placeholderColor)
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(7, key = { "skel_l_$it" }, contentType = { "skeleton" }) {
                Surface(shape = RoundedCornerShape(corner), color = baseColor, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(placeholderColor)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(16.dp)
                                    .clip(CircleShape)
                                    .background(placeholderColor)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.42f)
                                    .height(12.dp)
                                    .clip(CircleShape)
                                    .background(placeholderColor)
                            )
                        }
                    }
                }
            }
        }
    }
}
