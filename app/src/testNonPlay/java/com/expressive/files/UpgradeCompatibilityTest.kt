package com.expressive.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeCompatibilityTest {
    @Test fun publishedUsersCanUpgradeWithinTheirEdition() {
        assertEquals("com.expressive.files", BuildConfig.APPLICATION_ID)
        if (BuildConfig.FLAVOR == "full") {
            assertTrue(BuildConfig.VERSION_CODE > 26) // Published GitHub v3.2
            assertEquals("3.3", BuildConfig.VERSION_NAME)
        } else {
            assertEquals("foss", BuildConfig.FLAVOR)
            assertTrue(BuildConfig.VERSION_CODE > 25) // Published FOSS v3.1
            assertEquals("3.2", BuildConfig.VERSION_NAME)
        }
        assertEquals(BuildConfig.FLAVOR == "full", BuildConfig.ENABLE_SELF_UPDATER)
        assertEquals(BuildConfig.FLAVOR == "full", BuildConfig.HAS_GMS_SCANNER)
    }
}
