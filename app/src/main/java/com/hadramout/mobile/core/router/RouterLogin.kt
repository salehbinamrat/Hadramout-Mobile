package com.hadramout.mobile.core.router

import java.io.InputStream
import java.io.OutputStream

internal enum class LoginResult { AUTHENTICATED, REJECTED, LEGACY_UNSUPPORTED, PROTOCOL_ERROR }

/** Modern RouterOS login. Only invoke after verified TLS; never fall back to plaintext. */
internal object RouterLogin {
    fun authenticate(input: InputStream, output: OutputStream, credentials: RouterCredentials): LoginResult {
        val codec = RouterCodec()
        codec.writeSentence(output, listOf("/login", "=name=${credentials.username}", "=password=${credentials.password}"))
        val words = codec.readSentence(input)
        return when {
            words.firstOrNull() == "!trap" || words.firstOrNull() == "!fatal" -> LoginResult.REJECTED
            words.firstOrNull() != "!done" -> LoginResult.PROTOCOL_ERROR
            words.size == 1 -> LoginResult.AUTHENTICATED
            words.size == 2 && words[1].startsWith("=ret=") -> LoginResult.LEGACY_UNSUPPORTED
            else -> LoginResult.PROTOCOL_ERROR
        }
    }
}
