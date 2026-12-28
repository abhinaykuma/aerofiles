package com.expressive.files.ui.screens

import com.expressive.files.ui.motion.predictiveBackGesture
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import com.expressive.files.ui.components.rememberThemeReveal
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.expressive.files.BuildConfig
import com.expressive.files.data.AccentPreset
import com.expressive.files.data.CleanerLoadStatus
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.MotionFeel
import com.expressive.files.data.Support
import com.expressive.files.data.UiDensity
import com.expressive.files.data.formatFileSize
import com.expressive.files.platform.DistributionPackages
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyExpandableCard
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.ThemeMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: FileManagerUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshStorage: () -> Unit = {},
    onEnsureCleanersLoaded: (Boolean) -> Unit = {},
    onRetryCleanupScan: () -> Unit = {},
    onRetryMessagingScan: () -> Unit = {},
    onOpenAutomation: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onOpenCompressDocs: () -> Unit,
    onToggleMessagingGroup: (String) -> Unit,
    onCleanMessagingClutter: () -> Unit,
    onToggleCleanupSelection: (String) -> Unit,
    onRunCleanup: () -> Unit,
    onOpenDuplicateFinder: () -> Unit,
    onOpenWifiTransfer: () -> Unit,
    onOpenNetworkBrowser: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAmoledBlack: (Boolean) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetAccentPreset: (AccentPreset) -> Unit,
    onSetCornerRadius: (Float) -> Unit,
    onSetNavBarFloating: (Boolean) -> Unit,
    onSetShowNavBarLabels: (Boolean) -> Unit,
    onSetUiDensity: (UiDensity) -> Unit,
    onSetStartInFiles: (Boolean) -> Unit,
    onSetMotionFeel: (MotionFeel) -> Unit,
    onSetGridColumns: (Int) -> Unit,
    onSetShowFileExtensions: (Boolean) -> Unit,
    onSetShowHiddenFiles: (Boolean) -> Unit,
    onOpenVaultSettings: () -> Unit,
    onLockVault: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenSupport: () -> Unit,
) {
    val corner = LocalExpressiveCornerRadius.current
    val reveal = rememberThemeReveal(state.appearance.themeMode, onSetThemeMode)
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var chooseLaunch by rememberSaveable { mutableStateOf(false) }
    var messagingExpanded by rememberSaveable { mutableStateOf(false) }
    var cleanerExpanded by rememberSaveable { mutableStateOf(false) }
    val menuScroll = rememberLazyListState()
    val back: () -> Unit = { if (page == SettingsPage.MAIN) onBack() else page = SettingsPage.MAIN }
    val context = LocalContext.current

    if (BuildConfig.ENABLE_COLD_START_OPT) {
        LaunchedEffect(page, state.hasAllFilesAccess) {
            if (page == SettingsPage.CLEANERS) {
                onEnsureCleanersLoaded(false)
            }
        }
    }

    if (chooseLaunch) {
        AlertDialog(
            onDismissRequest = { chooseLaunch = false },
            title = { Text("Open on launch") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(false to "Overview", true to "Internal Storage").forEach { (files, label) ->
                        val active = files == state.appearance.startInFiles
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .bouncyClick(role = Role.RadioButton) {
                                onSetStartInFiles(files)
                                chooseLaunch = false
                            }.semantics { selected = active }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = active, onClick = null)
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseLaunch = false }) { Text("Cancel") } }
        )
    }

    Surface(
        modifier = modifier.fillMaxSize().zIndex(44f).predictiveBackGesture(onBack = back).then(reveal.modifier),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BouncyIconButton(onClick = back, icon = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                Text(page.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() })
                if (page != SettingsPage.APPEARANCE) {
                    BouncyIconButton(onClick = {
                        if (BuildConfig.ENABLE_COLD_START_OPT && page == SettingsPage.CLEANERS) {
                            onEnsureCleanersLoaded(true)
                        } else {
                            onRefreshStorage()
                        }
                        Toast.makeText(context, "Refreshing storage…", Toast.LENGTH_SHORT).show()
                    }, icon = Icons.Rounded.Refresh, contentDescription = "Refresh storage")
                }
            }
            AnimatedContent(
                targetState = page,
                transitionSpec = { MotionSpecs.PopEnter togetherWith MotionSpecs.PopExit },
                label = "Settings page"
            ) { current ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = if (current == SettingsPage.MAIN) menuScroll else rememberLazyListState(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (current) {
                        SettingsPage.MAIN -> {
                            item("theme") { ThemePicker(state.appearance.themeMode, reveal.choose) }
                            item("preferences") {
                                SettingsGroup {
                                    SettingsLink("Appearance", Icons.Rounded.Palette, Tone.LILAC,
                                        detail = "Colors, motion and layout") { page = SettingsPage.APPEARANCE }
                                    SettingsLink("Open on launch", Icons.Rounded.Home, Tone.BLUE,
                                        value = if (state.appearance.startInFiles) "Internal Storage" else "Overview") {
                                        chooseLaunch = true
                                    }
                                }
                            }
                            item("tools") {
                                SettingsGroup("Storage & tools") {
                                    SettingsLink("Storage cleaners", Icons.Rounded.CleaningServices, Tone.MINT,
                                        detail = state.messagingStatus ?: "Duplicates, chat media and large files") {
                                        page = SettingsPage.CLEANERS
                                    }
                                    val active = state.janitorRules.count { it.isEnabled }
                                    SettingsLink("Automation", Icons.Rounded.AutoFixHigh, Tone.AMBER,
                                        value = if (active > 0) "$active active" else null, onClick = onOpenAutomation)
                                    if (DistributionPackages.supportsApkInspector) {
                                        SettingsLink("APK Inspector", Icons.Rounded.Android, Tone.MINT, onClick = onOpenApkInspector)
                                    }
                                    SettingsLink("Compress documents", Icons.Rounded.Compress, Tone.BLUE, onClick = onOpenCompressDocs)
                                }
                            }
                            item("network") {
                                SettingsGroup("Connections") {
                                    SettingsLink("Wi-Fi PC Transfer", Icons.Rounded.Wifi, Tone.BLUE,
                                        value = if (state.wifiServerRunning) "Running" else null, onClick = onOpenWifiTransfer)
                                    SettingsLink("Remote shares", Icons.Rounded.Lan, Tone.LILAC,
                                        detail = "SMB, FTP and WebDAV", onClick = onOpenNetworkBrowser)
                                }
                            }
                            item("security") {
                                SettingsGroup("Security & privacy") {
                                    SettingsLink("Vault security", Icons.Rounded.Security, Tone.AMBER,
                                        value = if (state.vaultSettings.isConfigured) state.vaultSettings.lockType.label else "Set up",
                                        onClick = onOpenVaultSettings)
                                    if (state.isVaultUnlocked) {
                                        SettingsLink("Lock Vault now", Icons.Rounded.Lock, Tone.AMBER, onClick = onLockVault)
                                    }
                                    SettingsLink("Privacy policy", Icons.Rounded.Policy, Tone.MINT, onClick = onOpenPrivacyPolicy)
                                }
                            }
                            item("about") {
                                val update = state.updateState
                                SettingsGroup("About AeroFiles") {
                                    SettingsLink(Support.entryTitle, Icons.Rounded.Favorite, Tone.ROSE,
                                        detail = Support.entrySubtitle, onClick = onOpenSupport)
                                    when {
                                        BuildConfig.IS_PLAY_STORE -> {
                                            SettingsLink(
                                                title = "AeroFiles ${BuildConfig.VERSION_NAME}",
                                                icon = Icons.Rounded.Info,
                                                tone = Tone.BLUE,
                                                detail = "Google Play edition • Updates via Google Play",
                                                enabled = false,
                                                onClick = {}
                                            )
                                        }
                                        BuildConfig.ENABLE_SELF_UPDATER -> {
                                            SettingsLink(if (update.availableUpdate == null) "Check for updates" else "Update available",
                                                Icons.Rounded.SystemUpdate, Tone.BLUE,
                                                detail = "Version ${BuildConfig.VERSION_NAME} · ${update.statusLabel}",
                                                enabled = !update.isChecking && !update.isDownloading,
                                                onClick = if (update.availableUpdate != null) onOpenUpdateSheet else onCheckForUpdates)
                                        }
                                        else -> {
                                            SettingsLink("AeroFiles ${BuildConfig.VERSION_NAME} · FOSS", Icons.Rounded.SystemUpdate, Tone.BLUE,
                                                detail = "Updates are managed outside the app.", enabled = false, onClick = {})
                                        }
                                    }
                                }
                            }
                        }
                        SettingsPage.APPEARANCE -> {
                            item(key = "appearance_studio_header", contentType = "appearance_hdr") {
                                Surface(
                                    shape = RoundedCornerShape(corner),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                        SettingsSwitchRow(
                                            title = "Pure black",
                                            subtitle = "Use a black background in dark mode",
                                            checked = state.appearance.amoledBlack,
                                            onCheckedChange = onSetAmoledBlack
                                        )
                                        SettingsSwitchRow(
                                            title = "Wallpaper colors",
                                            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Match your Android wallpaper" else "Requires Android 12 or later",
                                            checked = state.appearance.dynamicColor,
                                            onCheckedChange = onSetDynamicColor
                                        )
                                    }
                                }
                            }

                            item(key = "appearance_accent_palette", contentType = "appearance_palette") {
                                Surface(
                                    shape = RoundedCornerShape(corner),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Accent color", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = if (state.appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "From wallpaper" else state.appearance.accentPreset.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            AccentPreset.entries.forEach { preset ->
                                                val selected = state.appearance.accentPreset == preset
                                                val swatchColor = Color(preset.seedHex)
                                                Box(
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(CircleShape)
                                                        .background(swatchColor)
                                                        .then(
                                                            if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                            else Modifier
                                                        )
                                                        .bouncyClick(pressedScale = 0.88f) {
                                                            onSetAccentPreset(preset)
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (selected) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = preset.label,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "appearance_density_motion", contentType = "appearance_density") {
                                Surface(
                                    shape = RoundedCornerShape(corner),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("Layout density", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            UiDensity.entries.forEach { density ->
                                                BouncyFilterChip(
                                                    selected = state.appearance.uiDensity == density,
                                                    onClick = { onSetUiDensity(density) },
                                                    label = density.label
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text("Animation feel", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            MotionFeel.entries.forEach { feel ->
                                                BouncyFilterChip(
                                                    selected = state.appearance.motionFeel == feel,
                                                    onClick = { onSetMotionFeel(feel) },
                                                    label = feel.label
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            when (state.appearance.motionFeel) {
                                                MotionFeel.SNAPPY -> "Quick response with a short, firm stop"
                                                MotionFeel.EXPRESSIVE -> "A lively bounce that settles into place"
                                                MotionFeel.GENTLE -> "Slower movement without overshoot"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text("Grid columns", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf(2, 3, 4).forEach { cols ->
                                                BouncyFilterChip(
                                                    selected = state.appearance.gridColumns == cols,
                                                    onClick = { onSetGridColumns(cols) },
                                                    label = "$cols Columns"
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "appearance_switches_nav", contentType = "appearance_switches") {
                                Surface(
                                    shape = RoundedCornerShape(corner),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        SettingsSwitchRow(
                                            title = "Floating navigation",
                                            subtitle = if (state.appearance.navBarFloating) "Floating pill style" else "Docked bottom bar",
                                            checked = state.appearance.navBarFloating,
                                            onCheckedChange = onSetNavBarFloating
                                        )
                                        SettingsSwitchRow(
                                            title = "Navigation labels",
                                            subtitle = if (state.appearance.showNavBarLabels) "Icons + tab titles" else "Compact icon-only bar",
                                            checked = state.appearance.showNavBarLabels,
                                            onCheckedChange = onSetShowNavBarLabels
                                        )
                                        SettingsSwitchRow(
                                            title = "File extensions",
                                            subtitle = "Display suffixes like .pdf, .jpg, .apk",
                                            checked = state.appearance.showFileExtensions,
                                            onCheckedChange = onSetShowFileExtensions
                                        )
                                        SettingsSwitchRow(
                                            title = "Hidden files",
                                            subtitle = "Show files and folders starting with '.'",
                                            checked = state.appearance.showHiddenFiles,
                                            onCheckedChange = onSetShowHiddenFiles
                                        )
                                    }
                                }
                            }

                            item(key = "appearance_corner_slider", contentType = "appearance_slider") {
                                var sliderRadius by remember(state.appearance.cornerRadiusDp) {
                                    mutableFloatStateOf(state.appearance.cornerRadiusDp)
                                }
                                Surface(
                                    shape = RoundedCornerShape(corner),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(18.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Corner radius", style = MaterialTheme.typography.titleSmall)
                                            Text("${sliderRadius.toInt()} dp", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        }
                                        Slider(
                                            value = sliderRadius,
                                            onValueChange = { sliderRadius = it },
                                            onValueChangeFinished = { onSetCornerRadius(sliderRadius) },
                                            valueRange = 14f..32f
                                        )
                                    }
                                }
                            }
                        }
                        SettingsPage.CLEANERS -> {
                            item("duplicates") {
                                SettingsGroup {
                                    SettingsLink("Exact duplicates", Icons.Rounded.ContentCopy, Tone.LILAC,
                                        detail = "Compare files and review matching copies", onClick = onOpenDuplicateFinder)
                                }
                            }
                            item(key = "messaging_cleaner", contentType = "expandable") {
                                BouncyExpandableCard(
                                    expanded = messagingExpanded,
                                    onToggleExpand = { messagingExpanded = !messagingExpanded },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    header = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Forum, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("WhatsApp & Telegram", style = MaterialTheme.typography.titleMedium)
                                                Text(
                                                    text = state.messagingStatus ?: if (!BuildConfig.ENABLE_COLD_START_OPT) {
                                                        if (state.messagingClutter.isEmpty()) {
                                                            if (state.hasAllFilesAccess) "No WhatsApp/Telegram clutter found" else "Grant All Files Access to scan"
                                                        } else {
                                                            val count = state.messagingClutter.filter { it.selected }.sumOf { it.itemCount }
                                                            "$count selected • ${formatFileSize(state.selectedMessagingBytes)}"
                                                        }
                                                    } else when {
                                                        !state.hasAllFilesAccess -> "Grant All Files Access to scan"
                                                        state.messagingScanStatus == CleanerLoadStatus.SCANNING -> "Scanning messaging clutter…"
                                                        state.messagingScanStatus == CleanerLoadStatus.ERROR -> state.messagingScanError ?: "Scan failed"
                                                        state.messagingScanStatus == CleanerLoadStatus.IDLE -> "Not scanned yet"
                                                        state.messagingClutter.isEmpty() -> "No WhatsApp/Telegram clutter found"
                                                        else -> {
                                                            val count = state.messagingClutter.filter { it.selected }.sumOf { it.itemCount }
                                                            "$count selected • ${formatFileSize(state.selectedMessagingBytes)}"
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (BuildConfig.ENABLE_COLD_START_OPT && state.messagingScanStatus == CleanerLoadStatus.SCANNING) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    if (state.messagingCleaning) {
                                        Text("Keep AeroFiles open while files move. You can restore them from the Bin.",
                                            style = MaterialTheme.typography.bodyMedium)
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && !state.hasAllFilesAccess) {
                                        Text(
                                            text = "Grant All Files Access to scan WhatsApp & Telegram media folders.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.messagingScanStatus == CleanerLoadStatus.SCANNING && state.messagingClutter.isEmpty()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text(
                                                text = "Scanning Sent Images, Videos, Voice Notes, GIFs/Stickers, and Telegram caches…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.messagingScanStatus == CleanerLoadStatus.ERROR) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = state.messagingScanError ?: "Unable to scan messaging folders.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            BouncyButton(
                                                onClick = onRetryMessagingScan,
                                                leadingIcon = Icons.Rounded.Refresh,
                                                text = "Retry scan",
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.messagingScanStatus == CleanerLoadStatus.IDLE && state.messagingClutter.isEmpty()) {
                                        BouncyButton(
                                            onClick = onRetryMessagingScan,
                                            leadingIcon = Icons.Rounded.Refresh,
                                            text = "Scan WhatsApp & Telegram",
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else if (state.messagingClutter.isEmpty()) {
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
                                                enabled = !state.messagingCleaning && state.selectedMessagingBytes > 0L,
                                                leadingIcon = Icons.Rounded.CleaningServices,
                                                text = if (state.messagingCleaning) "Moving to Bin…" else "Clean ${formatFileSize(state.selectedMessagingBytes)} to Bin",
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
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
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("System clutter & large files", style = MaterialTheme.typography.titleMedium)
                                                Text(
                                                    text = if (!BuildConfig.ENABLE_COLD_START_OPT) {
                                                        if (state.cleanupSuggestions.isEmpty()) "No residual APKs or empty folders"
                                                        else "${formatFileSize(state.selectedCleanupBytes)} ready to clean"
                                                    } else when {
                                                        !state.hasAllFilesAccess -> "Grant All Files Access to scan"
                                                        state.cleanupScanStatus == CleanerLoadStatus.SCANNING -> "Scanning system clutter…"
                                                        state.cleanupScanStatus == CleanerLoadStatus.ERROR -> state.cleanupScanError ?: "Scan failed"
                                                        state.cleanupScanStatus == CleanerLoadStatus.IDLE -> "Not scanned yet"
                                                        state.cleanupSuggestions.isEmpty() -> "No residual APKs or empty folders"
                                                        else -> "${formatFileSize(state.selectedCleanupBytes)} ready to clean"
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (BuildConfig.ENABLE_COLD_START_OPT && state.cleanupScanStatus == CleanerLoadStatus.SCANNING) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    if (BuildConfig.ENABLE_COLD_START_OPT && !state.hasAllFilesAccess) {
                                        Text(
                                            text = "Grant All Files Access to scan APKs, empty folders, and large files.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.cleanupScanStatus == CleanerLoadStatus.SCANNING && state.cleanupSuggestions.isEmpty()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text(
                                                text = "Scanning residual APKs, empty folders, logs, and large files…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.cleanupScanStatus == CleanerLoadStatus.ERROR) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = state.cleanupScanError ?: "Unable to scan storage clutter.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            BouncyButton(
                                                onClick = onRetryCleanupScan,
                                                leadingIcon = Icons.Rounded.Refresh,
                                                text = "Retry scan",
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    } else if (BuildConfig.ENABLE_COLD_START_OPT && state.cleanupScanStatus == CleanerLoadStatus.IDLE && state.cleanupSuggestions.isEmpty()) {
                                        BouncyButton(
                                            onClick = onRetryCleanupScan,
                                            leadingIcon = Icons.Rounded.Refresh,
                                            text = "Scan system clutter",
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else if (state.cleanupSuggestions.isEmpty()) {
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
                        }
                    }
                }
            }
        }
    }
}

private enum class SettingsPage(val title: String) {
    MAIN("Settings"), APPEARANCE("Appearance"), CLEANERS("Storage cleaners")
}

private enum class Tone(val color: Color) {
    BLUE(Color(0xFF3667C4)), MINT(Color(0xFF137962)), LILAC(Color(0xFF7848B4)),
    AMBER(Color(0xFFA1580E)), ROSE(Color(0xFFB93666))
}

@Composable
private fun SettingsGroup(title: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 4.dp).semantics { heading() })
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalExpressiveCornerRadius.current)),
            verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
    }
}

@Composable
private fun SettingsLink(
    title: String, icon: ImageVector, tone: Tone, detail: String? = null,
    value: String? = null, enabled: Boolean = true, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val tint = if (dark) lerp(tone.color, Color.White, 0.46f) else tone.color
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp))
            .background(colors.surfaceContainerLow)
            .bouncyClick(enabled = enabled, role = Role.Button, pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(38.dp).background(tint.copy(alpha = if (dark) 0.2f else 0.12f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = colors.primary,
            modifier = Modifier.widthIn(max = 104.dp))
        if (enabled) Icon(Icons.Rounded.ChevronRight, contentDescription = null,
            tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ThemePicker(current: ThemeMode, choose: (ThemeMode, androidx.compose.ui.geometry.Offset) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalExpressiveCornerRadius.current))
        .background(colors.surfaceContainerLow).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Theme", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeMode.entries.forEach { mode ->
                val active = current == mode
                var center by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                val outline by animateColorAsState(
                    if (active) colors.primary else colors.outlineVariant,
                    animationSpec = MotionSpecs.colorSpring(), label = "Theme outline"
                )
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                        .onGloballyPositioned { center = it.boundsInRoot().center }
                        .bouncyClick(role = Role.RadioButton) { choose(mode, center) }.semantics { selected = active },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    val shape = RoundedCornerShape(16.dp)
                    Box(Modifier.fillMaxWidth().height(72.dp).border(if (active) 2.dp else 1.dp, outline, shape)
                        .padding(4.dp).clip(RoundedCornerShape(12.dp))) {
                        ThemePreview(mode)
                        if (active) {
                            Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(22.dp)
                                .background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Check, null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Text(mode.label, style = MaterialTheme.typography.labelLarge,
                        color = if (active) colors.primary else colors.onSurfaceVariant,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun ThemePreview(mode: ThemeMode) {
    val primary = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        fun DrawScope.window(dark: Boolean) {
            val ink = if (dark) Color.White else Color(0xFF1A1F33)
            val accent = if (dark) lerp(primary, Color.White, 0.48f) else lerp(primary, Color.Black, 0.16f)
            drawRect(if (dark) Color(0xFF222535) else Color(0xFFFDFBFF))
            drawRoundRect(accent, Offset(w * .12f, h * .18f), Size(w * .52f, h * .12f), CornerRadius(h * .06f))
            for (line in 0..1) {
                val y = h * (.52f + line * .24f)
                drawCircle(accent.copy(alpha = .6f), h * .065f, Offset(w * .17f, y))
                drawRoundRect(ink.copy(alpha = .24f), Offset(w * .29f, y - h * .04f),
                    Size(w * (if (line == 0) .55f else .36f), h * .08f), CornerRadius(h * .04f))
            }
        }
        window(mode == ThemeMode.DARK)
        if (mode == ThemeMode.SYSTEM) clipRect(left = w / 2f) { window(true) }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .bouncyClick(pressedScale = 0.97f) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BouncySwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
