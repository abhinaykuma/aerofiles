package com.expressive.files.data.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.expressive.files.data.NetworkConnectionConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class NetworkSecretsState(
    val connections: List<NetworkConnectionConfig> = emptyList(),
    val passwords: Map<String, String> = emptyMap(),
    val migratedFromLegacy: Boolean = false
)

internal interface LegacyNetworkSource {
    fun hasLegacy(): Boolean
    fun readLegacy(): LegacyCredentialReader.LegacyNetworkPayload?
    fun deleteLegacy()
}

private class AndroidLegacyNetworkSource(private val context: Context) : LegacyNetworkSource {
    override fun hasLegacy(): Boolean = LegacyCredentialReader.hasLegacyNetworkPrefs(context)
    override fun readLegacy(): LegacyCredentialReader.LegacyNetworkPayload? =
        LegacyCredentialReader.readLegacyNetworkSecrets(context)
    override fun deleteLegacy() = LegacyCredentialReader.deleteLegacyNetworkCredentials(context)
}

/**
 * Tink AEAD-encrypted DataStore repository for SMB/FTP/WebDAV server definitions and passwords,
 * replacing deprecated `EncryptedSharedPreferences` with safe lazy migration and write verification.
 */
internal class NetworkSecretsStore internal constructor(
    private val dataStore: DataStore<NetworkSecretsState>,
    private val legacySource: LegacyNetworkSource
) {

    private val migrationMutex = Mutex()

    @Volatile
    private var migrationChecked = false

    suspend fun ensureMigrated(): NetworkSecretsState {
        val initial = dataStore.data.first()
        if (migrationChecked && initial.migratedFromLegacy) return initial
        return migrationMutex.withLock {
            val current = dataStore.data.first()
            if (current.migratedFromLegacy) {
                migrationChecked = true
                return@withLock current
            }
            val legacy = if (legacySource.hasLegacy()) {
                runCatching { legacySource.readLegacy() }.getOrNull()
            } else {
                null
            }
            val updated = if (legacy != null) {
                val mergedConnections = (current.connections + legacy.connections)
                    .distinctBy { it.id }
                val mergedPasswords = legacy.passwords + current.passwords
                dataStore.updateData {
                    it.copy(
                        connections = mergedConnections,
                        passwords = mergedPasswords,
                        migratedFromLegacy = true
                    )
                }
                val verified = dataStore.data.first()
                val writeOk = verified.migratedFromLegacy &&
                    mergedConnections.all { mc -> verified.connections.any { it == mc } } &&
                    mergedPasswords.all { (k, v) -> verified.passwords[k] == v }
                if (writeOk) {
                    legacySource.deleteLegacy()
                }
                verified
            } else {
                dataStore.updateData { it.copy(migratedFromLegacy = true) }
            }
            migrationChecked = true
            updated
        }
    }

    suspend fun loadConnections(): List<NetworkConnectionConfig> =
        ensureMigrated().connections

    suspend fun saveConnection(config: NetworkConnectionConfig, password: String) {
        ensureMigrated()
        dataStore.updateData { state ->
            val updatedConnections = state.connections.filterNot { it.id == config.id } + config
            val updatedPasswords = state.passwords.toMutableMap().apply {
                put(config.id, password)
            }
            state.copy(
                connections = updatedConnections,
                passwords = updatedPasswords,
                migratedFromLegacy = true
            )
        }
    }

    suspend fun getPassword(connectionId: String): String =
        ensureMigrated().passwords[connectionId].orEmpty()

    suspend fun deleteConnection(connectionId: String) {
        ensureMigrated()
        dataStore.updateData { state ->
            val updatedConnections = state.connections.filterNot { it.id == connectionId }
            val updatedPasswords = state.passwords - connectionId
            state.copy(
                connections = updatedConnections,
                passwords = updatedPasswords
            )
        }
    }

    companion object {
        private val stores = ConcurrentHashMap<String, DataStore<NetworkSecretsState>>()

        fun create(context: Context): NetworkSecretsStore {
            val appCtx = context.applicationContext
            val store = stores.getOrPut(appCtx.packageName) {
                DataStoreFactory.create(
                    serializer = TinkEncryptedSerializer(
                        serializer = NetworkSecretsState.serializer(),
                        defaultValue = NetworkSecretsState(),
                        storeScopeId = "network_secrets_v2",
                        aeadProvider = { TinkKeyManager.getNetworkSecretsAead(appCtx) }
                    ),
                    produceFile = { appCtx.dataStoreFile("network_secrets_v2.tink") }
                )
            }
            return NetworkSecretsStore(store, AndroidLegacyNetworkSource(appCtx))
        }
    }
}
