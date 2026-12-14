package com.expressive.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileItem
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.FileThumbnailBox
import com.expressive.files.ui.motion.bouncyClick

internal enum class AudioGroupTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders")
}

internal data class AudioGroupBucket(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<FileItem>
)

@Composable
internal fun AudioGroupCard(
    group: AudioGroupBucket,
    tab: AudioGroupTab,
    corner: Dp,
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
