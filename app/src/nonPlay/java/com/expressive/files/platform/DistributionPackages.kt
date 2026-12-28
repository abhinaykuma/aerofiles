package com.expressive.files.platform

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.ApkToolsRepository
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.motion.bouncyClick
import java.io.File

/**
 * Full & FOSS package-inspector & APK-installer bridge.
 */
internal object DistributionPackages {
    const val supportsApkInspector: Boolean = true
    const val allowApkInstallIntents: Boolean = true

    suspend fun loadInstalledApps(context: Context, includeSystem: Boolean = false): List<InstalledAppInfo> =
        ApkToolsRepository(context).loadInstalledApps(includeSystem = includeSystem)

    suspend fun exportApkToDownloads(context: Context, app: InstalledAppInfo): Result<File> =
        ApkToolsRepository(context).exportApkToDownloads(app)

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> =
        ApkToolsRepository(context).launchApkInstaller(apkFile)

    @Composable
    fun ApkInspectorSheet(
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
}
