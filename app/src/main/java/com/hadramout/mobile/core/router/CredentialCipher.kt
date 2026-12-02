package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Versioned authenticated envelope; network/router/endpoint is associated data. */
internal object CredentialCipher {
    private const val VERSION: Byte = 1
    private const val IV_SIZE = 12
    private const val MAX_ENVELOPE = 8192

    fun encrypt(key: SecretKey, endpoint: RouterEndpoint, credentials: RouterCredentials): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeUTF(credentials.username)
            it.writeUTF(credentials.password)
        }
        val plain = bytes.toByteArray()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad(endpoint))
            val iv = cipher.iv
            if (iv.size != IV_SIZE) throw GeneralSecurityException("Unexpected IV length")
            return byteArrayOf(VERSION) + iv + cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun decrypt(key: SecretKey, endpoint: RouterEndpoint, envelope: ByteArray): RouterCredentials {
        if (envelope.size !in (1 + IV_SIZE + 16)..MAX_ENVELOPE || envelope[0] != VERSION) {
            throw GeneralSecurityException("Invalid credential envelope")
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, envelope.copyOfRange(1, 1 + IV_SIZE)))
        cipher.updateAAD(aad(endpoint))
        val plain = cipher.doFinal(envelope, 1 + IV_SIZE, envelope.size - 1 - IV_SIZE)
        try {
            return DataInputStream(ByteArrayInputStream(plain)).use {
                val credentials = RouterCredentials(it.readUTF(), it.readUTF())
                if (it.read() != -1) throw GeneralSecurityException("Unexpected credential data")
                credentials
            }
        } finally { plain.fill(0) }
    }

    private fun aad(endpoint: RouterEndpoint): ByteArray =
        ("hadramout-router-credential-v1:" + endpoint.binding()).toByteArray(Charsets.UTF_8)
}
