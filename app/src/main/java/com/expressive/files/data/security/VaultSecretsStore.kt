package com.expressive.files.data.security

import kotlinx.coroutines.flow.flowOn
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
    val migratedFromLegacy: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
    val elapsedDeadline: Long = 0L,
    val boot: Int = -1,
    val recoveryRequired: Boolean = false
)

sealed interface VaultUnlockAttemptResult {
    data object Success : VaultUnlockAttemptResult
    data class Invalid(val failedAttempts: Int, val attemptsUntilLockout: Int) : VaultUnlockAttemptResult
    data class LockedOut(val remainingMs: Long, val lockoutUntilEpochMs: Long) : VaultUnlockAttemptResult
}

internal interface LegacyVaultAuthBridge {
    suspend fun readLegacy(): VaultSecretsState?
    suspend fun clearLegacy()
}

/**
 * Tink AEAD-encrypted DataStore storing Vault PIN/password/pattern digests, biometric lock config,
 * and persistent exponential-backoff brute-force lockout state (`failedAttempts`, `lockoutUntilEpochMs`).
 * Upgrades credential hashing to PBKDF2-HMAC-SHA256 while maintaining backward compatibility for
 * legacy v2.6-v2.8 SHA-256 digests and performing lazy verified migration from plaintext DataStore.
 */
internal class VaultSecretsStore internal constructor(
    private val dataStore: DataStore<VaultSecretsState>,
    private val legacyBridge: LegacyVaultAuthBridge,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedMs: () -> Long = clockMs,
    private val boot: Int = -1,
    private val hasFiles: () -> Boolean = { false }
) {

    private val migrationMutex = Mutex()
    private val attemptMutex = Mutex()

    @Volatile
    private var migrationChecked = false

    val vaultSecurityFlow: Flow<VaultSecuritySettings> = dataStore.data
        .onStart { ensureMigrated() }
        .map { it.toSettings() }
        .flowOn(kotlinx.coroutines.Dispatchers.IO)

    suspend fun ensureMigrated(): VaultSecretsState {
        val initial = dataStore.data.first()
        if (migrationChecked && initial.migratedFromLegacy) return initial
        return migrationMutex.withLock {
            val current = dataStore.data.first()
            if (current.migratedFromLegacy) {
                migrationChecked = true
                return@withLock current
            }
            val legacy = legacyBridge.readLegacy()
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
        check(!ensureMigrated().toSettings().recoveryRequired)
        dataStore.updateData { current ->
            if (rawSecret != null) {
                val saltHex = generateSaltHex()
                current.copy(
                    lockTypeName = lockType.name,
                    salt = saltHex,
                    credentialHash = "$PBKDF2_PREFIX${pbkdf2Hex(saltHex, rawSecret)}",
                    useFingerprint = useFingerprint,
                    useFaceLock = useFaceLock,
                    migratedFromLegacy = true,
                    failedAttempts = 0,
                    lockoutUntilEpochMs = 0L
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

    suspend fun verifyAndRecordAttempt(candidate: String): VaultUnlockAttemptResult {
        ensureMigrated()
        return attemptMutex.withLock {
            val current = dataStore.data.first()
            val now = clockMs()
            check(!current.toSettings().recoveryRequired)
            val remaining = current.remainingMs()
            if (remaining > 0) {
                return@withLock VaultUnlockAttemptResult.LockedOut(
                    remainingMs = remaining,
                    lockoutUntilEpochMs = current.lockoutUntilEpochMs
                )
            }
            val settings = current.toSettings()
            if (verifyVaultSecret(settings, candidate)) {
                if (current.failedAttempts != 0 || current.lockoutUntilEpochMs != 0L) {
                    dataStore.updateData { it.copy(failedAttempts = 0, lockoutUntilEpochMs = 0L) }
                }
                VaultUnlockAttemptResult.Success
            } else {
                val nextAttempts = current.failedAttempts + 1
                val backoffMs = computeBackoffMs(nextAttempts)
                val nextLockoutUntil = if (backoffMs > 0L) now + backoffMs else 0L
                dataStore.updateData {
                    it.copy(
                        failedAttempts = nextAttempts,
                    lockoutUntilEpochMs = nextLockoutUntil,
                    elapsedDeadline = elapsedMs() + backoffMs,
                    boot = boot
                    )
                }
                if (backoffMs > 0L) {
                    VaultUnlockAttemptResult.LockedOut(
                        remainingMs = backoffMs,
                        lockoutUntilEpochMs = nextLockoutUntil
                    )
                } else {
                    VaultUnlockAttemptResult.Invalid(
                        failedAttempts = nextAttempts,
                        attemptsUntilLockout = (LOCKOUT_THRESHOLD - nextAttempts).coerceAtLeast(0)
                    )
                }
            }
        }
    }

    suspend fun resetLockout(): Boolean {
        ensureMigrated()
        return attemptMutex.withLock {
            val current = dataStore.data.first()
            if (current.remainingMs() > 0 || !current.toSettings().isConfigured || current.recoveryRequired) return@withLock false
            if (current.failedAttempts != 0 || current.lockoutUntilEpochMs != 0L) {
                dataStore.updateData { it.copy(failedAttempts = 0, lockoutUntilEpochMs = 0L) }
            }
            true
        }
    }

    suspend fun resetAfterConfirmation(context: Context) = attemptMutex.withLock {
        check(dataStore.data.first().toSettings().recoveryRequired)
        for (name in listOf("vault", "vault_meta")) {
            val directory = java.io.File(context.filesDir, name)
            check(!directory.exists() || directory.deleteRecursively()) { "Unable to clear old Vault" }
        }
        TinkKeyManager.resetVaultKeys(context)
        dataStore.updateData { VaultSecretsState(migratedFromLegacy = true) }
    }

    private fun VaultSecretsState.remainingMs(): Long = when {
        lockoutUntilEpochMs == 0L -> 0L
        boot >= 0 && boot == this@VaultSecretsStore.boot -> elapsedDeadline - elapsedMs()
        else -> lockoutUntilEpochMs - clockMs()
    }.coerceAtLeast(0L)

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
            useFaceLock = useFaceLock,
            failedAttempts = failedAttempts,
            lockoutUntilEpochMs = lockoutUntilEpochMs,
            elapsedDeadline = if (this.boot >= 0 && this.boot == this@VaultSecretsStore.boot && lockoutUntilEpochMs != 0L) elapsedDeadline else 0L,
            ready = true,
            recoveryRequired = recoveryRequired || ((lockType == VaultAuthType.NONE || credentialHash.isBlank()) && hasFiles())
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
        const val LOCKOUT_THRESHOLD = 5
        private const val PBKDF2_PREFIX = "v2:"
        private const val PBKDF2_ITERATIONS = 100_000
        private val stores = ConcurrentHashMap<String, DataStore<VaultSecretsState>>()

        /**
         * Exponential backoff escalation once [failedAttempts] reaches 5:
         * 5 -> 30s, 6 -> 1m, 7 -> 5m, 8+ -> 15m.
         */
        fun computeBackoffMs(failedAttempts: Int): Long = when {
            failedAttempts < LOCKOUT_THRESHOLD -> 0L
            failedAttempts == 5 -> 30_000L
            failedAttempts == 6 -> 60_000L
            failedAttempts == 7 -> 300_000L
            else -> 900_000L
        }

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
            return VaultSecretsStore(store, legacyBridge,
                elapsedMs = { android.os.SystemClock.elapsedRealtime() },
                boot = android.provider.Settings.Global.getInt(appCtx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1),
                hasFiles = {
                    val dir = java.io.File(appCtx.filesDir, "vault")
                    dir.exists() && dir.list()?.isEmpty() != true
                })
        }
    }
}
