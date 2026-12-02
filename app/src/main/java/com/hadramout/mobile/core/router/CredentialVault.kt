package com.hadramout.mobile.core.router

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class VaultWrite { SAVED, REMOVED, ERROR }
internal sealed interface VaultRead {
    data class Found(val credentials: RouterCredentials) : VaultRead
    data object Missing : VaultRead
    data object Unavailable : VaultRead
}

/** Encrypted preferences only; AndroidKeyStore owns a non-exportable AES key.
 * Missing/inaccessible key never triggers a plaintext fallback or silent replacement.
 * Explicit save overwrites the selected endpoint's previous ciphertext.
 */
internal class CredentialVault(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("router_vault_v1", Context.MODE_PRIVATE)

    suspend fun save(endpoint: RouterEndpoint, credentials: RouterCredentials): VaultWrite = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                val key = key(create = preferences.all.isEmpty()) ?: return@synchronized VaultWrite.ERROR
                val encrypted = CredentialCipher.encrypt(key, endpoint, credentials)
                if (preferences.edit().putString(endpoint.storageKey(), Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
                    VaultWrite.SAVED else VaultWrite.ERROR
            } catch (_: Exception) { VaultWrite.ERROR }
        }
    }

    suspend fun load(endpoint: RouterEndpoint): VaultRead = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                val encoded = preferences.getString(endpoint.storageKey(), null) ?: return@synchronized VaultRead.Missing
                val key = key(create = false) ?: return@synchronized VaultRead.Unavailable
                if (encoded.length > 12000) return@synchronized VaultRead.Unavailable
                VaultRead.Found(CredentialCipher.decrypt(key, endpoint, Base64.decode(encoded, Base64.NO_WRAP)))
            } catch (_: Exception) { VaultRead.Unavailable }
        }
    }

    suspend fun remove(endpoint: RouterEndpoint): VaultWrite = withContext(Dispatchers.IO) {
        synchronized(lock) {
            try {
                if (preferences.edit().remove(endpoint.storageKey()).commit()) VaultWrite.REMOVED else VaultWrite.ERROR
            } catch (_: Exception) { VaultWrite.ERROR }
        }
    }

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(ALIAS)) return store.getKey(ALIAS, null) as? SecretKey
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
            generateKey()
        }
    }

    companion object {
        private const val ALIAS = "hadramout.router.vault.v1"
        private val lock = Any()
    }
}
