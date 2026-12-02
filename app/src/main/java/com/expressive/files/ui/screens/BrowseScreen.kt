package com.expressive.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.ColorTagBadge
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.motion.checkboxStripDragSelect
import com.expressive.files.ui.motion.photoGridDragSelect
import com.expressive.files.ui.motion.photoListDragSelect
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

@Composable
fun BrowseScreen(
    state: FileManagerUiState,
    onRequestStoragePermission: () -> Unit,
    onRequestShizuku: () -> Unit,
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
    modifier: Modifier = Modifier
) {
    if (state.activeCategoryFilter == FileCategory.AUDIO && !state.isDualPane) {
        AudioLibraryView(
            state = state,
            onExitAudioCategory = { onSelectCategoryFilter(FileCategory.ALL) },
            onSearchQueryChange = onSearchQueryChange,
            onOpenSortSheet = onOpenSortSheet,
            onPlayTrackInQueue = onPlayAudioQueue,
            onShuffleAndPlay = onShuffleAudioQueue,
            onToggleSelection = onToggleFileSelection,
            onOpenDetails = onOpenFileDetails,
            modifier = modifier
        )
        return
    }

    val corner = LocalExpressiveCornerRadius.current
    val itemKeys = remember(state.directoryItems) { state.directoryItems.map { it.path } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 8.dp)
    ) {
        // Pill SearchBar + view controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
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
                placeholder = if (state.searchInsidePdfContent) "Search names & inside PDFs…" else "Search files…",
                modifier = Modifier.weight(1f)
            )
            BouncyIconButton(
                onClick = onTogglePdfContentSearch,
                icon = Icons.Rounded.PictureAsPdf,
                contentDescription = "Toggle PDF content search",
                active = state.searchInsidePdfContent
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

        Spacer(modifier = Modifier.height(10.dp))

        // Volumes row (only real mounted volumes)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.volumes, key = { it.id }) { vol ->
                BouncyFilterChip(
                    selected = state.currentVolumeId == vol.id,
                    onClick = { onSelectVolume(vol) },
                    label = vol.label
                )
            }
        }

        // Category + Color Tag chips
        if (state.currentVolumeKind == StorageVolumeKind.INTERNAL && state.searchQuery.isBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(FileCategory.entries, key = { it.name }) { category ->
                    BouncyFilterChip(
                        selected = state.activeCategoryFilter == category,
                        onClick = { onSelectCategoryFilter(category) },
                        label = category.label
                    )
                }
                items(ColorTag.entries, key = { "tag_${it.name}" }) { tag ->
                    BouncyFilterChip(
                        selected = state.activeColorTagFilter == tag,
                        onClick = {
                            onSelectColorTagFilter(if (state.activeColorTagFilter == tag) null else tag)
                        },
                        label = tag.label,
                        dotColor = Color(tag.colorHex)
                    )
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
                        Text("Biometric Vault Locked", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Files inside the Vault are AES256-GCM encrypted via AndroidX Security.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(20.dp))
                        BouncyButton(onClick = onUnlockVault, leadingIcon = Icons.Rounded.Lock, text = "Unlock with Biometrics / PIN")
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
        } else if (state.isLoading && state.directoryItems.isEmpty()) {
            CategorySkeletonShimmer(
                isGridView = state.isGridView,
                corner = corner,
                modifier = Modifier.fillMaxSize()
            )
        } else if (state.isGridView) {
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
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
                items(
                    items = state.directoryItems,
                    key = { it.path },
                    contentType = { if (it.isDirectory) "folder" else it.mimeCategory }
                ) { file ->
                    FileGridCard(
                        file = file,
                        corner = corner,
                        selectionMode = state.isSelectionMode,
                        selected = file.path in state.selectedPaths,
                        onClick = { onOpenFileOrFolder(file) },
                        onLongClick = { onToggleFileSelection(file.path) }
                    )
                }
            }
        } else {
            val listState = rememberLazyListState()
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .photoListDragSelect(
                            lazyListState = listState,
                            itemKeys = itemKeys,
                            selectedPaths = state.selectedPaths,
                            onSelectionChange = onSelectionChange
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 132.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isRestrictedAndroidDir = (
                        state.currentPath.contains("/Android/data", ignoreCase = true) ||
                            state.currentPath.contains("/Android/obb", ignoreCase = true)
                        ) && !state.shizukuGranted
                    if (isRestrictedAndroidDir) {
                        item(key = "shizuku_prompt", contentType = "banner") {
                            Surface(
                                shape = RoundedCornerShape(corner),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(18.dp)) {
                                    Text(
                                        text = "Android/data & obb Restricted Access",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (state.shizukuAvailable) {
                                            "Shizuku is running. Grant permission to read & copy protected app folders."
                                        } else {
                                            "Start the Shizuku service to inspect Android/data and Android/obb directories."
                                        },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (state.shizukuAvailable) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        BouncyButton(
                                            onClick = onRequestShizuku,
                                            leadingIcon = Icons.Rounded.LockOpen,
                                            text = "Grant Shizuku Access"
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.directoryItems.isEmpty() && !state.isLoading) {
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
                                        else "Tap + to create a folder or paste copied items.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            items = state.directoryItems,
                            key = { it.path },
                            contentType = { if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { file ->
                            FileListRowCard(
                                file = file,
                                corner = corner,
                                selectionMode = state.isSelectionMode,
                                selected = file.path in state.selectedPaths,
                                onClick = { onOpenFileOrFolder(file) },
                                onDetails = { onOpenFileDetails(file) },
                                onLongClick = { onToggleFileSelection(file.path) }
                            )
                        }
                    }
                }

                // Direct drag-to-select checkbox column overlay when in Selection Mode
                if (state.isSelectionMode && state.directoryItems.isNotEmpty()) {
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

@Composable
private fun FileListRowCard(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = MotionSpecs.colorSpring(),
        label = "fileRowBg"
    )
    val rowCorner by animateDpAsState(
        targetValue = if (selected) 16.dp else corner,
        animationSpec = MotionSpecs.dpSpring(),
        label = "fileRowCorner"
    )
    val shape = RoundedCornerShape(rowCorner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .bouncyClick(pressedScale = 0.97f, onLongClick = onLongClick, onClick = onClick),
        shape = shape,
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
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
                decodeSizePx = 128
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${file.sizeLabel} • ${file.modifiedLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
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
            if (!selectionMode) {
                BouncyIconButton(onClick = onDetails, icon = Icons.Rounded.MoreVert, contentDescription = "Options", size = 36.dp)
            }
        }
    }
}

@Composable
private fun FileGridCard(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = MotionSpecs.colorSpring(),
        label = "gridCardBg"
    )
    val shape = RoundedCornerShape(corner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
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
                    decodeSizePx = 200
                )
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = MotionSpecs.PopEnter,
                    exit = MotionSpecs.PopExit
                ) {
                    SquircleCheckbox(checked = selected)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(file.sizeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f),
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

@Composable
private fun CategorySkeletonShimmer(
    isGridView: Boolean,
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
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 120f),
        label = "skeletonPulse"
    )
    val baseColor = MaterialTheme.colorScheme.surfaceContainerLow
    val placeholderColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = shimmerAlpha)

    if (isGridView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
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
