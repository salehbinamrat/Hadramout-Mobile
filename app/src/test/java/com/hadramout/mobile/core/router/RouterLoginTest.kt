package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class RouterLoginTest {
    private fun reply(vararg words: String): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        RouterCodec().writeSentence(out, words.toList())
        return ByteArrayInputStream(out.toByteArray())
    }

    @Test fun modernLoginUsesSeparateWordsAndNoLogging() {
        val output = ByteArrayOutputStream()
        val credentials = RouterCredentials("operator", "secret=a")
        assertEquals(LoginResult.AUTHENTICATED, RouterLogin.authenticate(reply("!done"), output, credentials))
        assertEquals(listOf("/login", "=name=operator", "=password=secret=a"),
            RouterCodec().readSentence(ByteArrayInputStream(output.toByteArray())))
        assertFalse(credentials.toString().contains("secret"))
        assertFalse(credentials.toString().contains("operator"))
    }

    @Test fun denialAndLegacyNeverAuthenticate() {
        val c = RouterCredentials("test", "test")
        assertEquals(LoginResult.REJECTED, RouterLogin.authenticate(reply("!trap", "=message=denied"), ByteArrayOutputStream(), c))
        assertEquals(LoginResult.LEGACY_UNSUPPORTED, RouterLogin.authenticate(reply("!done", "=ret=challenge"), ByteArrayOutputStream(), c))
        assertEquals(LoginResult.PROTOCOL_ERROR, RouterLogin.authenticate(reply("!re"), ByteArrayOutputStream(), c))
    }

    @Test fun rejectsUnexpectedDoneAttributes() {
        assertEquals(LoginResult.PROTOCOL_ERROR, RouterLogin.authenticate(reply("!done", "=unknown=x"), ByteArrayOutputStream(), RouterCredentials("a","b")))
    }
}
