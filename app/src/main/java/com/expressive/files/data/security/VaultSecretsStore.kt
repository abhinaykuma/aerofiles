package com.expressive.files.data.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.VaultSecuritySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

@Serializable
data class VaultSecretsState(
    val lockTypeName: String = VaultAuthType.NONE.name,
    val credentialHash: String = "",
    val salt: String = "",
    val useFingerprint: Boolean = false,
    val useFaceLock: Boolean = false,
    val migratedFromLegacy: Boolean = false
)

internal interface LegacyVaultAuthBridge {
    suspend fun readLegacy(): VaultSecretsState?
    suspend fun clearLegacy()
}

/**
 * Tink AEAD-encrypted DataStore storing Vault PIN/password/pattern digests and biometric lock config,
 * upgrading credential hashing to PBKDF2-HMAC-SHA256 while maintaining backward compatibility for
 * legacy v2.6-v2.8 SHA-256 digests and performing lazy verified migration from plaintext DataStore.
 */
internal class VaultSecretsStore internal constructor(
    private val dataStore: DataStore<VaultSecretsState>,
    private val legacyBridge: LegacyVaultAuthBridge
) {

    private val migrationMutex = Mutex()

    @Volatile
    private var migrationChecked = false

    val vaultSecurityFlow: Flow<VaultSecuritySettings> = dataStore.data
        .onStart { ensureMigrated() }
        .map { it.toSettings() }

    suspend fun ensureMigrated(): VaultSecretsState {
        val initial = dataStore.data.first()
        if (migrationChecked && initial.migratedFromLegacy) return initial
        return migrationMutex.withLock {
            val current = dataStore.data.first()
            if (current.migratedFromLegacy) {
                migrationChecked = true
                return@withLock current
            }
            val legacy = runCatching { legacyBridge.readLegacy() }.getOrNull()
            val updated = if (legacy != null && legacy.credentialHash.isNotEmpty() && current.credentialHash.isEmpty()) {
                val target = legacy.copy(migratedFromLegacy = true)
                dataStore.updateData { target }
                val verified = dataStore.data.first()
                if (verified.migratedFromLegacy &&
                    verified.credentialHash == target.credentialHash &&
                    verified.salt == target.salt &&
                    verified.lockTypeName == target.lockTypeName
                ) {
                    runCatching { legacyBridge.clearLegacy() }
                }
                verified
            } else {
                dataStore.updateData { it.copy(migratedFromLegacy = true) }
            }
            migrationChecked = true
            updated
        }
    }

    suspend fun saveVaultSecurity(
        lockType: VaultAuthType,
        rawSecret: String?,
        useFingerprint: Boolean,
        useFaceLock: Boolean
    ) {
        ensureMigrated()
        dataStore.updateData { current ->
            if (rawSecret != null) {
                val saltHex = generateSaltHex()
                current.copy(
                    lockTypeName = lockType.name,
                    salt = saltHex,
                    credentialHash = "$PBKDF2_PREFIX${pbkdf2Hex(saltHex, rawSecret)}",
                    useFingerprint = useFingerprint,
                    useFaceLock = useFaceLock,
                    migratedFromLegacy = true
                )
            } else {
                current.copy(
                    lockTypeName = lockType.name,
                    useFingerprint = useFingerprint,
                    useFaceLock = useFaceLock,
                    migratedFromLegacy = true
                )
            }
        }
    }

    fun verifyVaultSecret(settings: VaultSecuritySettings, candidate: String): Boolean {
        if (!settings.isConfigured) return false
        val expectedHash = settings.credentialHash
        val actualHash = if (expectedHash.startsWith(PBKDF2_PREFIX)) {
            "$PBKDF2_PREFIX${pbkdf2Hex(settings.salt, candidate)}"
        } else {
            sha256Hex("${settings.salt}:$candidate")
        }
        return MessageDigest.isEqual(
            expectedHash.toByteArray(Charsets.UTF_8),
            actualHash.toByteArray(Charsets.UTF_8)
        )
    }

    private fun VaultSecretsState.toSettings(): VaultSecuritySettings {
        val lockType = runCatching { VaultAuthType.valueOf(lockTypeName) }
            .getOrDefault(VaultAuthType.NONE)
        return VaultSecuritySettings(
            lockType = lockType,
            credentialHash = credentialHash,
            salt = salt,
            useFingerprint = useFingerprint,
            useFaceLock = useFaceLock
        )
    }

    private fun generateSaltHex(): String {
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        return saltBytes.joinToString("") { "%02x".format(it) }
    }

    private fun pbkdf2Hex(saltHex: String, secret: String): String {
        val spec = PBEKeySpec(
            secret.toCharArray(),
            saltHex.toByteArray(Charsets.UTF_8),
            PBKDF2_ITERATIONS,
            256
        )
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded.joinToString("") { "%02x".format(it) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PBKDF2_PREFIX = "v2:"
        private const val PBKDF2_ITERATIONS = 100_000
        private val stores = ConcurrentHashMap<String, DataStore<VaultSecretsState>>()

        fun create(context: Context, legacyBridge: LegacyVaultAuthBridge): VaultSecretsStore {
            val appCtx = context.applicationContext
            val store = stores.getOrPut(appCtx.packageName) {
                DataStoreFactory.create(
                    serializer = TinkEncryptedSerializer(
                        serializer = VaultSecretsState.serializer(),
                        defaultValue = VaultSecretsState(),
                        storeScopeId = "vault_secrets_v2",
                        aeadProvider = { TinkKeyManager.getVaultSecretsAead(appCtx) }
                    ),
                    produceFile = { appCtx.dataStoreFile("vault_secrets_v2.tink") }
                )
            }
            return VaultSecretsStore(store, legacyBridge)
        }
    }
}
