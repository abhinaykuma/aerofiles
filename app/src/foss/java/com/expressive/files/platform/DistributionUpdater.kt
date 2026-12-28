package com.expressive.files.platform

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.work.WorkManager
import com.expressive.files.data.AppUpdateInfo
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.UpdateVerificationOutcome
import java.io.File

/**
 * FOSS updater boundary: cancels any legacy periodic update work and contains zero GitHub polling or APK installer code.
 */
internal object DistributionUpdater {

    private const val LEGACY_UPDATE_WORK_NAME = "aerofiles_periodic_update_check"

    fun shouldOpenUpdateFromIntent(intent: Intent?): Boolean = false

    fun scheduleOrCancelBackgroundChecks(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(LEGACY_UPDATE_WORK_NAME)
    }

    suspend fun checkLatestRelease(): Result<AppUpdateInfo?> = Result.success(null)

    fun showUpdateAvailableNotification(context: Context, update: AppUpdateInfo) = Unit

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit
    ): Result<File> = Result.failure(UnsupportedOperationException("In-app updates are disabled in FOSS builds."))

    suspend fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String?
    ): UpdateVerificationOutcome = UpdateVerificationOutcome.Rejected("In-app updates are disabled in FOSS builds.")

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
