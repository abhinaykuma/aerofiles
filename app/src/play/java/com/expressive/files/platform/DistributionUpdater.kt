package com.expressive.files.platform

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import com.expressive.files.data.AppUpdateInfo
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.UpdateVerificationOutcome
import java.io.File

/**
 * Play Store updater boundary: compile-time no-op with zero self-updater, GitHub release polling, or package installer code.
 */
internal object DistributionUpdater {

    fun shouldOpenUpdateFromIntent(intent: Intent?): Boolean = false

    fun scheduleOrCancelBackgroundChecks(context: Context) = Unit

    suspend fun checkLatestRelease(): Result<AppUpdateInfo?> = Result.success(null)

    fun showUpdateAvailableNotification(context: Context, update: AppUpdateInfo) = Unit

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit
    ): Result<File> = Result.failure(UnsupportedOperationException("Updates are managed through Google Play."))

    suspend fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String?
    ): UpdateVerificationOutcome = UpdateVerificationOutcome.Rejected("Updates are managed through Google Play.")

    fun canRequestPackageInstalls(context: Context): Boolean = false

    fun buildInstallPermissionIntent(context: Context): Intent? = null

    fun buildPackageInstallerIntent(context: Context, apkFile: File): Intent? = null

    @Composable
    fun AppUpdateSheet(
        updateState: AppUpdateUiState,
        onUpdateNow: () -> Unit,
        onLater: () -> Unit
    ) = Unit
}
