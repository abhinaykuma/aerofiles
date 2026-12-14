package com.expressive.files.data.security

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

/**
 * Provides Tink AEAD and StreamingAead primitives anchored to isolated Android Keystore
 * master keys, with automatic recovery if the hardware keystore key is lost or invalidated
 * (e.g., after backup/restore or OEM keystore errors).
 */
internal object TinkKeyManager {

    const val ALIAS_VAULT_STREAMING = "aerofiles_vault_streaming_mk_v2"
    const val ALIAS_VAULT_SECRETS = "aerofiles_vault_secrets_mk_v2"
    const val ALIAS_NETWORK_SECRETS = "aerofiles_network_secrets_mk_v2"

    private const val PREF_VAULT_STREAMING = "aerofiles_tink_vault_streaming"
    private const val KEYSET_VAULT_STREAMING = "vault_streaming_keyset_v2"

    private const val PREF_VAULT_SECRETS = "aerofiles_tink_vault_secrets"
    private const val KEYSET_VAULT_SECRETS = "vault_secrets_keyset_v2"

    private const val PREF_NETWORK_SECRETS = "aerofiles_tink_network_secrets"
    private const val KEYSET_NETWORK_SECRETS = "network_secrets_keyset_v2"

    private val initLock = Any()

    @Volatile
    private var tinkRegistered = false

    @Volatile
    private var vaultStreamingAead: StreamingAead? = null

    @Volatile
    private var vaultSecretsAead: Aead? = null

    @Volatile
    private var networkSecretsAead: Aead? = null

    fun ensureRegistered() {
        if (tinkRegistered) return
        synchronized(initLock) {
            if (!tinkRegistered) {
                AeadConfig.register()
                StreamingAeadConfig.register()
                tinkRegistered = true
            }
        }
    }

    fun getVaultStreamingAead(context: Context): StreamingAead {
        vaultStreamingAead?.let { return it }
        synchronized(initLock) {
            vaultStreamingAead?.let { return it }
            ensureRegistered()
            val handle = buildOrRecoverKeyset(
                context = context.applicationContext,
                prefFile = PREF_VAULT_STREAMING,
                keysetName = KEYSET_VAULT_STREAMING,
                keystoreAlias = ALIAS_VAULT_STREAMING,
                templateName = "AES256_GCM_HKDF_1MB"
            )
            return handle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java).also {
                vaultStreamingAead = it
            }
        }
    }

    fun getVaultSecretsAead(context: Context): Aead {
        vaultSecretsAead?.let { return it }
        synchronized(initLock) {
            vaultSecretsAead?.let { return it }
            ensureRegistered()
            val handle = buildOrRecoverKeyset(
                context = context.applicationContext,
                prefFile = PREF_VAULT_SECRETS,
                keysetName = KEYSET_VAULT_SECRETS,
                keystoreAlias = ALIAS_VAULT_SECRETS,
                templateName = "AES256_GCM"
            )
            return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java).also {
                vaultSecretsAead = it
            }
        }
    }

    fun getNetworkSecretsAead(context: Context): Aead {
        networkSecretsAead?.let { return it }
        synchronized(initLock) {
            networkSecretsAead?.let { return it }
            ensureRegistered()
            val handle = buildOrRecoverKeyset(
                context = context.applicationContext,
                prefFile = PREF_NETWORK_SECRETS,
                keysetName = KEYSET_NETWORK_SECRETS,
                keystoreAlias = ALIAS_NETWORK_SECRETS,
                templateName = "AES256_GCM"
            )
            return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java).also {
                networkSecretsAead = it
            }
        }
    }

    private fun buildOrRecoverKeyset(
        context: Context,
        prefFile: String,
        keysetName: String,
        keystoreAlias: String,
        templateName: String
    ): KeysetHandle {
        return try {
            buildKeyset(context, prefFile, keysetName, keystoreAlias, templateName)
        } catch (err: Exception) {
            if (isKeystoreOrCryptoFailure(err)) {
                resetCorruptedKeyset(context, prefFile, keystoreAlias)
                buildKeyset(context, prefFile, keysetName, keystoreAlias, templateName)
            } else {
                throw err
            }
        }
    }

    private fun buildKeyset(
        context: Context,
        prefFile: String,
        keysetName: String,
        keystoreAlias: String,
        templateName: String
    ): KeysetHandle {
        return AndroidKeysetManager.Builder()
            .withSharedPref(context, keysetName, prefFile)
            .withKeyTemplate(KeyTemplates.get(templateName))
            .withMasterKeyUri("android-keystore://$keystoreAlias")
            .build()
            .keysetHandle
    }

    private fun resetCorruptedKeyset(context: Context, prefFile: String, keystoreAlias: String) {
        runCatching { context.deleteSharedPreferences(prefFile) }
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias(keystoreAlias)) {
                keyStore.deleteEntry(keystoreAlias)
            }
        }
    }

    fun isKeystoreOrCryptoFailure(err: Throwable): Boolean {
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
