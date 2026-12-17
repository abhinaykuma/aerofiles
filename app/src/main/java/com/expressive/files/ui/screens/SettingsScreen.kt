package com.expressive.files.ui.screens

import com.expressive.files.ui.motion.predictiveBackGesture
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LightMode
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.expressive.files.BuildConfig
import com.expressive.files.data.AccentPreset
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.MotionFeel
import com.expressive.files.data.UiDensity
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyExpandableCard
import com.expressive.files.ui.components.BouncyFilterChip
import com.expressive.files.ui.components.BouncyIconButton
import com.expressive.files.ui.components.BouncySwitch
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.reactive.rememberReactiveScrollController
import com.expressive.files.ui.reactive.velocityTilt
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import com.expressive.files.ui.theme.ThemeMode

/**
 * Organized Settings Screen housing Quick Actions, Utilities & Automation, Appearance & UI Studio,
 * Cleaners, Network & PC Sharing, Vault Security, Updates & Privacy.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: FileManagerUiState,
    onBack: () -> Unit,
    onRefreshStorage: () -> Unit = {},
    onCycleDarkMode: (Boolean) -> Unit = {},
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
    onSetMotionFeel: (MotionFeel) -> Unit,
    onSetGridColumns: (Int) -> Unit,
    onSetShowFileExtensions: (Boolean) -> Unit,
    onSetShowHiddenFiles: (Boolean) -> Unit,
    onOpenVaultSettings: () -> Unit,
    onLockVault: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateSheet: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = LocalExpressiveCornerRadius.current
    var messagingExpanded by remember { mutableStateOf(false) }
    var cleanerExpanded by remember { mutableStateOf(false) }
    val scrollController = rememberReactiveScrollController()

    Surface(
        modifier = modifier
            .fillMaxSize()
            .zIndex(44f).predictiveBackGesture(onBack = onBack),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollController)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 52.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "settings_header", contentType = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BouncyIconButton(
                        onClick = onBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back"
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Settings", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Utilities, automation, appearance, cleaners & sharing",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Quick Actions: Dark Mode & Refresh Storage
            item(key = "quick_actions_row", contentType = "quick_actions") {
                val systemDark = isSystemInDarkTheme()
                val effectiveDark = when (state.appearance.themeMode) {
                    ThemeMode.SYSTEM -> systemDark
                    ThemeMode.DARK -> true
                    ThemeMode.LIGHT -> false
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = if (effectiveDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (effectiveDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(pressedScale = 0.97f) { onCycleDarkMode(systemDark) }
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (effectiveDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle Dark Mode"
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dark Mode", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = if (effectiveDark) "On • Tap for Light" else "Off • Tap for Dark",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(pressedScale = 0.97f, onClick = onRefreshStorage)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh storage index",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Refresh Storage", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "Rescan files & space",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Section 1: Utilities & Automation
            item(key = "cat_utilities_auto", contentType = "category_title") {
                SettingsCategoryLabel("Utilities & Automation")
            }

            item(key = "automation_entry", contentType = "card") {
                val activeCount = state.janitorRules.count { it.isEnabled }
                val totalCount = state.janitorRules.size
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(corner))
                        .bouncyClick(pressedScale = 0.97f, onClick = onOpenAutomation)
                ) {
                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automation", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (totalCount == 0) {
                                    "Tap to chat & build a smart rule"
                                } else {
                                    "$activeCount of $totalCount active • Chat or manage"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }

            item(key = "utilities_pair", contentType = "grid") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(onClick = onOpenApkInspector)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("APK Inspector", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Export & signatures", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(onClick = onOpenCompressDocs)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Compress, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Compress Docs", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Target KB size", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Section 2: Appearance & UI
            item(key = "cat_appearance", contentType = "category_title") {
                SettingsCategoryLabel("Appearance & UI")
            }

            item(key = "appearance_studio_header", contentType = "appearance_hdr") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .velocityTilt(scrollController, tiltFactor = 0.6f)
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("AeroFiles Appearance Studio", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Colors, motion feel, grid layout & file display",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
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

                        SettingsSwitchRow(
                            title = "AMOLED Pure Black",
                            subtitle = "#000000 canvas + #121212 tonal cards",
                            checked = state.appearance.amoledBlack,
                            onCheckedChange = onSetAmoledBlack
                        )
                        SettingsSwitchRow(
                            title = "Dynamic Wallpaper Colors",
                            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Material You (turn off to pick Accent Color)" else "Uses custom Accent Palette below",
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
                        .velocityTilt(scrollController, tiltFactor = 0.6f)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Accent Color Palette", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (state.appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Wallpaper Active" else state.appearance.accentPreset.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                        .velocityTilt(scrollController, tiltFactor = 0.6f)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Layout Density", style = MaterialTheme.typography.titleSmall)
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
                        Text("Animation Feel", style = MaterialTheme.typography.titleSmall)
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
                        Text("Grid Columns", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        .velocityTilt(scrollController, tiltFactor = 0.6f)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsSwitchRow(
                            title = "Floating Pill Navigation Bar",
                            subtitle = if (state.appearance.navBarFloating) "Floating pill style" else "Docked bottom bar",
                            checked = state.appearance.navBarFloating,
                            onCheckedChange = onSetNavBarFloating
                        )
                        SettingsSwitchRow(
                            title = "Navigation Labels",
                            subtitle = if (state.appearance.showNavBarLabels) "Icons + tab titles" else "Compact icon-only bar",
                            checked = state.appearance.showNavBarLabels,
                            onCheckedChange = onSetShowNavBarLabels
                        )
                        SettingsSwitchRow(
                            title = "Show File Extensions",
                            subtitle = "Display suffixes like .pdf, .jpg, .apk",
                            checked = state.appearance.showFileExtensions,
                            onCheckedChange = onSetShowFileExtensions
                        )
                        SettingsSwitchRow(
                            title = "Show Hidden Files",
                            subtitle = "Reveal dotfiles and folders starting with '.'",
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
                        .velocityTilt(scrollController, tiltFactor = 0.6f)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Card Corner Radius", style = MaterialTheme.typography.titleSmall)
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

            // Section 3: Storage Cleaners
            item(key = "cat_cleaners", contentType = "category_title") {
                SettingsCategoryLabel("Storage Cleaners")
            }

            item(key = "exact_duplicates_card", contentType = "card") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(corner))
                        .bouncyClick(onClick = onOpenDuplicateFinder)
                ) {
                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Exact Duplicates", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Fast 3-stage size + partial fingerprint + SHA-256 scan",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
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
                                text = "Clean ${formatFileSize(state.selectedMessagingBytes)} to Bin",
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

            // Section 4: Network & PC Sharing
            item(key = "cat_network", contentType = "category_title") {
                SettingsCategoryLabel("Network & PC Sharing")
            }

            item(key = "network_pair", contentType = "grid") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = if (state.wifiServerRunning) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(onClick = onOpenWifiTransfer)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Wi-Fi PC Transfer", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (state.wifiServerRunning) state.wifiServerUrl else "Browser LAN server",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(corner),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(corner))
                            .bouncyClick(onClick = onOpenNetworkBrowser)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Lan, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("SMB / FTP / WebDAV", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Remote shares & FTP", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Section 5: Security, Updates & Privacy
            item(key = "cat_security_updates", contentType = "category_title") {
                SettingsCategoryLabel("Security, Updates & Privacy")
            }

            item(key = "vault_security_card", contentType = "card") {
                val vs = state.vaultSettings
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(corner))
                        .bouncyClick(pressedScale = 0.97f, onClick = onOpenVaultSettings)
                ) {
                    Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Vault Security", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (vs.isConfigured) "${vs.lockType.label} active • Open Vault from Overview" else "Configure PIN, Password or Pattern",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.isVaultUnlocked) {
                            Spacer(modifier = Modifier.width(8.dp))
                            BouncyButton(onClick = onLockVault, text = "Lock")
                        } else {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                        }
                    }
                }
            }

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
                            Text(
                                text = if (BuildConfig.ENABLE_SELF_UPDATER) {
                                    "AeroFiles v${BuildConfig.VERSION_NAME}"
                                } else {
                                    "AeroFiles v${BuildConfig.VERSION_NAME} (FOSS)"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (BuildConfig.ENABLE_SELF_UPDATER) {
                                    upd.statusLabel
                                } else {
                                    "Updates managed via F-Droid / IzzyOnDroid / Obtainium"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (BuildConfig.ENABLE_SELF_UPDATER) {
                            Spacer(modifier = Modifier.width(10.dp))
                            if (upd.availableUpdate != null) {
                                BouncyButton(onClick = onOpenUpdateSheet, text = "Update")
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
            }

            item(key = "settings_privacy", contentType = "privacy") {
                Surface(
                    shape = RoundedCornerShape(corner),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(corner))
                        .bouncyClick(pressedScale = 0.97f, onClick = onOpenPrivacyPolicy)
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Policy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Privacy Policy", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "All data remains locally on your device • Zero tracking",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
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
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .bouncyClick(pressedScale = 0.97f) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BouncySwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
