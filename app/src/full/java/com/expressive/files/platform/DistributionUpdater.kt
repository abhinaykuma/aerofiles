package com.expressive.files.platform

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.expressive.files.BuildConfig
import com.expressive.files.data.AppUpdateInfo
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.UpdateChecker
import com.expressive.files.data.UpdateVerificationOutcome
import com.expressive.files.data.formatFileSize
import com.expressive.files.domain.updater.ApkVerificationResult
import com.expressive.files.domain.updater.ApkVerifier
import com.expressive.files.ui.components.BouncyButton
import com.expressive.files.ui.components.BouncyProgressBar
import java.io.File

/**
 * Full-distribution updater boundary backed by GitHub Releases + ApkVerifier.
 */
internal object DistributionUpdater {

    fun shouldOpenUpdateFromIntent(intent: Intent?): Boolean =
        intent?.getBooleanExtra(UpdateChecker.EXTRA_OPEN_APP_UPDATE, false) == true

    fun scheduleOrCancelBackgroundChecks(context: Context) {
        UpdateChecker.scheduleBackgroundUpdateChecks(context)
    }

    suspend fun checkLatestRelease(): Result<AppUpdateInfo?> = UpdateChecker.checkLatestRelease()

    fun showUpdateAvailableNotification(context: Context, update: AppUpdateInfo) {
        UpdateChecker.showUpdateAvailableNotification(context, update)
    }

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit
    ): Result<File> = UpdateChecker.downloadUpdateApk(context, update, onProgress)

    suspend fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String?
    ): UpdateVerificationOutcome = when (
        val res = ApkVerifier.verifyDownloadedApk(context, apkFile, expectedSizeBytes, expectedSha256Hex)
    ) {
        is ApkVerificationResult.Valid -> UpdateVerificationOutcome.Verified
        is ApkVerificationResult.Invalid -> UpdateVerificationOutcome.Rejected(res.reason)
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        UpdateChecker.canRequestPackageInstalls(context)

    fun buildInstallPermissionIntent(context: Context): Intent? =
        UpdateChecker.buildInstallPermissionIntent(context)

    fun buildPackageInstallerIntent(context: Context, apkFile: File): Intent? =
        UpdateChecker.buildPackageInstallerIntent(context, apkFile)

    @Composable
    fun AppUpdateSheet(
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
}
