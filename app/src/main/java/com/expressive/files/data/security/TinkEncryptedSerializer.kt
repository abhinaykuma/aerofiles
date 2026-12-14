package com.expressive.files.data.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

/**
 * Custom DataStore [Serializer] encrypting JSON payloads with Tink [Aead] and Associated
 * Authenticated Data (AAD). Uses Tink directly so encrypted DataStore works reliably on the
 * repository's Kotlin 2.0.21 toolchain and Android Keystore hardware-backed keys.
 */
internal class TinkEncryptedSerializer<T>(
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    storeScopeId: String,
    private val aeadProvider: () -> Aead,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : Serializer<T> {

    private val associatedData: ByteArray = "aerofiles:datastore:$storeScopeId".toByteArray(Charsets.UTF_8)

    override suspend fun readFrom(input: InputStream): T {
        val ciphertext = input.readBytes()
        if (ciphertext.isEmpty()) return defaultValue
        return try {
            val plaintext = aeadProvider().decrypt(ciphertext, associatedData)
            json.decodeFromString(serializer, plaintext.toString(Charsets.UTF_8))
        } catch (_: AEADBadTagException) {
            defaultValue
        } catch (_: KeyPermanentlyInvalidatedException) {
            defaultValue
        } catch (_: UnrecoverableKeyException) {
            defaultValue
        } catch (_: GeneralSecurityException) {
            defaultValue
        } catch (_: SerializationException) {
            defaultValue
        } catch (_: RuntimeException) {
            // Hardware Keystore OEM wrappers (ProviderException, etc.) should reset cleanly to defaultValue.
            defaultValue
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        val jsonText = json.encodeToString(serializer, t)
        val ciphertext = aeadProvider().encrypt(jsonText.toByteArray(Charsets.UTF_8), associatedData)
        output.write(ciphertext)
    }
}
