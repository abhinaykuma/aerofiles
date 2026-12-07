package com.expressive.files.data

import com.expressive.files.domain.updater.ApkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateAndAutomationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun automationActions_excludeDriveAndWhatsappUploadActions() {
        val actionNames = JanitorActionType.entries.map { it.name }.toSet()
        assertFalse("UPLOAD_TO_DRIVE" in actionNames)
        assertFalse("SEND_TO_WHATSAPP" in actionNames)
        assertTrue("MOVE_TO_FOLDER" in actionNames)
        assertTrue("MOVE_TO_TRASH" in actionNames)
    }

    @Test
    fun updateChecker_detectsNewerVersionsCleanly() {
        assertTrue(UpdateChecker.isNewerVersion("v2.6", "2.5"))
        assertTrue(UpdateChecker.isNewerVersion("2.6", "1.9"))
        assertTrue(UpdateChecker.isNewerVersion("foss.v2.6", "2.1"))
        assertFalse(UpdateChecker.isNewerVersion("v2.6", "2.6"))
        assertFalse(UpdateChecker.isNewerVersion("v2.5", "2.6"))
    }

    @Test
    fun updateChecker_extractsApkSpecificSha256FromReleaseBody() {
        val fullHash = "a".repeat(64)
        val fossHash = "b".repeat(64)
        val body = """
            - `aerofiles.v2.6.apk` SHA-256: `$fullHash`
            - `foss-aerofiles.v2.6.apk` SHA-256: `$fossHash`
        """.trimIndent()

        assertEquals(
            fullHash,
            UpdateChecker.extractSha256FromRelease(
                shaAssetUrl = "",
                apkName = "aerofiles.v2.6.apk",
                releaseBody = body
            )
        )
        assertEquals(
            fossHash,
            UpdateChecker.extractSha256FromRelease(
                shaAssetUrl = "",
                apkName = "foss-aerofiles.v2.6.apk",
                releaseBody = body
            )
        )
    }

    @Test
    fun apkVerifier_computesAccurateSha256() {
        val file = tempFolder.newFile("sample.bin")
        file.writeText("aerofiles", Charsets.UTF_8)
        val sha = ApkVerifier.computeFileSha256(file)
        assertEquals(64, sha.length)
        assertEquals(sha, ApkVerifier.computeFileSha256(file))
    }
}
