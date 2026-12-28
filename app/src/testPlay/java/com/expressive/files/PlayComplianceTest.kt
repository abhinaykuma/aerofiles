package com.expressive.files

import android.content.Intent
import com.expressive.files.data.Support
import com.expressive.files.platform.DistributionPackages
import com.expressive.files.platform.DistributionUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayComplianceTest {

    @Test
    fun playBuildConfigMatchesPlayRequirements() {
        assertEquals("com.abhinay.aerofiles", BuildConfig.APPLICATION_ID)
        assertEquals(26, BuildConfig.VERSION_CODE)
        assertEquals("3.2", BuildConfig.VERSION_NAME)
        assertTrue(BuildConfig.IS_PLAY_STORE)
        assertFalse(BuildConfig.ENABLE_SELF_UPDATER)
        assertTrue(BuildConfig.HAS_GMS_SCANNER)
    }

    @Test
    fun playDisablesUpdaterAndApkInstallation() {
        assertFalse(DistributionUpdater.shouldOpenUpdateFromIntent(Intent()))
        assertFalse(DistributionPackages.supportsApkInspector)
        assertFalse(DistributionPackages.allowApkInstallIntents)
    }

    @Test
    fun playSupportExcludesPaymentsAndTargetsPlayAppId() {
        assertTrue(Support.playStoreWebUrl.contains(BuildConfig.APPLICATION_ID))
        assertTrue(Support.playStoreMarketUri.contains(BuildConfig.APPLICATION_ID))
        assertFalse(Support.shareText.contains("upi://", ignoreCase = true))
        assertFalse(Support.shareText.contains("buymeacoffee", ignoreCase = true))
        assertFalse(Support.shareText.contains("sponsors", ignoreCase = true))
    }

    @Test
    fun targetSdk36SkipsLocalNetworkRuntimePromptEvenOnSdk37() {
        val gate = NetworkPermissionGate()
        var ran = 0
        assertFalse(gate.request(sdk = 37, targetSdk = 36, granted = false) { ran++ })
        assertEquals(1, ran)
    }
}
