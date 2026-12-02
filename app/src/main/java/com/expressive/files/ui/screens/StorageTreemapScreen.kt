package com.expressive.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expressive.files.data.TreemapNode
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.motion.bouncyClick
import kotlin.math.abs
import kotlin.math.roundToInt

private data class TreemapRect(
    val node: TreemapNode,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val sharePercent: Int
)

/**
 * Interactive Visual Storage Treemap ("DiskUsage" style).
 * Uses binary space partitioning on precomputed TreemapNode sizes for smooth 120fps rendering.
 */
@Composable
fun StorageTreemapScreen(
    rootNode: TreemapNode?,
    breadcrumbs: List<TreemapNode>,
    isLoading: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDrillDown: (TreemapNode) -> Unit,
    onBreadcrumbClick: (TreemapNode) -> Unit,
    onOpenInBrowser: (String) -> Unit
) {
    val activeNode = breadcrumbs.lastOrNull() ?: rootNode
    val density = LocalDensity.current

    val palette = listOf(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer,
        MaterialTheme.colorScheme.surfaceContainerHigh,
        Color(0xFF2E5B88).copy(alpha = 0.25f),
        Color(0xFF7B4E7F).copy(alpha = 0.25f)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BouncyIconButton(
                onClick = onBack,
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back"
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Storage Treemap", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = activeNode?.let { "${it.name} • ${it.sizeLabel}" } ?: "Scanning directory sizes…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BouncyIconButton(
                onClick = onRefresh,
                icon = Icons.Rounded.Refresh,
                contentDescription = "Rescan treemap"
            )
        }

        if (breadcrumbs.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(breadcrumbs, key = { it.path }) { crumb ->
                    val current = crumb.path == activeNode?.path
                    Surface(
                        shape = CircleShape,
                        color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.bouncyClick { onBreadcrumbClick(crumb) }
                    ) {
                        Text(
                            text = crumb.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(6.dp)
        ) {
            if (isLoading || activeNode == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Calculating directory treemap…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (activeNode.children.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(activeNode.name, style = MaterialTheme.typography.titleMedium)
                        Text(activeNode.sizeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                val widthPx = with(density) { maxWidth.toPx() }
                val heightPx = with(density) { maxHeight.toPx() }
                val gapPx = with(density) { 4.dp.toPx() }
                val rects = remember(activeNode, widthPx, heightPx) {
                    computeTreemapLayout(
                        items = activeNode.children,
                        totalSize = activeNode.sizeBytes.coerceAtLeast(1L),
                        x = 0f,
                        y = 0f,
                        w = widthPx,
                        h = heightPx,
                        gap = gapPx
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    rects.forEachIndexed { idx, rect ->
                        val tileColor = palette[abs(rect.node.colorSeed + idx) % palette.size]
                        val tileW = with(density) { rect.w.coerceAtLeast(0f).toDp() }
                        val tileH = with(density) { rect.h.coerceAtLeast(0f).toDp() }
                        val showTitle = rect.w > 90f && rect.h > 56f
                        val showMeta = rect.w > 110f && rect.h > 88f

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(rect.x.roundToInt(), rect.y.roundToInt()) }
                                .size(tileW, tileH)
                                .clip(RoundedCornerShape(16.dp))
                                .background(tileColor)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                .bouncyClick(pressedScale = 0.96f) {
                                    if (rect.node.isDirectory && rect.node.children.isNotEmpty()) {
                                        onDrillDown(rect.node)
                                    } else {
                                        onOpenInBrowser(rect.node.path)
                                    }
                                }
                                .padding(8.dp)
                        ) {
                            if (showTitle) {
                                Column {
                                    Text(
                                        text = rect.node.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (showMeta) {
                                        Text(
                                            text = "${rect.node.sizeLabel} (${rect.sharePercent}%)",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activeNode != null) {
            Spacer(modifier = Modifier.height(10.dp))
            BouncyButton(
                onClick = { onOpenInBrowser(activeNode.path) },
                leadingIcon = Icons.Rounded.FolderOpen,
                text = "Browse ${activeNode.name}",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun computeTreemapLayout(
    items: List<TreemapNode>,
    totalSize: Long,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    gap: Float
): List<TreemapRect> {
    if (items.isEmpty() || w <= 4f || h <= 4f) return emptyList()
    if (items.size == 1) {
        val node = items.first()
        val pct = ((node.sizeBytes * 100.0) / totalSize.coerceAtLeast(1L)).roundToInt().coerceIn(1, 100)
        return listOf(TreemapRect(node, x, y, w, h, pct))
    }

    val groupSum = items.sumOf { it.sizeBytes }.coerceAtLeast(1L)
    var running = 0L
    var splitIdx = 1
    val half = groupSum / 2L
    for (i in 0 until items.size - 1) {
        running += items[i].sizeBytes
        splitIdx = i + 1
        if (running >= half) break
    }

    val firstHalf = items.subList(0, splitIdx)
    val secondHalf = items.subList(splitIdx, items.size)
    val ratio = (firstHalf.sumOf { it.sizeBytes }.toFloat() / groupSum.toFloat()).coerceIn(0.15f, 0.85f)

    return if (w >= h) {
        val w1 = (w - gap) * ratio
        val w2 = (w - gap) - w1
        computeTreemapLayout(firstHalf, totalSize, x, y, w1, h, gap) +
            computeTreemapLayout(secondHalf, totalSize, x + w1 + gap, y, w2, h, gap)
    } else {
        val h1 = (h - gap) * ratio
        val h2 = (h - gap) - h1
        computeTreemapLayout(firstHalf, totalSize, x, y, w, h1, gap) +
            computeTreemapLayout(secondHalf, totalSize, x, y + h1 + gap, w, h2, gap)
    }
}
