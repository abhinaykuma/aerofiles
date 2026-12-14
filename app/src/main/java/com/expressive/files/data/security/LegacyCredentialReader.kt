package com.expressive.files.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.expressive.files.data.NetworkConnectionConfig
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

/**
 * Isolated compatibility reader for legacy `androidx.security:security-crypto` primitives
 * (`EncryptedSharedPreferences` and `EncryptedFile`).
 *
 * Kept strictly isolated for one release cycle so existing v2.6-v2.8 users migrate seamlessly
 * to Tink-backed DataStore and Tink StreamingAead without lockouts or credential loss.
 * Scheduled for removal in the next major release once lazy migration telemetry/window closes.
 */
@Suppress("DEPRECATION")
internal object LegacyCredentialReader {

    private const val LEGACY_NETWORK_KEY_ALIAS = "aerofiles_network_master_key"
    private const val LEGACY_NETWORK_PREFS_NAME = "aerofiles_network_secrets"
    private const val LEGACY_VAULT_KEY_ALIAS = "aerofiles_vault_master_key"

    private val json = Json { ignoreUnknownKeys = true }

    data class LegacyNetworkPayload(
        val connections: List<NetworkConnectionConfig>,
        val passwords: Map<String, String>
    )

    fun hasLegacyNetworkPrefs(context: Context): Boolean {
        val prefsFile = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_NETWORK_PREFS_NAME.xml")
        return prefsFile.exists()
    }

    /**
     * Safely reads saved SMB/FTP/WebDAV connections and passwords from legacy
     * [EncryptedSharedPreferences]. Returns null and cleans up unreadable entries if the hardware
     * Android Keystore key was invalidated or missing after device restore.
     */
    fun readLegacyNetworkSecrets(context: Context): LegacyNetworkPayload? {
        if (!hasLegacyNetworkPrefs(context)) return null
        return try {
            val prefs = openLegacyEncryptedPrefs(context)
            val rawConnections = prefs.getString("saved_connections", null)
            val connections = if (!rawConnections.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<NetworkConnectionConfig>>(rawConnections) }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val passwords = mutableMapOf<String, String>()
            for (cfg in connections) {
                val pwd = prefs.getString("pwd_${cfg.id}", null)
                if (pwd != null) passwords[cfg.id] = pwd
            }
            // Also preserve any orphaned pwd_* keys just in case
            for ((key, value) in prefs.all) {
                if (key.startsWith("pwd_") && value is String) {
                    passwords.putIfAbsent(key.removePrefix("pwd_"), value)
                }
            }
            if (connections.isEmpty() && passwords.isEmpty()) null
            else LegacyNetworkPayload(connections = connections, passwords = passwords)
        } catch (err: Exception) {
            if (isCryptoOrKeystoreException(err)) {
                deleteLegacyNetworkCredentials(context)
                null
            } else {
                throw err
            }
        }
    }

    /**
     * Deletes the legacy SharedPreferences entries and removes the deprecated Android Keystore alias.
     * Should be called ONLY after verifying that the new Tink-backed store persisted the data.
     */
    fun deleteLegacyNetworkCredentials(context: Context) {
        runCatching {
            val prefs = openLegacyEncryptedPrefs(context)
            prefs.edit().clear().commit()
        }
        runCatching { context.deleteSharedPreferences(LEGACY_NETWORK_PREFS_NAME) }
        runCatching {
            val prefsFile = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_NETWORK_PREFS_NAME.xml")
            if (prefsFile.exists()) prefsFile.delete()
        }
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias(LEGACY_NETWORK_KEY_ALIAS)) {
                keyStore.deleteEntry(LEGACY_NETWORK_KEY_ALIAS)
            }
        }
    }

    /**
     * Opens a legacy v1 Vault file encrypted with deprecated `EncryptedFile` (`AES256_GCM_HKDF_4KB`),
     * falling back from `"aerofiles_vault_master_key"` to the default `MasterKey` alias if needed.
     */
    fun openLegacyVaultFileInput(context: Context, encFile: File): InputStream {
        return try {
            val primaryKey = MasterKey.Builder(context, LEGACY_VAULT_KEY_ALIAS)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedFile.Builder(
                context,
                encFile,
                primaryKey,
                EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
            ).build().openFileInput()
        } catch (primaryErr: Exception) {
            if (!isCryptoOrKeystoreException(primaryErr)) throw primaryErr
            try {
                val fallbackKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedFile.Builder(
                    context,
                    encFile,
                    fallbackKey,
                    EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
                ).build().openFileInput()
            } catch (fallbackErr: Exception) {
                throw IllegalStateException(
                    "Unable to decrypt legacy Vault file (Android Keystore key changed or unavailable)",
                    fallbackErr
                )
            }
        }
    }

    private fun openLegacyEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context, LEGACY_NETWORK_KEY_ALIAS)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            LEGACY_NETWORK_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun isCryptoOrKeystoreException(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is AEADBadTagException ||
                cur is KeyPermanentlyInvalidatedException ||
                cur is UnrecoverableKeyException ||
                cur is GeneralSecurityException ||
                cur is IOException ||
                cur is SecurityException
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }
}
