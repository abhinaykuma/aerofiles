package com.expressive.files.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.ImageEditMode
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyExpandableCard
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius

/**
 * Categorized Tools Screen:
 * - Capture & Scan (ML Kit Document Scanner)
 * - Image Edit Studio (Target KB Compressor, Pixel Compressor, Dimension Resizer)
 * - File Utilities & Cleaners (APK Inspector, Exact Duplicates, Burst Cleaner, System Clutter)
 * - Security & Vault (Private AES-256 Vault + Lock Settings)
 * - Privacy Policy & Support Footer (On-Device Privacy Policy + Buy Me a Coffee + Signature)
 */
@Composable
fun ToolsScreen(
    state: FileManagerUiState,
    onRescan: () -> Unit,
    onLaunchDocumentScanner: () -> Unit,
    onOpenImageTool: (ImageEditMode) -> Unit,
    onToggleCleanupSelection: (String) -> Unit,
    onRunCleanup: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onOpenDuplicateFinder: () -> Unit,
    onOpenBurstCleaner: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenVaultSettings: () -> Unit,
    onLockVault: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    val uriHandler = LocalUriHandler.current
    var cleanerExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tools_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tools & Studio", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Categorized scanners, image editors, cleaners & vault",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BouncyIconButton(onClick = onRescan, icon = Icons.Rounded.Refresh, contentDescription = "Rescan")
            }
        }

        // Category 1: Capture & Scan
        item(key = "cat_scan", contentType = "cat_header") {
            ToolsCategoryLabel("Capture & Scan")
        }

        item(key = "mlkit_scanner", contentType = "scanner") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .bouncyClick(pressedScale = 0.97f, onClick = onLaunchDocumentScanner)
            ) {
                Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ML Kit Document Scanner", style = MaterialTheme.typography.titleMedium)
                        Text("Multi-page auto-crop camera scan → direct PDF export", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Category 2: Image Edit Studio (Target KB Compressor, Pixel Compressor, Dimension Resizer)
        item(key = "cat_image_edit", contentType = "cat_header") {
            ToolsCategoryLabel("Image Edit Studio")
        }

        item(key = "image_edit_tools", contentType = "grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToolTile(
                        title = "Target KB",
                        subtitle = "Exact KB size",
                        icon = Icons.Rounded.Compress,
                        active = false,
                        corner = corner,
                        onClick = { onOpenImageTool(ImageEditMode.TARGET_KB) },
                        modifier = Modifier.weight(1f)
                    )
                    ToolTile(
                        title = "Pixel Scale",
                        subtitle = "Pixel compressor",
                        icon = Icons.Rounded.GridOn,
                        active = false,
                        corner = corner,
                        onClick = { onOpenImageTool(ImageEditMode.PIXEL_COMPRESS) },
                        modifier = Modifier.weight(1f)
                    )
                }
                ToolTile(
                    title = "Dimension Resizer",
                    subtitle = "Change exact Width × Height pixels with optional aspect lock",
                    icon = Icons.Rounded.AspectRatio,
                    active = false,
                    corner = corner,
                    onClick = { onOpenImageTool(ImageEditMode.DIMENSION_RESIZE) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Category 3: File Cleaners & Utilities
        item(key = "cat_cleaners", contentType = "cat_header") {
            ToolsCategoryLabel("File Utilities & Cleaners")
        }

        item(key = "utility_grid", contentType = "grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToolTile(
                        title = "APK Inspector",
                        subtitle = "Export & signatures",
                        icon = Icons.Rounded.Android,
                        active = false,
                        corner = corner,
                        onClick = onOpenApkInspector,
                        modifier = Modifier.weight(1f)
                    )
                    ToolTile(
                        title = "Exact Duplicates",
                        subtitle = "SHA-256 matcher",
                        icon = Icons.Rounded.ContentCopy,
                        active = false,
                        corner = corner,
                        onClick = onOpenDuplicateFinder,
                        modifier = Modifier.weight(1f)
                    )
                }
                ToolTile(
                    title = "Burst Cleaner",
                    subtitle = "dHash similar photos",
                    icon = Icons.Rounded.PhotoLibrary,
                    active = false,
                    corner = corner,
                    onClick = onOpenBurstCleaner,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item(key = "storage_cleaner", contentType = "expandable") {
            BouncyExpandableCard(
                expanded = cleanerExpanded,
                onToggleExpand = { cleanerExpanded = !cleanerExpanded },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                header = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("System Clutter & Large Files", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (state.cleanupSuggestions.isEmpty()) "No residual APKs or empty folders"
                                else "${formatFileSize(state.selectedCleanupBytes)} ready to clean",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            ) {
                if (state.cleanupSuggestions.isEmpty()) {
                    Text("Everything looks clean.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.cleanupSuggestions.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .bouncyClick { onToggleCleanupSelection(item.id) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall)
                                    Text("${item.subtitle} • ${item.sizeLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                BouncySwitch(checked = item.selected, onCheckedChange = { onToggleCleanupSelection(item.id) })
                            }
                        }
                        BouncyButton(
                            onClick = onRunCleanup,
                            enabled = state.selectedCleanupBytes > 0L,
                            leadingIcon = Icons.Rounded.CleaningServices,
                            text = "Move ${formatFileSize(state.selectedCleanupBytes)} to Bin",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Category 4: Security & Vault
        item(key = "cat_security", contentType = "cat_header") {
            ToolsCategoryLabel("Security & Vault")
        }

        item(key = "vault_card", contentType = "vault") {
            val vs = state.vaultSettings
            val bioSummary = buildList {
                if (vs.useFingerprint) add("Fingerprint")
                if (vs.useFaceLock) add("Face Lock")
            }.joinToString(" + ")
            val lockSubtitle = when {
                state.isVaultUnlocked -> "Unlocked • Tap to browse"
                !vs.isConfigured -> "Tap to create PIN, Password or Pattern"
                bioSummary.isNotBlank() -> "${vs.lockType.label} • $bioSummary"
                else -> "Protected by ${vs.lockType.label} only"
            }

            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .bouncyClick(pressedScale = 0.97f, onClick = onOpenVault)
            ) {
                Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (state.isVaultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Private AES-256 Vault", style = MaterialTheme.typography.titleMedium)
                        Text(text = lockSubtitle, style = MaterialTheme.typography.bodyMedium)
                    }
                    BouncyIconButton(
                        onClick = onOpenVaultSettings,
                        icon = Icons.Rounded.Security,
                        contentDescription = "Vault lock settings",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        size = 40.dp
                    )
                    if (state.isVaultUnlocked) {
                        Spacer(modifier = Modifier.width(8.dp))
                        BouncyButton(
                            onClick = onLockVault,
                            text = "Lock",
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Category 5: Privacy Policy & Support
        item(key = "cat_privacy_support", contentType = "cat_header") {
            ToolsCategoryLabel("Privacy & Support")
        }

        item(key = "privacy_policy_card", contentType = "privacy") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .bouncyClick(pressedScale = 0.97f, onClick = onOpenPrivacyPolicy)
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Policy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Privacy Policy • 100% On-Device", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Your entire files, indexing, and vault data remain strictly on your device. Tap to read our Privacy Policy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Developer Support Footer
        item(key = "developer_footer", contentType = "footer") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .bouncyClick(pressedScale = 0.96f) {
                            runCatching {
                                uriHandler.openUri("https://buymeacoffee.com/abhinaykumh")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalCafe,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Buy Me a Coffee", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Support AeroFiles development",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open link",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = "Made with time by Abhinay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ToolsCategoryLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    active: Boolean,
    corner: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(corner),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .bouncyClick(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
