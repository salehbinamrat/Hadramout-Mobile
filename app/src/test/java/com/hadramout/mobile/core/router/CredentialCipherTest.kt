package com.hadramout.mobile.core.router

import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class CredentialCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val endpoint = RouterEndpoint(UUID.randomUUID(), UUID.randomUUID(), "router.example", 8729)
    private val credentials = RouterCredentials("مشرف", "secret=123")

    @Test fun randomizedAuthenticatedRoundTrip() {
        val a = CredentialCipher.encrypt(key, endpoint, credentials)
        val b = CredentialCipher.encrypt(key, endpoint, credentials)
        assertFalse(a.contentEquals(b))
        val decoded = CredentialCipher.decrypt(key, endpoint, a)
        assertEquals(credentials.username, decoded.username)
        assertEquals(credentials.password, decoded.password)
        assertFalse(a.toString(Charsets.ISO_8859_1).contains(credentials.password))
    }

    @Test fun wrongNetworkRouterOrEndpointRejected() {
        val encrypted = CredentialCipher.encrypt(key, endpoint, credentials)
        listOf(endpoint.copy(networkId = UUID.randomUUID()), endpoint.copy(routerId = UUID.randomUUID()),
            endpoint.copy(host = "other.example"), endpoint.copy(port = 9000)).forEach {
            assertThrows(GeneralSecurityException::class.java) { CredentialCipher.decrypt(key, it, encrypted) }
        }
    }

    @Test fun tamperingAndWrongKeyRejected() {
        val encrypted = CredentialCipher.encrypt(key, endpoint, credentials)
        val wrongKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows(GeneralSecurityException::class.java) { CredentialCipher.decrypt(wrongKey, endpoint, encrypted) }
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { CredentialCipher.decrypt(key, endpoint, encrypted) }
    }

    @Test fun malformedEnvelopeAndEndpointRejected() {
        assertThrows(GeneralSecurityException::class.java) { CredentialCipher.decrypt(key, endpoint, byteArrayOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { endpoint.copy(host = "https://router.example") }
        assertThrows(IllegalArgumentException::class.java) { endpoint.copy(port = 0) }
    }
}
