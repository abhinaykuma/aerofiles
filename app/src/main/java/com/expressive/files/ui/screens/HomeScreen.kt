package com.expressive.files.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import com.expressive.files.ui.components.captureRootCenter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.expressive.files.BuildConfig
import com.expressive.files.data.CategoryBucket
import com.expressive.files.data.CleanerLoadStatus
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.HomeSection
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.UiDensity
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyExpandableCard
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncyProgressBar
import com.expressive.files.ui.components.ColorTagBadge
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.LocalUiDensity

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: FileManagerUiState,
    onRequestPermission: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleStorageExpanded: () -> Unit,
    onOpenVolume: (StorageVolumeInfo) -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onSwapCategories: (Int, Int) -> Unit,
    onResetCategoryOrder: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCategoryWithOrigin: ((FileCategory, Offset?) -> Unit)? = null,
    onMoveHomeSection: (HomeSection, Int) -> Unit = { _, _ -> },
    onResetHomeSectionOrder: () -> Unit = {},
    onOpenAutoOrganize: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onOpenFileDetails: (FileItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onQuickClean: () -> Unit,
) {
    val corner = LocalExpressiveCornerRadius.current
    val haptic = LocalHapticFeedback.current
    val recentsPreview = remember(state.recentFiles) { state.recentFiles.take(15) }
    var reorderSections by remember { mutableStateOf(false) }
    // Keep recently visited sections warm for a reverse fling. Prefetch only part
    // of a viewport so the first frame doesn't need all fifteen recent previews.
    val cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 0.75f, behindFraction = 2f) }

    LazyColumn(
        cacheWindow = cacheWindow,
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "home_header", contentType = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AeroFiles",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (!state.hasAllFilesAccess) {
                        Text(
                            text = "Storage access needed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BouncyIconButton(
                        onClick = onOpenSearch,
                        icon = Icons.Rounded.Search,
                        contentDescription = "Deep content search",
                        size = 38.dp
                    )
                    BouncyIconButton(
                        onClick = { reorderSections = !reorderSections },
                        icon = if (reorderSections) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                        contentDescription = if (reorderSections) "Done rearranging sections" else "Rearrange sections",
                        active = reorderSections,
                        size = 38.dp
                    )
                    BouncyIconButton(
                        onClick = onOpenSettings,
                        icon = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        size = 38.dp
                    )
                }
            }
        }

        if (!state.hasAllFilesAccess) {
            item(key = "permission_banner", contentType = "banner") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("Grant All Files Access", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Required to inspect folders, search inside PDFs, run automation rules, and clean WhatsApp/Telegram clutter.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        BouncyButton(
                            onClick = onRequestPermission,
                            leadingIcon = Icons.Rounded.FolderOpen,
                            text = "Grant Storage Access",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (reorderSections) {
            item(key = "reorder_overview_banner", contentType = "banner") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Rearrange Overview sections",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BouncyButton(
                                onClick = onResetHomeSectionOrder,
                                text = "Reset",
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                            BouncyButton(
                                onClick = { reorderSections = false },
                                text = "Done"
                            )
                        }
                    }
                }
            }
        }

        val sections = state.homeSectionOrder.ifEmpty { HomeSection.entries }
        sections.forEachIndexed { secIdx, section ->
            if (reorderSections) {
                item(key = "reorder_bar_${section.name}", contentType = "reorder_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${secIdx + 1}. ${section.label}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BouncyIconButton(
                                onClick = { if (secIdx > 0) onMoveHomeSection(section, -1) },
                                icon = Icons.Rounded.ArrowUpward,
                                contentDescription = "Move section up",
                                size = 32.dp
                            )
                            BouncyIconButton(
                                onClick = { if (secIdx < sections.lastIndex) onMoveHomeSection(section, 1) },
                                icon = Icons.Rounded.ArrowDownward,
                                contentDescription = "Move section down",
                                size = 32.dp
                            )
                        }
                    }
                }
            }

            when (section) {
                HomeSection.SPACE_ANALYZER -> {
                    item(key = "space_analyzer", contentType = "analyzer") {
                        val primary = state.primaryVolume
                        val total = primary?.totalBytes ?: 0L
                        val used = primary?.usedBytes ?: 0L
                        val fraction = if (total > 0L) used.toFloat() / total.toFloat() else 0f

                        BouncyExpandableCard(
                            expanded = state.isStorageCardExpanded,
                            onToggleExpand = onToggleStorageExpanded,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            header = {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PhoneAndroid,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                        Column {
                                            Text("Space Analyzer", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                text = when {
                                                    !state.hasAllFilesAccess && !state.hasMediaAccess ->
                                                        "Grant storage access to measure usage"
                                                    primary != null && total > 0L ->
                                                        "${primary.freeLabel} free of ${primary.totalLabel}"
                                                    else -> "Scanning storage…"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(14.dp))
                                    BouncyProgressBar(
                                        fraction = fraction,
                                        color = MaterialTheme.colorScheme.primary,
                                        height = 22.dp
                                    )
                                }
                            }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val topBuckets = remember(state.categoryBuckets) {
                                    // DOCUMENTS already aggregates PDF/Word/PPT/Excel/eBook subtypes, so exclude
                                    // those sub-buckets + RECENTS + DOWNLOADS to prevent double-counted usage slices.
                                    val subBuckets = setOf(
                                        FileCategory.RECENTS,
                                        FileCategory.DOWNLOADS,
                                        FileCategory.PDFS,
                                        FileCategory.WORD,
                                        FileCategory.PPT,
                                        FileCategory.EXCEL,
                                        FileCategory.EBOOKS
                                    )
                                    state.categoryBuckets
                                        .filter { it.totalBytes > 0L && it.category !in subBuckets }
                                        .sortedByDescending { it.totalBytes }
                                        .take(6)
                                }

                                if (topBuckets.isEmpty()) {
                                    Text(
                                        text = "Grant storage access to see category space usage.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    val maxBytes = topBuckets.maxOf { it.totalBytes }.coerceAtLeast(1L)
                                    topBuckets.forEach { bucket ->
                                        val sliceFrac = (bucket.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.03f, 1f)
                                        var rowOrigin by remember(bucket.category) { mutableStateOf<Offset?>(null) }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .captureRootCenter(bucket.category) { rowOrigin = it }
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                                .bouncyClick(pressedScale = 0.97f) {
                                                    val withOrigin = onOpenCategoryWithOrigin
                                                    if (withOrigin != null) {
                                                        withOrigin(bucket.category, rowOrigin)
                                                    } else {
                                                        onOpenCategory(bucket.category)
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = bucket.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.width(86.dp)
                                            )
                                            BouncyProgressBar(
                                                fraction = sliceFrac,
                                                color = categoryAccent(bucket.category),
                                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                height = 14.dp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = bucket.sizeLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    BouncyButton(
                                        onClick = onOpenAutoOrganize,
                                        leadingIcon = Icons.Rounded.AutoFixHigh,
                                        text = "Auto-Organize",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    BouncyButton(
                                        onClick = onOpenDuplicates,
                                        leadingIcon = Icons.Rounded.ContentCopy,
                                        text = "Duplicates",
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (BuildConfig.ENABLE_COLD_START_OPT &&
                                    state.hasAllFilesAccess &&
                                    state.cleanupScanStatus == CleanerLoadStatus.SCANNING &&
                                    state.cleanupSuggestions.isEmpty()
                                ) {
                                    Text(
                                        text = "Checking storage clutter…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else if (state.selectedCleanupBytes > 0L) {
                                    BouncyButton(
                                        onClick = onQuickClean,
                                        leadingIcon = Icons.Rounded.CleaningServices,
                                        text = "Clean ${formatFileSize(state.selectedCleanupBytes)} Clutter",
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                HomeSection.VOLUMES -> {
                    item(key = "volumes_title", contentType = "section_title") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Storage Volumes", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f))
                            state.volumes.firstOrNull { it.kind == StorageVolumeKind.TRASH }?.let { bin ->
                                androidx.compose.material3.TextButton(onClick = { onOpenVolume(bin) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                    Text("Bin (${bin.itemCount})")
                                }
                            }
                        }
                    }

                    item(key = "volumes_row", contentType = "volumes") {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            state.volumes.forEach { vol ->
                                VolumeCard(
                                    volume = vol,
                                    isVaultUnlocked = state.isVaultUnlocked,
                                    corner = corner,
                                    onClick = { onOpenVolume(vol) }
                                )
                            }
                        }
                    }
                }

                HomeSection.CATEGORIES -> {
                    item(key = "categories_title", contentType = "section_title") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Categories",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.categoryOrder.isNotEmpty()) {
                                BouncyIconButton(
                                    onClick = onResetCategoryOrder,
                                    icon = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset category order",
                                    size = 34.dp
                                )
                            }
                        }
                    }

                    item(key = "categories_grid", contentType = "category_grid") {
                        val buckets = state.categoryBuckets
                        val latestBuckets by rememberUpdatedState(buckets)
                        val tiles = remember(buckets.size) { HashMap<Int, LayoutCoordinates>() }
                        var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                        var draggedIdx by remember { mutableStateOf<Int?>(null) }
                        var targetIdx by remember { mutableStateOf<Int?>(null) }
                        var dragOffset by remember { mutableStateOf(Offset.Zero) }

                        val bucketRows = remember(buckets) { buckets.chunked(3) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPlaced { gridCoords = it }
                                .pointerInput(buckets.size) {
                                    val tileRects = HashMap<Int, Rect>()
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startPos ->
                                            // Snapshot untransformed hit targets once, before drag scaling starts.
                                            val grid = gridCoords ?: return@detectDragGesturesAfterLongPress
                                            if (!grid.isAttached) return@detectDragGesturesAfterLongPress
                                            tileRects.clear()
                                            tiles.forEach { (index, tile) ->
                                                if (tile.isAttached) {
                                                    tileRects[index] = grid.localBoundingBoxOf(tile, clipBounds = false)
                                                }
                                            }
                                            val hitIdx = tileRects.entries.firstOrNull { (_, r) -> r.contains(startPos) }?.key
                                            if (hitIdx != null && hitIdx in latestBuckets.indices) {
                                                draggedIdx = hitIdx
                                                targetIdx = hitIdx
                                                dragOffset = Offset.Zero
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            val active = draggedIdx ?: return@detectDragGesturesAfterLongPress
                                            change.consume()
                                            dragOffset += dragAmount
                                            val originRect = tileRects[active] ?: return@detectDragGesturesAfterLongPress
                                            val fingerCenter = originRect.center + dragOffset
                                            val hit = tileRects.entries.firstOrNull { (_, r) -> r.contains(fingerCenter) }?.key
                                            if (hit != null && hit != targetIdx && hit in latestBuckets.indices) {
                                                targetIdx = hit
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        },
                                        onDragCancel = {
                                            draggedIdx = null
                                            targetIdx = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDragEnd = {
                                            val from = draggedIdx
                                            val to = targetIdx
                                            if (from != null && to != null && from != to) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onSwapCategories(from, to)
                                            }
                                            draggedIdx = null
                                            targetIdx = null
                                            dragOffset = Offset.Zero
                                        }
                                    )
                                }
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                bucketRows.forEachIndexed { rowIdx, rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEachIndexed { colIdx, bucket ->
                                            val globalIdx = rowIdx * 3 + colIdx
                                            val isDragged = draggedIdx == globalIdx
                                            val isDropTarget = draggedIdx != null && targetIdx == globalIdx && !isDragged
                                            val tileScale by animateFloatAsState(
                                                targetValue = when {
                                                    isDragged -> 1.07f
                                                    isDropTarget -> 0.93f
                                                    else -> 1f
                                                },
                                                animationSpec = MotionSpecs.expressiveSpring(visibilityThreshold = 0.002f),
                                                label = "catScale_${bucket.category.name}"
                                            )

                                            CategoryBucketTile(
                                                bucket = bucket,
                                                corner = corner,
                                                hasStorageAccess = state.hasAllFilesAccess || state.hasMediaAccess,
                                                isDragged = isDragged,
                                                isDropTarget = isDropTarget,
                                                onClick = { onOpenCategory(bucket.category) },
                                                onClickWithOrigin = onOpenCategoryWithOrigin?.let { handler ->
                                                    { origin -> handler(bucket.category, origin) }
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .zIndex(if (isDragged) 12f else 0f)
                                                    .onPlaced { tiles[globalIdx] = it }
                                                    .graphicsLayer {
                                                        scaleX = tileScale
                                                        scaleY = tileScale
                                                        if (isDragged) {
                                                            translationX = dragOffset.x
                                                            translationY = dragOffset.y
                                                            rotationZ = -1.8f
                                                        }
                                                    }
                                            )
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HomeSection.RECENT_FILES -> {
                    item(key = "recent_title", contentType = "section_title") {
                        Text(
                            text = "Recent Files",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (state.recentFiles.isEmpty()) {
                        item(key = "recent_empty", contentType = "empty") {
                            Surface(
                                shape = RoundedCornerShape(corner),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (state.hasMediaAccess) "No recent files indexed." else "Grant storage access to see recent device files.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(
                            items = recentsPreview,
                            key = { it.path },
                            contentType = { if (it.isDirectory) "folder" else it.mimeCategory }
                        ) { file ->
                            HomeFileRow(
                                file = file,
                                corner = corner,
                                showFileExtensions = state.appearance.showFileExtensions,
                                onClick = { onOpenFile(file) },
                                onDetails = { onOpenFileDetails(file) },
                                onToggleBookmark = { onToggleBookmark(file.path) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeCard(
    volume: StorageVolumeInfo,
    isVaultUnlocked: Boolean,
    corner: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val icon = when (volume.kind) {
        StorageVolumeKind.INTERNAL -> Icons.Rounded.PhoneAndroid
        StorageVolumeKind.REMOVABLE -> Icons.Rounded.SdStorage
        StorageVolumeKind.VAULT -> Icons.Rounded.Lock
        StorageVolumeKind.TRASH -> Icons.Rounded.DeleteOutline
    }
    val subtitle = when (volume.kind) {
        StorageVolumeKind.VAULT -> if (isVaultUnlocked) "${volume.itemCount} unlocked" else "Biometric lock"
        StorageVolumeKind.TRASH -> "${volume.itemCount} items • ${volume.usedLabel}"
        else -> "${volume.freeLabel} free"
    }
    val cardColor = when (volume.kind) {
        StorageVolumeKind.VAULT -> MaterialTheme.colorScheme.tertiaryContainer
        StorageVolumeKind.TRASH -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when (volume.kind) {
        StorageVolumeKind.VAULT -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    val shape = RoundedCornerShape(corner)
    Surface(
        modifier = Modifier
            .width(154.dp)
            .fillMaxHeight()
            .clip(shape)
            .bouncyClick(onClick = onClick),
        shape = shape,
        color = cardColor,
        contentColor = contentColor
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = volume.label, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(volume.label, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = contentColor.copy(alpha = 0.72f))
        }
    }
}

@Composable
private fun CategoryBucketTile(
    bucket: CategoryBucket,
    corner: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    hasStorageAccess: Boolean = true,
    isDragged: Boolean = false,
    isDropTarget: Boolean = false,
    onClick: () -> Unit,
    onClickWithOrigin: ((Offset?) -> Unit)? = null,
) {
    val shape = RoundedCornerShape(corner)
    val accent = categoryAccent(bucket.category)
    var centerInRoot by remember(bucket.category) { mutableStateOf<Offset?>(null) }
    val cardColor by animateColorAsState(
        targetValue = when {
            isDragged -> MaterialTheme.colorScheme.surfaceContainerHigh
            isDropTarget -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MotionSpecs.effectsSpring(),
        label = "catCardBg_${bucket.category.name}"
    )
    Surface(
        modifier = modifier
            .captureRootCenter(bucket.category) { centerInRoot = it }
            .clip(shape)
            .then(
                if (isDragged || isDropTarget) {
                    Modifier.border(
                        width = if (isDragged) 2.dp else 1.5.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDragged) 0.9f else 0.7f),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            )
            .bouncyClick(onClick = {
                if (onClickWithOrigin != null) onClickWithOrigin(centerInRoot) else onClick()
            }),
        shape = shape,
        color = cardColor,
        tonalElevation = if (isDragged) 6.dp else 0.dp,
        shadowElevation = if (isDragged) 10.dp else 0.dp
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = categoryIcon(bucket.category),
                    contentDescription = bucket.label,
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(bucket.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = when {
                    !hasStorageAccess && bucket.category != FileCategory.BOOKMARKS && bucket.itemCount == 0 ->
                        "Access needed"
                    bucket.itemCount == 1 -> "1 file"
                    else -> "${bucket.itemCount} files"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeFileRow(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    showFileExtensions: Boolean = true,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    val uiDensity = LocalUiDensity.current
    val verticalPadding = when (uiDensity) {
        UiDensity.COMPACT -> 10.dp
        UiDensity.STANDARD -> 14.dp
        UiDensity.COMFORTABLE -> 18.dp
    }
    val displayName = remember(file.name, file.isDirectory, showFileExtensions) {
        if (!showFileExtensions && !file.isDirectory && file.name.contains('.')) {
            file.name.substringBeforeLast('.')
        } else {
            file.name
        }
    }
    val shape = RoundedCornerShape(corner)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .bouncyClick(pressedScale = 0.97f, onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = verticalPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileThumbnailBox(
                file = file,
                size = 44.dp,
                decodeSizePx = 128
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            }
            BouncyIconButton(
                onClick = onToggleBookmark,
                icon = if (file.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = "Bookmark",
                active = file.isBookmarked,
                size = 38.dp
            )
            Spacer(modifier = Modifier.width(6.dp))
            BouncyIconButton(onClick = onDetails, icon = Icons.Rounded.MoreVert, contentDescription = "Options", size = 38.dp)
        }
    }
}

@Composable
fun categoryAccent(category: FileCategory): Color = when (category) {
    FileCategory.IMAGES -> MaterialTheme.colorScheme.primary
    FileCategory.VIDEOS -> MaterialTheme.colorScheme.tertiary
    FileCategory.AUDIO -> MaterialTheme.colorScheme.secondary
    FileCategory.PDFS -> Color(0xFFE53935)
    FileCategory.WORD -> Color(0xFF1E88E5)
    FileCategory.PPT -> Color(0xFFFB8C00)
    FileCategory.EXCEL -> Color(0xFF43A047)
    FileCategory.EBOOKS -> Color(0xFF8E24AA)
    FileCategory.APKS -> MaterialTheme.colorScheme.secondary
    FileCategory.ARCHIVES -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.primary
}

fun categoryIcon(category: FileCategory): ImageVector = when (category) {
    FileCategory.IMAGES -> Icons.Rounded.Image
    FileCategory.VIDEOS -> Icons.Rounded.VideoFile
    FileCategory.AUDIO -> Icons.Rounded.AudioFile
    FileCategory.PDFS -> Icons.Rounded.PictureAsPdf
    FileCategory.WORD -> Icons.Rounded.Description
    FileCategory.PPT -> Icons.Rounded.Slideshow
    FileCategory.EXCEL -> Icons.Rounded.TableChart
    FileCategory.EBOOKS -> Icons.Rounded.Book
    FileCategory.APKS -> Icons.Rounded.Android
    FileCategory.ARCHIVES -> Icons.Rounded.FolderZip
    FileCategory.DOWNLOADS -> Icons.Rounded.Download
    FileCategory.RECENTS -> Icons.Rounded.History
    FileCategory.BOOKMARKS -> Icons.Rounded.Bookmark
    else -> Icons.Rounded.Description
}
