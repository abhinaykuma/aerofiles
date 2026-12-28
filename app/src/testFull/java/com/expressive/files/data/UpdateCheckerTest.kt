package com.expressive.files.data

import com.expressive.files.domain.updater.ApkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun updateChecker_detectsNewerVersionsCleanly() {
        assertTrue(UpdateChecker.isNewerVersion("v3.2", "3.1.1"))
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
    fun updateChecker_ignoresPlayStoreLineWhenResolvingGithubSha256() {
        val playHash = "c".repeat(64)
        val fullHash = "d".repeat(64)
        val body = """
            - `play-aerofiles.v3.1.1.apk` SHA-256: `$playHash`
            - `aerofiles.v3.1.1.apk` SHA-256: `$fullHash`
        """.trimIndent()

        assertEquals(
            fullHash,
            UpdateChecker.extractSha256FromRelease(
                shaAssetUrl = "",
                apkName = "github-aerofiles.v3.1.1.apk",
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
