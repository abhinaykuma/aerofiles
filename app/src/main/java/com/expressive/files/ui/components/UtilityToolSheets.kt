package com.expressive.files.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.expressive.files.NetworkPermissionGate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.BuildConfig
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.DuplicateGroup
import com.expressive.files.data.FileItem
import com.expressive.files.data.ImageOutputFormat
import com.expressive.files.data.ImageProcessor
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.data.NetworkConnectionConfig
import com.expressive.files.data.NetworkProtocol
import com.expressive.files.data.NetworkRepository
import com.expressive.files.data.RemoteEntry
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.motion.bouncyClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
internal fun ImageToolsSheetContent(
    files: List<FileItem>,
    onDone: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val first = files.firstOrNull() ?: return
    var selectedFormat by remember { mutableStateOf(ImageOutputFormat.WEBP) }
    var maxDimension by remember { mutableIntStateOf(1600) }
    var squareCrop by remember { mutableStateOf(false) }
    var watermark by remember { mutableStateOf("") }
    var batchPrefix by remember { mutableStateOf("Photo") }

    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Image Studio (${files.size} selected)", style = MaterialTheme.typography.titleLarge)

        BouncyButton(
            onClick = {
                scope.launch {
                    var ok = 0
                    files.forEach { f ->
                        if (ImageProcessor.stripExifMetadata(context, f.path).isSuccess) ok++
                    }
                    onDone("Stripped EXIF/GPS metadata from $ok image(s)")
                }
            },
            text = "Strip EXIF & GPS Location",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Convert & Export (${first.name})", style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ImageOutputFormat.entries, key = { it.name }, contentType = { "img_format" }) { fmt ->
                BouncyFilterChip(selected = selectedFormat == fmt, onClick = { selectedFormat = fmt }, label = fmt.name)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(
                items = listOf(0 to "Original", 2048 to "2048px", 1080 to "1080px", 512 to "512px"),
                key = { it.first },
                contentType = { "img_dim" }
            ) { (dim, lbl) ->
                BouncyFilterChip(selected = maxDimension == dim, onClick = { maxDimension = dim }, label = lbl)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .bouncyClick { squareCrop = !squareCrop }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("1:1 Square Center Crop", style = MaterialTheme.typography.titleSmall)
            BouncySwitch(checked = squareCrop, onCheckedChange = { squareCrop = it })
        }
        OutlinedTextField(
            value = watermark,
            onValueChange = { watermark = it },
            label = { Text("Watermark text (optional)") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        BouncyButton(
            onClick = {
                scope.launch {
                    ImageProcessor.processAndSave(context, first.path, maxDimension, squareCrop, selectedFormat, watermark)
                        .onSuccess { out -> onDone("Saved ${out.name}") }
                        .onFailure { err -> onDone("Image failed: ${err.message}") }
                }
            },
            text = "Export Processed ${selectedFormat.name}",
            modifier = Modifier.fillMaxWidth()
        )

        if (files.size > 1) {
            OutlinedTextField(
                value = batchPrefix,
                onValueChange = { batchPrefix = it },
                label = { Text("Batch rename pattern prefix") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            BouncyButton(
                onClick = {
                    scope.launch {
                        ImageProcessor.batchPatternRename(context, files.map { it.path }, batchPrefix)
                            .onSuccess { n -> onDone("Renamed $n files as ${batchPrefix}_1…") }
                            .onFailure { onDone(it.message ?: "Rename failed") }
                    }
                },
                text = "Batch Rename ${files.size} Files",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun AutoOrganizeSheetContent(defaultPath: String, onRun: (String) -> Unit, onCancel: () -> Unit) {
    var folderPath by remember { mutableStateOf(defaultPath) }
    Text("Auto-Organize Folder", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        "Sorts loose files into PDFs/, Presentations/, Documents/, Spreadsheets/, Ebooks/, Installers/, Archives/, Images/, Videos/, and Audio/.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(14.dp))
    OutlinedTextField(
        value = folderPath,
        onValueChange = { folderPath = it },
        label = { Text("Target folder path") },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        BouncyButton(onClick = { onRun(folderPath) }, leadingIcon = Icons.Rounded.AutoFixHigh, text = "Organize Now", modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun DuplicateFinderSheetContent(
    groups: List<DuplicateGroup>,
    onDeleteCopies: (List<String>) -> Unit,
    onClose: () -> Unit
) {
    Text("Exact SHA-256 Duplicates (${groups.size} groups)", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(10.dp))
    if (groups.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "No exact duplicate files found on storage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        BouncyButton(onClick = onClose, text = "Done", modifier = Modifier.fillMaxWidth())
    } else {
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(groups, key = { it.sha256 }, contentType = { "dup_group" }) { grp ->
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "${grp.files.firstOrNull()?.name ?: "Duplicate"} • ${grp.sizeLabel} each",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${grp.files.size} identical copies (SHA-256 ${grp.sha256.take(12)}…)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        BouncyButton(
                            onClick = { onDeleteCopies(grp.files.drop(1).map { it.path }) },
                            text = "Keep 1, Trash ${grp.files.size - 1} Copy",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ApkInspectorSheetContent(
    apps: List<InstalledAppInfo>,
    onExportApk: (InstalledAppInfo) -> Unit,
    onInstallApk: (InstalledAppInfo) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var inspected by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val inspectedApp = inspected
    if (inspectedApp != null) {
        val app = inspectedApp
        Text(app.appName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${app.packageName} • v${app.versionName} (${app.versionCode})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(10.dp))
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("APK Size: ${app.apkSizeLabel}", style = MaterialTheme.typography.bodyMedium)
                Text("Signer SHA-256: ${app.signingSha256}", style = MaterialTheme.typography.bodyMedium)
                Text("Permissions (${app.permissions.size}): ${app.permissions.take(6).joinToString { it.substringAfterLast('.') }}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = { onExportApk(app) }, leadingIcon = Icons.Rounded.Download, text = "Export APK", modifier = Modifier.weight(1f))
            BouncyButton(onClick = { onInstallApk(app) }, leadingIcon = Icons.Rounded.Android, text = "Reinstall", containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        BouncyButton(onClick = { inspected = null }, text = "Back to App List", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth())
    } else {
        Text("APK Inspector & Extractor (${apps.size})", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Filter installed apps") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(10.dp))
        val filtered = remember(apps, query) {
            apps.filter { query.isBlank() || it.appName.contains(query, true) || it.packageName.contains(query, true) }
        }
        if (filtered.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (apps.isEmpty()) "No installed APKs found." else "No installed apps matched \"$query\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.packageName }, contentType = { "apk_item" }) { app ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().bouncyClick(pressedScale = 0.97f) { inspected = app }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${app.packageName} • ${app.apkSizeLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun networkAction(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val gate = remember { NetworkPermissionGate() }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        gate.finish(granted)
    }
    if (denied) {
        Text("Allow nearby devices to connect over your local network, then try again.",
            color = MaterialTheme.colorScheme.error)
        androidx.compose.material3.TextButton(onClick = {
            context.startActivity(android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri()
            ))
        }) { Text("Open app permissions") }
    }
    return { action ->
        denied = false
        val granted = Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
        if (gate.request(Build.VERSION.SDK_INT, granted, action) && Build.VERSION.SDK_INT >= 37) {
            launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
}

@Composable
internal fun NetworkBrowserSheetContent(onDownloaded: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { NetworkRepository(context) }
    var saved by remember { mutableStateOf<List<NetworkConnectionConfig>>(emptyList()) }
    LaunchedEffect(repo) {
        saved = withContext(Dispatchers.IO) { repo.loadSavedConnections() }
    }
    var protocol by remember { mutableStateOf(NetworkProtocol.SMB) }
    var name by remember { mutableStateOf("Studio NAS") }
    var host by remember { mutableStateOf("192.168.1.20") }
    var portText by remember { mutableStateOf("445") }
    var sharePath by remember { mutableStateOf("Shared") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var activeConfig by remember { mutableStateOf<NetworkConnectionConfig?>(null) }
    var remoteEntries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var currentSubPath by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val active = activeConfig
    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SMB / FTP / WebDAV Clients", style = MaterialTheme.typography.titleLarge)
        val withNetwork = networkAction()
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(CircleShape))
        }
        if (active == null) {
            if (saved.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(saved, key = { it.id }, contentType = { "net_saved" }) { cfg ->
                        BouncyFilterChip(
                            selected = false,
                            onClick = {
                                withNetwork {
                                    activeConfig = cfg
                                    currentSubPath = ""
                                    statusMsg = null
                                    scope.launch {
                                        isLoading = true
                                        try {
                                            val pwd = withContext(Dispatchers.IO) { repo.getPassword(cfg.id) }
                                            repo.listRemoteDirectory(cfg, pwd, "")
                                                .onSuccess { remoteEntries = it; statusMsg = null }
                                                .onFailure { statusMsg = "Connect failed: ${it.message}" }
                                        } finally {
                                            isLoading = false
                                        }
                                    }
                                }
                            },
                            label = "${cfg.name} (${cfg.protocol})",
                            leadingIcon = Icons.Rounded.Lan
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NetworkProtocol.entries.forEach { p ->
                    BouncyFilterChip(
                        selected = protocol == p,
                        onClick = {
                            protocol = p
                            portText = when (p) {
                                NetworkProtocol.SMB -> "445"
                                NetworkProtocol.FTP -> "21"
                                NetworkProtocol.WEBDAV -> "443"
                            }
                        },
                        label = p.label
                    )
                }
            }
            if (protocol == NetworkProtocol.FTP) {
                Text("FTP sends passwords and files without encryption. Use only on a trusted network.",
                    style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display name") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / IP") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(2f))
                OutlinedTextField(value = portText, onValueChange = { portText = it }, label = { Text("Port") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = sharePath, onValueChange = { sharePath = it }, label = { Text("Share / Base path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
            }
            BouncyButton(
                onClick = {
                    withNetwork {
                        val cfg = NetworkConnectionConfig(
                            id = UUID.randomUUID().toString().take(8),
                            name = name.ifBlank { host },
                            protocol = protocol.name,
                            host = host.trim(),
                            port = portText.toIntOrNull() ?: 445,
                            shareOrBasePath = sharePath.trim(),
                            username = username.trim()
                        )
                        activeConfig = cfg
                        currentSubPath = ""
                        statusMsg = null
                        scope.launch {
                            isLoading = true
                            try {
                                val updatedSaved = withContext(Dispatchers.IO) {
                                    repo.saveConnection(cfg, password)
                                    repo.loadSavedConnections()
                                }
                                saved = updatedSaved
                                repo.listRemoteDirectory(cfg, password, "")
                                    .onSuccess { remoteEntries = it; statusMsg = null }
                                    .onFailure { statusMsg = "Connection error: ${it.message}" }
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                },
                leadingIcon = Icons.Rounded.Lan,
                text = "Save & Connect",
                modifier = Modifier.fillMaxWidth()
            )
            statusMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        } else {
            val cfg = active
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${cfg.name} / $currentSubPath",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                BouncyButton(
                    onClick = {
                        activeConfig = null
                        remoteEntries = emptyList()
                        currentSubPath = ""
                        statusMsg = null
                        isLoading = false
                    },
                    text = "Disconnect",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            }
            statusMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            if (!isLoading && remoteEntries.isEmpty() && statusMsg == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "This remote folder is empty.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            remoteEntries.take(25).forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().bouncyClick {
                        scope.launch {
                            isLoading = true
                            try {
                                val pwd = withContext(Dispatchers.IO) { repo.getPassword(cfg.id) }
                                if (entry.isDirectory) {
                                    currentSubPath = entry.remotePath
                                    repo.listRemoteDirectory(cfg, pwd, entry.remotePath)
                                        .onSuccess { remoteEntries = it; statusMsg = null }
                                        .onFailure { statusMsg = it.message }
                                } else {
                                    val dl = withContext(Dispatchers.IO) {
                                        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                    }
                                    repo.downloadRemoteFile(cfg, pwd, entry.remotePath, entry.name, dl)
                                        .onSuccess { onDownloaded("Downloaded ${it.name} to Downloads") }
                                        .onFailure { statusMsg = "Download failed: ${it.message}" }
                                }
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Download, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(entry.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(entry.sizeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun WifiTransferSheetContent(running: Boolean, url: String, error: String?, onToggle: (String?) -> Unit) {
    var protect by remember { mutableStateOf(true) }
    var acknowledged by remember(running) { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Box(
            modifier = Modifier.size(58.dp).clip(CircleShape).background(if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Wifi, contentDescription = null)
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text("Manage on PC (Wi-Fi Web Server)", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (running) "On the same Wi-Fi, type the full address into your PC browser. Include http:// and the port number. If prompted, use the name aero."
                else "Anyone who connects can browse, download and upload files in shared storage. HTTP sends files and passwords without encryption. Use a private Wi-Fi network and a temporary password.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (running) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(url, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text("If it fails, check for HTTPS-only mode, VPN or guest network isolation. Restart the server after switching networks.",
                style = MaterialTheme.typography.bodySmall)
        } else if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (!running) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Require password", Modifier.weight(1f))
                BouncySwitch(checked = protect, onCheckedChange = { protect = it; acknowledged = false })
            }
            if (protect) OutlinedTextField(
                value = password, onValueChange = { password = it }, singleLine = true,
                label = { Text("Session password (username aero)") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (protect) "I trust this network" else "Allow anyone on this Wi-Fi to access files without a password", Modifier.weight(1f))
                BouncySwitch(checked = acknowledged, onCheckedChange = { acknowledged = it })
            }
        }
        val withNetwork = networkAction()
        BouncyButton(
            enabled = running || (acknowledged && (!protect || password.isNotBlank())),
            onClick = {
                if (running) {
                    onToggle(null)
                    password = ""
                } else {
                    withNetwork { onToggle(password.takeIf { protect }) }
                }
            },
            leadingIcon = Icons.Rounded.Wifi,
            text = if (running) "Stop Server" else "Start Wi-Fi Transfer Server",
            containerColor = if (running) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary,
            contentColor = if (running) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun AppUpdateSheetContent(
    updateState: AppUpdateUiState,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit
) {
    val info = updateState.availableUpdate ?: return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("AeroFiles Update Ready", style = MaterialTheme.typography.titleLarge)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = info.versionTag,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "Current v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Text("What's New", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = info.changelog,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (updateState.isDownloading || updateState.downloadedApkPath != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BouncyProgressBar(
                    fraction = updateState.downloadProgress.coerceIn(0f, 1f),
                    color = MaterialTheme.colorScheme.primary
                )
                val pct = (updateState.downloadProgress * 100f).toInt().coerceIn(0, 100)
                val progressText = if (updateState.downloadedApkPath != null && !updateState.isDownloading) {
                    "Downloaded (${formatFileSize(updateState.downloadedBytes)}) • Ready to install"
                } else {
                    "Downloading ${info.assetName} • $pct% (${formatFileSize(updateState.downloadedBytes)})"
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        updateState.errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(
                onClick = onLater,
                enabled = !updateState.isDownloading,
                text = "Later",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = onUpdateNow,
                enabled = !updateState.isDownloading,
                leadingIcon = Icons.Rounded.SystemUpdate,
                text = when {
                    updateState.isDownloading -> "Downloading…"
                    updateState.downloadedApkPath != null -> "Install Now"
                    updateState.errorMessage != null -> "Retry Download"
                    else -> "Update Now"
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
