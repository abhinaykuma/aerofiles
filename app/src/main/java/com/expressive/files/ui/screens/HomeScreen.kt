package com.expressive.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.CategoryBucket
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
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
import com.expressive.files.ui.theme.ThemeMode

@Composable
fun HomeScreen(
    state: FileManagerUiState,
    onRequestPermission: () -> Unit,
    onOpenSearch: () -> Unit,
    onRefresh: () -> Unit,
    onCycleTheme: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleStorageExpanded: () -> Unit,
    onOpenVolume: (StorageVolumeInfo) -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onShuffleCategories: () -> Unit,
    onMoveCategory: (FileCategory, Int) -> Unit,
    onResetCategoryOrder: () -> Unit,
    onOpenAutoOrganize: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onOpenFileDetails: (FileItem) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onQuickClean: () -> Unit,
    modifier: Modifier = Modifier
) {
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (state.appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val corner = LocalExpressiveCornerRadius.current
    var arrangeCategories by remember { mutableStateOf(false) }

    LazyColumn(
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
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (state.hasAllFilesAccess) "Real-time device storage" else "Storage access needed",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BouncyIconButton(
                        onClick = onOpenSearch,
                        icon = Icons.Rounded.Search,
                        contentDescription = "Deep content search",
                        size = 38.dp
                    )
                    BouncyIconButton(
                        onClick = onRefresh,
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh storage",
                        size = 38.dp
                    )
                    BouncyIconButton(
                        onClick = { onCycleTheme(systemDark) },
                        icon = if (effectiveDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Toggle Light/Dark theme",
                        active = effectiveDark,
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
                                    text = if (primary != null && total > 0L) {
                                        "${primary.usedLabel} of ${primary.totalLabel} • ${primary.freeLabel} free"
                                    } else {
                                        "Scanning StatFs & MediaStore…"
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
                    val topBuckets = state.categoryBuckets
                        .filter { it.totalBytes > 0L && it.category != FileCategory.RECENTS && it.category != FileCategory.DOWNLOADS }
                        .sortedByDescending { it.totalBytes }
                        .take(6)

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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .bouncyClick(pressedScale = 0.97f) { onOpenCategory(bucket.category) }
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

                    if (state.selectedCleanupBytes > 0L) {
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

        item(key = "volumes_title", contentType = "section_title") {
            Text(
                text = "Storage Volumes",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item(key = "volumes_row", contentType = "volumes") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.volumes, key = { it.id }) { vol ->
                    VolumeCard(
                        volume = vol,
                        isVaultUnlocked = state.isVaultUnlocked,
                        corner = corner,
                        onClick = { onOpenVolume(vol) }
                    )
                }
            }
        }

        item(key = "categories_title", contentType = "section_title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Smart Categories",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (arrangeCategories && state.categoryOrder.isNotEmpty()) {
                    BouncyIconButton(
                        onClick = onResetCategoryOrder,
                        icon = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset category order",
                        size = 34.dp
                    )
                }
                BouncyIconButton(
                    onClick = onShuffleCategories,
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle categories",
                    size = 34.dp
                )
                BouncyIconButton(
                    onClick = { arrangeCategories = !arrangeCategories },
                    icon = if (arrangeCategories) Icons.Rounded.Check else Icons.Rounded.SwapHoriz,
                    contentDescription = if (arrangeCategories) "Done arranging" else "Reorder categories",
                    active = arrangeCategories,
                    size = 34.dp
                )
            }
        }

        val bucketRows = state.categoryBuckets.chunked(3)
        items(
            items = bucketRows,
            key = { row -> row.joinToString("_") { it.category.name } },
            contentType = { "category_row" }
        ) { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = MotionSpecs.intSizeSpring()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { bucket ->
                    val globalIndex = state.categoryBuckets.indexOfFirst { it.category == bucket.category }
                    CategoryBucketTile(
                        bucket = bucket,
                        corner = corner,
                        arrangeMode = arrangeCategories,
                        canMoveBack = globalIndex > 0,
                        canMoveForward = globalIndex in 0 until state.categoryBuckets.lastIndex,
                        onMoveBack = { onMoveCategory(bucket.category, -1) },
                        onMoveForward = { onMoveCategory(bucket.category, 1) },
                        onClick = {
                            if (arrangeCategories) onMoveCategory(bucket.category, 1)
                            else onOpenCategory(bucket.category)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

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
                items = state.recentFiles.take(15),
                key = { it.path },
                contentType = { if (it.isDirectory) "folder" else it.mimeCategory }
            ) { file ->
                HomeFileRow(
                    file = file,
                    corner = corner,
                    onClick = { onOpenFile(file) },
                    onDetails = { onOpenFileDetails(file) },
                    onToggleBookmark = { onToggleBookmark(file.path) }
                )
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
            Text(volume.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = contentColor.copy(alpha = 0.72f), maxLines = 1)
        }
    }
}

@Composable
private fun CategoryBucketTile(
    bucket: CategoryBucket,
    corner: androidx.compose.ui.unit.Dp,
    arrangeMode: Boolean = false,
    canMoveBack: Boolean = false,
    canMoveForward: Boolean = false,
    onMoveBack: () -> Unit = {},
    onMoveForward: () -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(corner)
    val accent = categoryAccent(bucket.category)
    Surface(
        modifier = modifier
            .clip(shape)
            .then(
                if (arrangeMode) Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), shape)
                else Modifier
            )
            .bouncyClick(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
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
            Text("${bucket.itemCount} • ${bucket.sizeLabel}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AnimatedVisibility(visible = arrangeMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (canMoveBack) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .bouncyClick(enabled = canMoveBack, pressedScale = 0.85f, onClick = onMoveBack)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Move earlier",
                                tint = if (canMoveBack) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (canMoveForward) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .bouncyClick(enabled = canMoveForward, pressedScale = 0.85f, onClick = onMoveForward)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Move later",
                                tint = if (canMoveForward) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeFileRow(
    file: FileItem,
    corner: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier
) {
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
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileThumbnailBox(
                file = file,
                size = 44.dp,
                decodeSizePx = 128
            )
            Spacer(modifier = Modifier.width(14.dp))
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
