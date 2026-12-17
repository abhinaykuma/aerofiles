package com.expressive.files.data.security

import androidx.datastore.core.DataStoreFactory
import com.expressive.files.data.NetworkConnectionConfig
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.VaultCryptoDelegate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import kotlin.random.Random

class VaultAndCredentialCryptoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    init {
        AeadConfig.register()
        StreamingAeadConfig.register()
    }

    private fun newStreamingAead(template: String = "AES256_GCM_HKDF_1MB"): StreamingAead =
        KeysetHandle.generateNew(KeyTemplates.get(template))
            .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)

    private fun newAead(): Aead =
        KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM"))
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)

    @Test
    fun streamingAeadMultiChunkRoundTrip_isByteExact() {
        val streamingAead = newStreamingAead("AES256_GCM_HKDF_1MB")
        val metadataAead = newAead()
        val engine = VaultStreamingEngine(
            streamingAeadProvider = { streamingAead },
            metadataAeadProvider = { metadataAead },
            legacyInputOpener = { throw AssertionError("Should not fall back to legacy for AERO_V2") }
        )

        // > 1 MB payload guarantees multi-segment HKDF key derivation & chunked AEAD framing.
        val payload = Random(42).nextBytes(1_400_000)
        val encFile = tempFolder.newFile("vault_item.aes")
        val metaFile = tempFolder.newFile("vault_item.aes.meta")

        engine.encryptStreamToFile(ByteArrayInputStream(payload), encFile)
        assertTrue(encFile.exists() && encFile.length() > payload.size)
        assertFalse(File(encFile.parentFile, "${encFile.name}.tmp").exists())

        val magic = ByteArray(VaultStreamingEngine.FILE_MAGIC_V2.size)
        encFile.inputStream().use { it.read(magic) }
        assertArrayEquals(VaultStreamingEngine.FILE_MAGIC_V2, magic)

        val decrypted = engine.openDecryptingStream(encFile).use { it.readBytes() }
        assertArrayEquals(payload, decrypted)

        engine.writeEncryptedMetadata(metaFile, "secret_video.mp4", "/storage/emulated/0/Movies/secret_video.mp4")
        val parsedMeta = engine.readMetadata(metaFile)
        assertNotNull(parsedMeta)
        assertEquals("secret_video.mp4", parsedMeta?.first)
        assertEquals("/storage/emulated/0/Movies/secret_video.mp4", parsedMeta?.second)
    }

    @Test
    fun streamingAeadWrongAad_throwsAndYieldsZeroPlaintext() {
        val streamingAead = newStreamingAead("AES256_GCM_HKDF_4KB")
        val aead = newAead()
        val engine = VaultStreamingEngine(
            streamingAeadProvider = { streamingAead },
            metadataAeadProvider = { aead },
            legacyInputOpener = { throw AssertionError("Legacy should not be invoked") }
        )

        val payload = "Sensitive financial document contents".repeat(500).toByteArray(Charsets.UTF_8)
        val encFile = tempFolder.newFile("entry_a.aes")
        engine.encryptStreamToFile(
            input = ByteArrayInputStream(payload),
            targetFile = encFile,
            associatedData = "entry_a.aes".toByteArray(Charsets.UTF_8)
        )

        val collected = ByteArrayOutputStream()
        try {
            engine.openDecryptingStream(
                encFile = encFile,
                associatedData = "wrong_entry.aes".toByteArray(Charsets.UTF_8)
            ).use { stream ->
                val buf = ByteArray(4096)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    collected.write(buf, 0, read)
                }
            }
            fail("Expected decryption with mismatched AAD to fail")
        } catch (expected: Exception) {
            assertTrue(expected is IOException || expected is GeneralSecurityException)
            assertEquals("No plaintext should be returned on AAD mismatch", 0, collected.size())
        }
    }

    @Test
    fun streamingAeadTamperedCiphertext_throwsAndNeverReturnsPartialPlaintext() {
        val streamingAead = newStreamingAead("AES256_GCM_HKDF_1MB")
        val engine = VaultStreamingEngine(
            streamingAeadProvider = { streamingAead },
            metadataAeadProvider = { newAead() },
            legacyInputOpener = { throw AssertionError("Legacy should not be invoked") }
        )

        val payload = Random(99).nextBytes(1_200_000)
        val encFile = tempFolder.newFile("tamper_test.aes")
        engine.encryptStreamToFile(ByteArrayInputStream(payload), encFile)

        // Corrupt a byte inside the first encrypted segment right after the AERO_V2 header.
        val raw = encFile.readBytes()
        val flipOffset = VaultStreamingEngine.FILE_MAGIC_V2.size + 48
        raw[flipOffset] = (raw[flipOffset].toInt() xor 0xFF).toByte()
        encFile.writeBytes(raw)

        val collected = ByteArrayOutputStream()
        try {
            engine.openDecryptingStream(encFile).use { stream ->
                val buf = ByteArray(8192)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    collected.write(buf, 0, read)
                }
            }
            fail("Expected tampered ciphertext to fail authentication")
        } catch (expected: Exception) {
            assertTrue(expected is IOException || expected is GeneralSecurityException)
            assertEquals("Tampered first segment must yield zero plaintext", 0, collected.size())
        }
    }

    @Test
    fun networkSecretsMigration_copiesDataVerifiesAndDeletesLegacy() = runTest {
        val aead = newAead()
        val storeFile = File(tempFolder.root, "network_secrets_v2.tink")
        val ds = DataStoreFactory.create(
            serializer = TinkEncryptedSerializer(
                serializer = NetworkSecretsState.serializer(),
                defaultValue = NetworkSecretsState(),
                storeScopeId = "test_net",
                aeadProvider = { aead }
            ),
            scope = backgroundScope,
            produceFile = { storeFile }
        )

        val legacyCfg = NetworkConnectionConfig(
            id = "nas-1",
            name = "Home NAS",
            protocol = "SMB",
            host = "192.168.1.50",
            port = 445,
            shareOrBasePath = "Media",
            username = "abhinay"
        )
        var legacyPresent = true
        var readCalls = 0
        var deleteCalls = 0
        val fakeLegacy = object : LegacyNetworkSource {
            override fun hasLegacy(): Boolean = legacyPresent
            override fun readLegacy(): LegacyCredentialReader.LegacyNetworkPayload {
                readCalls++
                return LegacyCredentialReader.LegacyNetworkPayload(
                    connections = listOf(legacyCfg),
                    passwords = mapOf("nas-1" to "s3cr3t-p@ss")
                )
            }

            override fun deleteLegacy() {
                deleteCalls++
                legacyPresent = false
            }
        }

        val store = NetworkSecretsStore(ds, fakeLegacy)
        val loaded = store.loadConnections()
        assertEquals(listOf(legacyCfg), loaded)
        assertEquals("s3cr3t-p@ss", store.getPassword("nas-1"))
        assertEquals(1, readCalls)
        assertEquals(1, deleteCalls)
        assertFalse(legacyPresent)

        // Re-reading uses migrated Tink DataStore without touching legacy again.
        assertEquals("s3cr3t-p@ss", store.getPassword("nas-1"))
        assertEquals(1, readCalls)

        // Confirm on-disk Tink file is ciphertext, not plaintext JSON.
        val rawOnDisk = storeFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(rawOnDisk.contains("s3cr3t-p@ss"))
        assertFalse(rawOnDisk.contains("192.168.1.50"))
    }

    @Test
    fun tinkEncryptedSerializer_recoversGracefullyOnCorruptedCiphertext() = runTest {
        val aead1 = newAead()
        val aead2 = newAead() // Simulates regenerated Keystore key after device restore
        val file = File(tempFolder.root, "corrupted_store.tink")

        val serializer1 = TinkEncryptedSerializer(
            serializer = NetworkSecretsState.serializer(),
            defaultValue = NetworkSecretsState(),
            storeScopeId = "corrupt_test",
            aeadProvider = { aead1 }
        )
        file.outputStream().use {
            serializer1.writeTo(NetworkSecretsState(passwords = mapOf("k" to "v")), it)
        }

        val serializer2 = TinkEncryptedSerializer(
            serializer = NetworkSecretsState.serializer(),
            defaultValue = NetworkSecretsState(),
            storeScopeId = "corrupt_test",
            aeadProvider = { aead2 }
        )
        val recovered = file.inputStream().use { serializer2.readFrom(it) }
        assertEquals(NetworkSecretsState(), recovered)
    }

    @Test
    fun vaultSecretsMigration_preservesLegacyPinAndUpgradesNewSecretsToPbkdf2() = runTest {
        val aead = newAead()
        val file = File(tempFolder.root, "vault_secrets_v2.tink")
        val ds = DataStoreFactory.create(
            serializer = TinkEncryptedSerializer(
                serializer = VaultSecretsState.serializer(),
                defaultValue = VaultSecretsState(),
                storeScopeId = "test_vault_sec",
                aeadProvider = { aead }
            ),
            scope = backgroundScope,
            produceFile = { file }
        )

        val salt = "0123456789abcdef"
        val legacyHash = MessageDigest.getInstance("SHA-256")
            .digest("$salt:1234".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        var clearedLegacy = false
        val legacyBridge = object : LegacyVaultAuthBridge {
            override suspend fun readLegacy(): VaultSecretsState = VaultSecretsState(
                lockTypeName = VaultAuthType.PIN.name,
                credentialHash = legacyHash,
                salt = salt,
                useFingerprint = true,
                useFaceLock = false
            )

            override suspend fun clearLegacy() {
                clearedLegacy = true
            }
        }

        val store = VaultSecretsStore(ds, legacyBridge)
        val migrated = store.ensureMigrated()
        assertTrue(clearedLegacy)
        assertTrue(migrated.migratedFromLegacy)

        val legacySettings = com.expressive.files.data.VaultSecuritySettings(
            lockType = VaultAuthType.PIN,
            credentialHash = migrated.credentialHash,
            salt = migrated.salt,
            useFingerprint = true,
            useFaceLock = false
        )
        assertTrue(store.verifyVaultSecret(legacySettings, "1234"))
        assertFalse(store.verifyVaultSecret(legacySettings, "9999"))

        // Updating PIN upgrades storage format to PBKDF2 ("v2:")
        store.saveVaultSecurity(VaultAuthType.PASSWORD, "aero-pass-2026", useFingerprint = false, useFaceLock = true)
        val upgraded = store.ensureMigrated()
        assertTrue(upgraded.credentialHash.startsWith("v2:"))
        val upgradedSettings = com.expressive.files.data.VaultSecuritySettings(
            lockType = VaultAuthType.PASSWORD,
            credentialHash = upgraded.credentialHash,
            salt = upgraded.salt,
            useFingerprint = false,
            useFaceLock = true
        )
        assertTrue(store.verifyVaultSecret(upgradedSettings, "aero-pass-2026"))
        assertFalse(store.verifyVaultSecret(upgradedSettings, "1234"))
    }

    @Test
    fun vaultLockout_escalatesExponentiallyAfterFiveFailuresAndResetsOnSuccess() = runTest {
        val aead = newAead()
        val file = File(tempFolder.root, "vault_lockout_v2.tink")
        val ds = DataStoreFactory.create(
            serializer = TinkEncryptedSerializer(
                serializer = VaultSecretsState.serializer(),
                defaultValue = VaultSecretsState(),
                storeScopeId = "test_vault_lockout",
                aeadProvider = { aead }
            ),
            scope = backgroundScope,
            produceFile = { file }
        )

        var nowMs = 1_000_000L
        val noopBridge = object : LegacyVaultAuthBridge {
            override suspend fun readLegacy(): VaultSecretsState? = null
            override suspend fun clearLegacy() = Unit
        }
        val store = VaultSecretsStore(ds, noopBridge, clockMs = { nowMs })
        store.saveVaultSecurity(VaultAuthType.PIN, "2580", useFingerprint = false, useFaceLock = false)

        // Attempts 1..4 -> Invalid with remaining counts
        for (attempt in 1..4) {
            val res = store.verifyAndRecordAttempt("0000")
            assertTrue(res is VaultUnlockAttemptResult.Invalid)
            val invalid = res as VaultUnlockAttemptResult.Invalid
            assertEquals(attempt, invalid.failedAttempts)
            assertEquals(5 - attempt, invalid.attemptsUntilLockout)
        }

        // Attempt 5 -> 30s lockout
        val fifth = store.verifyAndRecordAttempt("0000") as VaultUnlockAttemptResult.LockedOut
        assertEquals(30_000L, fifth.remainingMs)

        // Even the real PIN must be rejected while lockout is active
        nowMs += 10_000L
        val blockedValid = store.verifyAndRecordAttempt("2580") as VaultUnlockAttemptResult.LockedOut
        assertEquals(20_000L, blockedValid.remainingMs)

        // Advance past 30s; 6th wrong attempt -> 1m (60_000ms)
        nowMs += 25_000L
        val sixth = store.verifyAndRecordAttempt("9999") as VaultUnlockAttemptResult.LockedOut
        assertEquals(60_000L, sixth.remainingMs)

        // Advance past 1m; 7th wrong attempt -> 5m (300_000ms)
        nowMs += 61_000L
        val seventh = store.verifyAndRecordAttempt("9999") as VaultUnlockAttemptResult.LockedOut
        assertEquals(300_000L, seventh.remainingMs)

        // Advance past 5m; 8th wrong attempt -> 15m (900_000ms)
        nowMs += 301_000L
        val eighth = store.verifyAndRecordAttempt("9999") as VaultUnlockAttemptResult.LockedOut
        assertEquals(900_000L, eighth.remainingMs)

        // Advance past 15m; correct PIN unlocks and resets persisted counter
        nowMs += 901_000L
        assertEquals(VaultUnlockAttemptResult.Success, store.verifyAndRecordAttempt("2580"))
        val afterUnlock = store.ensureMigrated()
        assertEquals(0, afterUnlock.failedAttempts)
        assertEquals(0L, afterUnlock.lockoutUntilEpochMs)

        // Subsequent failure starts from 1 again
        val freshInvalid = store.verifyAndRecordAttempt("1111") as VaultUnlockAttemptResult.Invalid
        assertEquals(1, freshInvalid.failedAttempts)
    }

    @Test
    fun vaultPreviewTextCap_enforcesStrict15MbOomCeiling() {
        val totalInputBytes = 16 * 1024 * 1024 // 16 MB stream (> 15 MB hard ceiling)
        val stream = ByteArrayInputStream(ByteArray(totalInputBytes) { 'A'.code.toByte() })

        // Even when a caller requests 32 MB, the ceiling clamps strictly at 15 MB.
        val (preview, truncated) = VaultCryptoDelegate.readBoundedTextFromStream(
            stream = stream,
            requestedMaxBytes = 32 * 1024 * 1024
        )
        assertTrue(truncated)
        assertEquals(VaultCryptoDelegate.MAX_TEXT_PREVIEW_BYTES, preview.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun immutableUuidVaultItem_allowsO1DisplayRenameWithoutBreakingAad() {
        val streamingAead = newStreamingAead("AES256_GCM_HKDF_1MB")
        val metadataAead = newAead()
        val engine = VaultStreamingEngine(
            streamingAeadProvider = { streamingAead },
            metadataAeadProvider = { metadataAead },
            legacyInputOpener = { throw AssertionError("Should not fall back to legacy") }
        )

        val payload = "Private document bytes".toByteArray(Charsets.UTF_8)
        val encFile = tempFolder.newFile("${java.util.UUID.randomUUID()}.aes")
        val metaFile = tempFolder.newFile("${encFile.name}.meta")

        engine.encryptStreamToFile(ByteArrayInputStream(payload), encFile)
        engine.writeEncryptedMetadata(metaFile, "tax_draft.pdf", "/storage/emulated/0/Download/tax_draft.pdf")

        // Simulate O(1) Vault display rename inside .meta without touching encFile or its UUID AAD
        engine.writeEncryptedMetadata(metaFile, "tax_final_2026.pdf", "/storage/emulated/0/Download/tax_final_2026.pdf")

        val decrypted = engine.openDecryptingStream(encFile).use { it.readBytes() }
        assertArrayEquals(payload, decrypted)
        val meta = engine.readMetadata(metaFile)
        assertEquals("tax_final_2026.pdf", meta?.first)
    }

    @Test fun failedPdfRewritePreservesOriginalCiphertext() {
        val key = newStreamingAead()
        val engine = VaultStreamingEngine({ key }, { newAead() }, { error("legacy") })
        val file = tempFolder.newFile("id.aes")
        engine.encryptStreamToFile("original".byteInputStream(), file)
        val broken = object : java.io.InputStream() {
            override fun read(): Int = throw IOException("interrupted")
        }
        assertTrue(runCatching { engine.encryptStreamToFile(broken, file) }.isFailure)
        assertEquals("original", engine.openDecryptingStream(file).bufferedReader().use { it.readText() })
        engine.encryptStreamToFile("edited".byteInputStream(), file)
        assertEquals("edited", engine.openDecryptingStream(file).bufferedReader().use { it.readText() })
    }

    @Test fun unreadableVaultCredentialsCannotBecomeFreshSetup() = runTest {
        val serializer = TinkEncryptedSerializer(VaultSecretsState.serializer(), VaultSecretsState(),
            "vault_secrets_v2", { newAead() })
        val bytes = ByteArrayOutputStream()
        serializer.writeTo(VaultSecretsState(lockTypeName = "PIN", credentialHash = "secret"), bytes)
        assertFalse(serializer.readFrom(bytes.toByteArray().inputStream()) == VaultSecretsState())
    }

    @Test fun wallClockJumpCannotBypassBiometricCooldown() = runTest {
        val aead = newAead()
        val file = File(tempFolder.root, "vault_lockout_v2.tink")
        val ds = DataStoreFactory.create(
            serializer = TinkEncryptedSerializer(
                serializer = VaultSecretsState.serializer(),
                defaultValue = VaultSecretsState(),
                storeScopeId = "test_vault_lockout",
                aeadProvider = { aead }
            ),
            scope = backgroundScope,
            produceFile = { file }
        )

        var nowMs = 1_000_000L
        val noopBridge = object : LegacyVaultAuthBridge {
            override suspend fun readLegacy(): VaultSecretsState? = null
            override suspend fun clearLegacy() = Unit
        }
        var elapsed = 100L
        val store = VaultSecretsStore(ds, noopBridge, { nowMs }, { elapsed }, 7)
        store.saveVaultSecurity(VaultAuthType.PIN, "2580", true, false)
        repeat(5) { store.verifyAndRecordAttempt("1234") }
        nowMs += 900_000
        assertFalse(store.resetLockout())
        assertTrue(store.verifyAndRecordAttempt("2580") is VaultUnlockAttemptResult.LockedOut)
        elapsed += 30_001
        assertTrue(store.resetLockout())
    }
}
