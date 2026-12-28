package com.expressive.files.data

import androidx.compose.runtime.Immutable
import com.expressive.files.BuildConfig

@Immutable
data class AppUpdateInfo(
    val versionTag: String,
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val assetName: String,
    val assetSizeBytes: Long,
    val expectedSha256: String? = null
)

@Immutable
data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val awaitingInstallPermission: Boolean = false,
    val statusLabel: String = "v${BuildConfig.VERSION_NAME} • Up to date",
    val errorMessage: String? = null
)

internal sealed interface UpdateVerificationOutcome {
    data object Verified : UpdateVerificationOutcome
    data class Rejected(val reason: String) : UpdateVerificationOutcome
}
