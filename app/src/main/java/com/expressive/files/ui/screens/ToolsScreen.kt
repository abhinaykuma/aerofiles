package com.expressive.files.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.BuildConfig
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyExpandableCard
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.ThemeMode

@Composable
fun ToolsScreen(
    state: FileManagerUiState,
    onRescan: () -> Unit,
    onLaunchDocumentScanner: () -> Unit,
    onToggleMessagingGroup: (String) -> Unit,
    onCleanMessagingClutter: () -> Unit,
    onToggleCleanupSelection: (String) -> Unit,
    onRunCleanup: () -> Unit,
    onOpenWifiTransfer: () -> Unit,
    onOpenNetworkBrowser: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onOpenDuplicateFinder: () -> Unit,
    onOpenBurstCleaner: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenVaultSettings: () -> Unit,
    onLockVault: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAmoledBlack: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetCornerRadius: (Float) -> Unit,
    onSetNavBarFloating: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    val uriHandler = LocalUriHandler.current
    var messagingExpanded by remember { mutableStateOf(true) }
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
                    Text("Scanner, WhatsApp cleaner, LAN/PC transfer, APK & appearance", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BouncyIconButton(onClick = onRescan, icon = Icons.Rounded.Refresh, contentDescription = "Rescan")
            }
        }

        // ML Kit Document Scanner CTA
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

        // Power Tools 2x2 Grid
        item(key = "power_tools_grid", contentType = "grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToolTile(
                        title = "Wi-Fi PC Transfer",
                        subtitle = if (state.wifiServerRunning) state.wifiServerUrl else "NanoHTTPD server",
                        icon = Icons.Rounded.Wifi,
                        active = state.wifiServerRunning,
                        corner = corner,
                        onClick = onOpenWifiTransfer,
                        modifier = Modifier.weight(1f)
                    )
                    ToolTile(
                        title = "SMB / FTP / WebDAV",
                        subtitle = "Encrypted creds",
                        icon = Icons.Rounded.Lan,
                        active = false,
                        corner = corner,
                        onClick = onOpenNetworkBrowser,
                        modifier = Modifier.weight(1f)
                    )
                }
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
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
        }

        // WhatsApp & Telegram Clutter Cleaner
        item(key = "messaging_cleaner", contentType = "expandable") {
            BouncyExpandableCard(
                expanded = messagingExpanded,
                onToggleExpand = { messagingExpanded = !messagingExpanded },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                header = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Forum, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("WhatsApp & Telegram Cleaner", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (state.messagingClutter.isEmpty()) {
                                    if (state.hasAllFilesAccess) "No WhatsApp/Telegram clutter found" else "Grant All Files Access to scan"
                                } else {
                                    "${formatFileSize(state.selectedMessagingBytes)} selected across ${state.messagingClutter.size} buckets"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            ) {
                if (state.messagingClutter.isEmpty()) {
                    Text(
                        text = "Scans Sent Images, Sent Videos, Voice Notes, GIFs/Stickers, and Telegram caches.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.messagingClutter.forEach { grp ->
                            val bg by animateColorAsState(
                                targetValue = if (grp.selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                animationSpec = MotionSpecs.colorSpring(),
                                label = "msgBg_${grp.id}"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bg)
                                    .bouncyClick(pressedScale = 0.97f) { onToggleMessagingGroup(grp.id) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${grp.appName} • ${grp.bucketTitle}", style = MaterialTheme.typography.titleSmall)
                                    Text("${grp.itemCount} files • ${grp.sizeLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                BouncySwitch(checked = grp.selected, onCheckedChange = { onToggleMessagingGroup(grp.id) })
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        BouncyButton(
                            onClick = onCleanMessagingClutter,
                            enabled = state.selectedMessagingBytes > 0L,
                            leadingIcon = Icons.Rounded.CleaningServices,
                            text = "Clean ${formatFileSize(state.selectedMessagingBytes)} to Recycle Bin",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // General Storage Cleaner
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

        // Private Vault Card with Custom Lock & Biometric Settings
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
                        Text(
                            text = lockSubtitle,
                            style = MaterialTheme.typography.bodyMedium
                        )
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

        // Shizuku Android/data Bridge Card
        item(key = "shizuku_card", contentType = "shizuku") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (state.shizukuGranted) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = if (state.shizukuGranted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Shizuku Android/data Bridge", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when {
                                state.shizukuGranted -> "Connected • Restricted /Android/data & obb enabled"
                                state.shizukuAvailable -> "Shizuku running • Tap Grant to browse Android/data"
                                else -> "Start Shizuku service for Android/data & obb access"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.shizukuAvailable && !state.shizukuGranted) {
                        Spacer(modifier = Modifier.width(8.dp))
                        BouncyButton(
                            onClick = onRequestShizukuPermission,
                            text = "Grant"
                        )
                    }
                }
            }
        }

        // PixelPlayer-Inspired Appearance Studio
        item(key = "appearance_studio", contentType = "appearance") {
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("PixelPlayer Appearance Studio", style = MaterialTheme.typography.titleMedium)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            BouncyFilterChip(
                                selected = state.appearance.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = mode.label
                            )
                        }
                    }

                    AppearanceSwitchRow(
                        title = "AMOLED Pure Black",
                        subtitle = "#000000 canvas + #121212 tonal cards",
                        checked = state.appearance.amoledBlack,
                        onCheckedChange = onSetAmoledBlack
                    )
                    AppearanceSwitchRow(
                        title = "Dynamic Wallpaper Colors",
                        subtitle = "Material You (Android 12+)",
                        checked = state.appearance.dynamicColor,
                        onCheckedChange = onSetDynamicColor
                    )
                    AppearanceSwitchRow(
                        title = "Floating Pill Navigation Bar",
                        subtitle = if (state.appearance.navBarFloating) "Floating pill style" else "Docked bottom bar",
                        checked = state.appearance.navBarFloating,
                        onCheckedChange = onSetNavBarFloating
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(14.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Card Corner Radius", style = MaterialTheme.typography.titleSmall)
                            Text("${state.appearance.cornerRadiusDp.toInt()} dp", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = state.appearance.cornerRadiusDp,
                            onValueChange = onSetCornerRadius,
                            valueRange = 14f..32f
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Offline-first • Zero ads • Encrypted credentials (allowBackup=false)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // GitHub Releases App Updater Card
        item(key = "app_updates", contentType = "updates") {
            val upd = state.updateState
            Surface(
                shape = RoundedCornerShape(corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (upd.availableUpdate != null) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = if (upd.availableUpdate != null) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AeroFiles v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = upd.statusLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    if (upd.availableUpdate != null) {
                        BouncyButton(
                            onClick = onOpenUpdateSheet,
                            text = "Update"
                        )
                    } else {
                        BouncyButton(
                            onClick = onCheckForUpdates,
                            enabled = !upd.isChecking && !upd.isDownloading,
                            text = if (upd.isChecking) "Checking…" else "Check Updates"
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
                    .padding(top = 6.dp, bottom = 8.dp),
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
                            Text(
                                text = "Buy Me a Coffee",
                                style = MaterialTheme.typography.titleSmall
                            )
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
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AppearanceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .bouncyClick(pressedScale = 0.97f) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(12.dp))
        BouncySwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
