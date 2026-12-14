package com.expressive.files.data.security

import androidx.datastore.core.DataStoreFactory
import com.expressive.files.data.NetworkConnectionConfig
import com.expressive.files.data.VaultAuthType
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
}
