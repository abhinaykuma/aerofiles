package com.expressive.files.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import com.expressive.files.BuildConfig
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.UiDensity
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.ColorTagBadge
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.LocalUiDensity
import kotlinx.coroutines.delay

@Composable
internal fun SearchPillBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearchSubmit: () -> Unit = {}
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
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
internal fun FileListRowCard(
    file: FileItem,
    corner: Dp,
    modifier: Modifier = Modifier,
    showFileExtensions: Boolean = true,
    selectionMode: Boolean,
    selected: Boolean,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onRecover: () -> Unit = {},
    onLongClick: () -> Unit,
) {
    val uiDensity = LocalUiDensity.current
    val verticalPadding = when (uiDensity) {
        UiDensity.COMPACT -> 9.dp
        UiDensity.STANDARD -> 13.dp
        UiDensity.COMFORTABLE -> 17.dp
    }
    val optimized = BuildConfig.OPTIMIZE_FILE_LISTINGS
    val target = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val bg = animateColorAsState(
        targetValue = target,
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
            )
            // Read the animated color in draw, so spring frames skip row composition.
            .then(if (optimized) Modifier.drawBehind { drawRect(bg.value) } else Modifier),
        shape = shape,
        color = if (optimized) Color.Transparent else bg.value,
        contentColor = contentColorFor(if (optimized) target else bg.value)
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
internal fun FileGridCard(
    file: FileItem,
    corner: Dp,
    modifier: Modifier = Modifier,
    showFileExtensions: Boolean = true,
    selectionMode: Boolean,
    selected: Boolean,
    isPlaying: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val optimized = BuildConfig.OPTIMIZE_FILE_LISTINGS
    val target = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val bg = animateColorAsState(
        targetValue = target,
        animationSpec = MotionSpecs.colorSpring(),
        label = "gridCardBg"
    )
    val shape = RoundedCornerShape(corner)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected || isPlaying) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .bouncyClick(onLongClick = onLongClick, onClick = onClick)
            // Read the animated color in draw, so spring frames skip row composition.
            .then(if (optimized) Modifier.drawBehind { drawRect(bg.value) } else Modifier),
        shape = shape,
        color = if (optimized) Color.Transparent else bg.value,
        contentColor = contentColorFor(if (optimized) target else bg.value)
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
internal fun PaneColumn(
    header: @Composable () -> Unit,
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
        Column {
            header()
            LazyColumn(
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 128.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    files,
                    key = { it.path },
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
}

@Composable
internal fun CategorySkeletonShimmer(
    isGridView: Boolean,
    modifier: Modifier = Modifier,
    gridColumns: Int = 2,
    corner: Dp,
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

@Composable
internal fun EmptyDirectoryCard(
    state: FileManagerUiState,
    isAudioMode: Boolean,
    corner: Dp
) {
    val (emptyTitle, emptyBody) = when {
        state.searchQuery.isNotBlank() -> "No matches found" to "No filename or PDF text matched \"${state.searchQuery}\"."
        state.currentVolumeKind == StorageVolumeKind.TRASH -> "Bin is empty" to "Deleted items appear here for recovery or permanent shredding."
        state.currentVolumeKind == StorageVolumeKind.VAULT -> "Vault is empty" to "Move sensitive files here to encrypt them with AES-256."
        isAudioMode -> "No audio files" to "No audio files matched in this view."
        else -> "No files here" to "Tap + to create a folder or paste copied items."
    }
    Surface(
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(emptyTitle, style = MaterialTheme.typography.titleMedium)
            Text(
                emptyBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
