package com.expressive.files.ui.screens

import com.expressive.files.data.canPasteHere
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.expressive.files.ui.components.swipeTabs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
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

@Composable
fun BrowseScreen(
    state: FileManagerUiState,
    modifier: Modifier = Modifier,
    pagedFiles: LazyPagingItems<FileItem>? = null,
    onRequestStoragePermission: () -> Unit,
    onSelectVolume: (StorageVolumeInfo) -> Unit,
    onSelectCategoryFilter: (FileCategory) -> Unit,
    onSelectColorTagFilter: (ColorTag?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit = {},
    onTogglePdfContentSearch: () -> Unit,
    onOpenSettings: () -> Unit,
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
    onPasteRight: () -> Unit,
    onOpenRight: (String) -> Unit,
    onOpenLeft: (String) -> Unit,
    onRightFile: (FileItem) -> Unit,
    onStageRight: (List<FileItem>, com.expressive.files.data.ClipboardMode) -> Unit,
    onUnlockVault: () -> Unit,
    onPlayAudioQueue: (List<FileItem>, Int) -> Unit,
    onShuffleAudioQueue: (List<FileItem>) -> Unit,
    onAddTab: () -> Unit = {},
    onSelectTab: (Int) -> Unit = {},
    onCloseTab: (Int) -> Unit = {},
    scrollPositionStore: com.expressive.files.ui.components.FolderScrollPositionStore? = null,
    isBinDeleting: Boolean = false,
    onShredExactBinTargets: ((List<String>) -> Unit)? = null,
    onRecoverFile: (FileItem) -> Unit = {},
    onRecoverAllFromBin: () -> Unit = {},
    onDeleteAllFromBin: () -> Unit = {},
    onSwipeRightFile: (FileItem) -> Unit = {},
    onSwipeLeftFile: (FileItem) -> Unit = {},
    onChangeVaultLock: () -> Unit = {},
    onLockVault: () -> Unit = {},
) {
    val corner = LocalExpressiveCornerRadius.current
    val tabIndex = state.activeBrowserTabIndex
    val tabId = state.browserTabs.getOrNull(tabIndex)?.id
    var lastIndex by remember { mutableIntStateOf(tabIndex) }
    val slide = remember { Animatable(0f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(tabId, tabIndex) {
        val direction = tabIndex.compareTo(lastIndex)
        lastIndex = tabIndex
        if (direction != 0) {
            slide.snapTo(direction * if (rtl) -1f else 1f)
        }
        slide.animateTo(0f, MotionSpecs.effectsSpring())
    }
    // Keep only scroll positions for open tabs. Switching tabs does not share a list offset.
    val positions = state.browserTabs.map { tab ->
        androidx.compose.runtime.key(tab.id) { rememberLazyListState() to rememberLazyGridState() }
    }
    val fileMotion = Modifier.graphicsLayer { translationX = slide.value * 20.dp.toPx() }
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

    BackHandler(enabled = !state.isSelectionMode && isAudioMode && activeAudioGroupKey != null) {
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
    val isPagedCandidate = !state.isDualPane && !isAudioMode && state.searchQuery.isBlank() && pagedFiles != null
    val isPagedLoading = isPagedCandidate && pagedFiles?.loadState?.refresh is LoadState.Loading
    val usePagedSource = isPagedCandidate &&
        (pagedFiles?.itemCount ?: 0) > 0 &&
        !(state.isLoading && state.directoryItems.isEmpty())
    val gridColumns = state.appearance.gridColumns.coerceIn(2, 4)
    val showFileExtensions = state.appearance.showFileExtensions
    val pagedCount = if (usePagedSource) (pagedFiles?.itemCount ?: 0) else 0
    val itemKeys = remember(state.isSelectionMode, usePagedSource, pagedCount, visibleItems) {
        if (!state.isSelectionMode) {
            emptyList()
        } else if (usePagedSource) {
            pagedFiles?.itemSnapshotList?.items.orEmpty().map { it.path }
        } else {
            visibleItems.map { it.path }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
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
            if (com.expressive.files.BuildConfig.ENABLE_COLD_START_OPT || state.pathBreadcrumbs.size > 1) {
                BouncyIconButton(
                    onClick = onNavigateUp,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Navigate up"
                )
            }
            SearchPillBar(
                query = state.searchQuery,
                onQueryChange = onSearchQueryChange,
                onSearchSubmit = onSearchSubmit,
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
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val strip = rememberLazyListState()
                LaunchedEffect(tabId, tabIndex) {
                    val layout = strip.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.index == tabIndex }
                    if (item == null || item.offset < 0 || item.offset + item.size > layout.viewportEndOffset) {
                        strip.animateScrollToItem(tabIndex)
                    }
                }
                LazyRow(
                    state = strip,
                    userScrollEnabled = false,
                    modifier = Modifier.weight(1f).swipeTabs(tabIndex, state.browserTabs.size, onSelectTab),
                    contentPadding = PaddingValues(start = 16.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(
                        items = state.browserTabs,
                        key = { _, tab -> tab.id },
                        contentType = { _, _ -> "browser_tab" }
                    ) { idx, tab ->
                        val isActive = idx == tabIndex
                        val colors = MaterialTheme.colorScheme
                        val surface by animateColorAsState(
                            if (isActive) colors.primaryContainer else colors.surfaceContainerLow,
                            MotionSpecs.colorSpring(), label = "Folder tab"
                        )
                        val foreground by animateColorAsState(
                            if (isActive) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            MotionSpecs.colorSpring(), label = "Folder tab label"
                        )
                        Surface(
                            shape = CircleShape,
                            color = surface,
                            contentColor = foreground,
                            modifier = Modifier
                                .bouncyItemPlacement(this)
                                .widthIn(min = 136.dp, max = 180.dp)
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
                                            text = (idx + 1).toString(),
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
                }
                BouncyIconButton(onClick = onAddTab, icon = Icons.Rounded.Add,
                    contentDescription = "New tab", size = 38.dp)
                BouncyIconButton(onClick = onOpenSettings, icon = Icons.Rounded.Settings,
                    contentDescription = "Settings", size = 38.dp)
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
                items(switchableVolumes, key = { it.id }, contentType = { "vol_chip" }) { vol ->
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
                items(AudioGroupTab.entries, key = { "aud_tab_${it.name}" }, contentType = { "audio_tab" }) { tab ->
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
                items(state.pathBreadcrumbs, key = { "bc_${it.path}" }, contentType = { "crumb" }) { crumb ->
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 180.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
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
                        text = if (visibleItems.size == 1) "1 item in Bin" else "${visibleItems.size} items in Bin",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BouncyButton(
                            onClick = onRecoverAllFromBin,
                            leadingIcon = Icons.Rounded.RestoreFromTrash,
                            text = "Restore all",
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (com.expressive.files.BuildConfig.ENABLE_COLD_START_OPT) {
                            val binScope = com.expressive.files.ui.components.resolveBinDeletionScope(
                                isTrashVolume = state.currentVolumeKind == StorageVolumeKind.TRASH,
                                searchQuery = state.searchQuery,
                                activeColorTagFilter = state.activeColorTagFilter,
                                activeCategoryFilter = state.activeCategoryFilter,
                                visibleItems = visibleItems,
                                directoryItems = state.directoryItems,
                                hasTrashAccess = state.currentPath.isNotBlank(),
                                isDeletionInProgress = isBinDeleting
                            )
                            com.expressive.files.ui.components.HoldToDeleteButton(
                                scope = binScope,
                                isDeleting = isBinDeleting,
                                onCommitDelete = { frozenPaths ->
                                    val shredder = onShredExactBinTargets
                                    if (shredder != null) shredder(frozenPaths) else onDeleteAllFromBin()
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            BouncyButton(
                                onClick = { showEmptyBinDialog = true },
                                leadingIcon = Icons.Rounded.DeleteForever,
                                text = "Delete all permanently",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Paste clipboard banner
        AnimatedVisibility(
            visible = !state.isDualPane && state.canPasteHere && state.clipboard != null && !state.isSelectionMode,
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
        } else if (state.isDualPane && state.canPasteHere) {
            DualBrowser(state, onOpenFileOrFolder, onToggleFileSelection, onRightFile,
                onOpenLeft, onOpenRight, onStageRight, onPasteClipboard, onPasteRight)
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
            val gridState = positions.getOrNull(tabIndex)?.second ?: rememberLazyGridState()
            val listStateForBind = positions.getOrNull(tabIndex)?.first ?: rememberLazyListState()
            val activeTabId = state.browserTabs.getOrNull(tabIndex)?.id ?: "tab_default"
            val pFiles = pagedFiles?.takeIf { usePagedSource }
            com.expressive.files.ui.components.BindFolderScrollPosition(
                store = scrollPositionStore,
                tabId = activeTabId,
                volumeKind = state.currentVolumeKind,
                path = state.currentPath,
                category = state.activeCategoryFilter,
                isGridView = true,
                listState = listStateForBind,
                gridState = gridState,
                itemCount = pFiles?.itemCount ?: visibleItems.size
            )
            if (!usePagedSource && visibleItems.isEmpty() && !state.isLoading && !isPagedLoading) {
                Box(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    EmptyDirectoryCard(state = state, isAudioMode = isAudioMode, corner = corner)
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    modifier = fileMotion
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
                    if (pFiles != null) {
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
            val listState = positions.getOrNull(tabIndex)?.first ?: rememberLazyListState()
            val gridStateForBind = positions.getOrNull(tabIndex)?.second ?: rememberLazyGridState()
            val activeTabId = state.browserTabs.getOrNull(tabIndex)?.id ?: "tab_default"
            val pFiles = pagedFiles?.takeIf { usePagedSource }
            com.expressive.files.ui.components.BindFolderScrollPosition(
                store = scrollPositionStore,
                tabId = activeTabId,
                volumeKind = state.currentVolumeKind,
                path = state.currentPath,
                category = state.activeCategoryFilter,
                isGridView = false,
                listState = listState,
                gridState = gridStateForBind,
                itemCount = pFiles?.itemCount ?: visibleItems.size
            )
            Box(modifier = fileMotion.fillMaxSize()) {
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
                            EmptyDirectoryCard(state = state, isAudioMode = isAudioMode, corner = corner)
                        }
                    } else if (pFiles != null) {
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
