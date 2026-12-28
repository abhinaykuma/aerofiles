package com.expressive.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeCompatibilityTest {
    @Test fun published31UsersCanUpgrade() {
        assertEquals("com.expressive.files", BuildConfig.APPLICATION_ID)
        assertTrue(BuildConfig.VERSION_CODE > 25)
        assertEquals("3.2", BuildConfig.VERSION_NAME)
        assertEquals(BuildConfig.FLAVOR == "full", BuildConfig.ENABLE_SELF_UPDATER)
        assertEquals(BuildConfig.FLAVOR == "full", BuildConfig.HAS_GMS_SCANNER)
    }
}
