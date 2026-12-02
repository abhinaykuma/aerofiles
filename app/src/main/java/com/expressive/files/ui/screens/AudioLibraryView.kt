package com.expressive.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

enum class AudioLibraryTab(val label: String) {
    SONGS("SONGS"),
    ALBUMS("ALBUMS"),
    ARTISTS("ARTISTS"),
    FOLDERS("FOLDERS")
}

private data class AudioGroupBucket(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<FileItem>
)

/**
 * PixelPlayer-inspired Audio Library view rendered when browsing FileCategory.AUDIO.
 * Features working SONGS / ALBUMS / ARTISTS / FOLDERS tabs, Shuffle CTA, Sort trigger,
 * 120Hz track cards with album covers, and clean clearance for Mini-Player + NavBar.
 */
@Composable
fun AudioLibraryView(
    state: FileManagerUiState,
    onExitAudioCategory: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenSortSheet: () -> Unit,
    onPlayTrackInQueue: (tracks: List<FileItem>, index: Int) -> Unit,
    onShuffleAndPlay: (tracks: List<FileItem>) -> Unit,
    onToggleSelection: (String) -> Unit,
    onOpenDetails: (FileItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    var activeTab by remember { mutableStateOf(AudioLibraryTab.SONGS) }
    var activeGroupKey by remember { mutableStateOf<String?>(null) }
    var activeGroupTitle by remember { mutableStateOf<String?>(null) }
    var searchVisible by remember { mutableStateOf(false) }

    val allSongs = state.directoryItems

    val albumBuckets = remember(allSongs) {
        allSongs.groupBy { it.album?.takeIf { a -> a.isNotBlank() } ?: "Single / Unknown Album" }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { (album, list) ->
                val artistLine = list.firstOrNull()?.artist ?: "Various Artists"
                AudioGroupBucket(
                    key = "album:$album",
                    title = album,
                    subtitle = "$artistLine • ${list.size} track(s)",
                    tracks = list
                )
            }
    }

    val artistBuckets = remember(allSongs) {
        allSongs.groupBy { it.artist?.takeIf { a -> a.isNotBlank() } ?: "Unknown Artist" }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { (artist, list) ->
                AudioGroupBucket(
                    key = "artist:$artist",
                    title = artist,
                    subtitle = "${list.size} track(s)",
                    tracks = list
                )
            }
    }

    val folderBuckets = remember(allSongs) {
        allSongs.groupBy { it.parentPath.ifBlank { "Device Audio" } }
            .entries
            .sortedBy { it.key.substringAfterLast('/').lowercase() }
            .map { (folderPath, list) ->
                val folderName = folderPath.substringAfterLast('/').ifBlank { "Music" }
                AudioGroupBucket(
                    key = "folder:$folderPath",
                    title = folderName,
                    subtitle = "${list.size} track(s)",
                    tracks = list
                )
            }
    }

    val visibleSongs = remember(allSongs, activeGroupKey, albumBuckets, artistBuckets, folderBuckets) {
        if (activeGroupKey == null) {
            allSongs
        } else {
            (albumBuckets + artistBuckets + folderBuckets)
                .firstOrNull { it.key == activeGroupKey }
                ?.tracks
                ?: allSongs
        }
    }

    val hasMiniPlayer = state.audioState.currentTrack != null && !state.audioState.isNowPlayingExpanded
    val bottomClearance = if (hasMiniPlayer) 204.dp else 128.dp
    val playingPath = state.audioState.currentTrack?.path

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 10.dp)
    ) {
        // Header Row: Back + "Library" + Search button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BouncyIconButton(
                onClick = {
                    if (activeGroupKey != null) {
                        activeGroupKey = null
                        activeGroupTitle = null
                    } else {
                        onExitAudioCategory()
                    }
                },
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = activeGroupTitle ?: "Library",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            BouncyIconButton(
                onClick = { searchVisible = !searchVisible },
                icon = if (searchVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                contentDescription = "Search audio",
                active = searchVisible,
                size = 42.dp
            )
        }

        AnimatedVisibility(
            visible = searchVisible || state.searchQuery.isNotBlank(),
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(44.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (state.searchQuery.isEmpty()) {
                            Text(
                                "Filter songs, albums, artists…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear",
                            modifier = Modifier
                                .size(18.dp)
                                .bouncyClick { onSearchQueryChange("") }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Pill Tabs Row: SONGS | ALBUMS | ARTISTS | FOLDERS
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(AudioLibraryTab.entries, key = { it.name }) { tab ->
                val selected = activeTab == tab && activeGroupKey == null
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.93f) {
                                activeTab = tab
                                activeGroupKey = null
                                activeGroupTitle = null
                            }
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    if (selected) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Main Elevated Library Surface Card
        Surface(
            shape = RoundedCornerShape(topStart = corner, topEnd = corner),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Toolbar: Shuffle CTA + Track Count + Sort Circle Button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .bouncyClick(pressedScale = 0.92f) {
                                if (visibleSongs.isNotEmpty()) {
                                    onShuffleAndPlay(visibleSongs)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Shuffle",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = "${visibleSongs.size} songs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    BouncyIconButton(
                        onClick = onOpenSortSheet,
                        icon = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "Sort audio",
                        size = 42.dp
                    )
                }

                when {
                    activeGroupKey != null || activeTab == AudioLibraryTab.SONGS -> {
                        if (visibleSongs.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (state.isLoading) "Loading audio library…" else "No audio tracks found.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 2.dp,
                                    bottom = bottomClearance
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = visibleSongs,
                                    key = { _, it -> "aud_${it.path}" },
                                    contentType = { _, _ -> "audio_row" }
                                ) { idx, track ->
                                    val isCurrent = track.path == playingPath
                                    val selected = track.path in state.selectedPaths
                                    AudioTrackCard(
                                        track = track,
                                        isCurrentPlaying = isCurrent,
                                        selectionMode = state.isSelectionMode,
                                        selected = selected,
                                        onClick = {
                                            if (state.isSelectionMode) onToggleSelection(track.path)
                                            else onPlayTrackInQueue(visibleSongs, idx)
                                        },
                                        onLongClick = { onToggleSelection(track.path) },
                                        onMoreClick = { onOpenDetails(track) }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val groups = when (activeTab) {
                            AudioLibraryTab.ALBUMS -> albumBuckets
                            AudioLibraryTab.ARTISTS -> artistBuckets
                            AudioLibraryTab.FOLDERS -> folderBuckets
                            AudioLibraryTab.SONGS -> emptyList()
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 2.dp,
                                bottom = bottomClearance
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = groups,
                                key = { it.key },
                                contentType = { "audio_group" }
                            ) { grp ->
                                AudioGroupCard(
                                    group = grp,
                                    tab = activeTab,
                                    onClick = {
                                        activeGroupKey = grp.key
                                        activeGroupTitle = grp.title
                                    },
                                    onPlayGroup = {
                                        if (grp.tracks.isNotEmpty()) {
                                            onPlayTrackInQueue(grp.tracks, 0)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioTrackCard(
    track: FileItem,
    isCurrentPlaying: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val containerColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        isCurrentPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (isCurrentPlaying || selected) {
                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp))
                } else Modifier
            )
            .bouncyClick(pressedScale = 0.97f, onLongClick = onLongClick, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                SquircleCheckbox(checked = selected)
                Spacer(modifier = Modifier.width(10.dp))
            }

            FileThumbnailBox(file = track, size = 50.dp, decodeSizePx = 128)

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.name.substringBeforeLast('.'),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isCurrentPlaying) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isCurrentPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val sub = listOfNotNull(
                    track.artist ?: track.album,
                    track.durationLabel ?: track.formattedSize
                ).joinToString(" • ")
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isCurrentPlaying) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Playing",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 6.dp).size(20.dp)
                )
            }

            if (!selectionMode) {
                BouncyIconButton(
                    onClick = onMoreClick,
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    size = 38.dp
                )
            }
        }
    }
}

@Composable
private fun AudioGroupCard(
    group: AudioGroupBucket,
    tab: AudioLibraryTab,
    onClick: () -> Unit,
    onPlayGroup: () -> Unit
) {
    val firstTrack = group.tracks.firstOrNull()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .bouncyClick(pressedScale = 0.97f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (tab == AudioLibraryTab.ALBUMS && firstTrack != null) {
                FileThumbnailBox(file = firstTrack, size = 50.dp, decodeSizePx = 128)
            } else {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (tab) {
                            AudioLibraryTab.ARTISTS -> Icons.Rounded.Person
                            AudioLibraryTab.FOLDERS -> Icons.Rounded.Folder
                            else -> Icons.Rounded.Album
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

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
                icon = Icons.Rounded.Shuffle,
                contentDescription = "Play group",
                size = 38.dp
            )
        }
    }
}
