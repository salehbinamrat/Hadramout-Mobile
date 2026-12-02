package com.hadramout.mobile.core.router

import java.util.UUID

/** Stable ownership and endpoint identity, never a URL or an arbitrary command. */
internal data class RouterEndpoint(val networkId: UUID, val routerId: UUID, val host: String, val port: Int = 8729) {
    init {
        require(host.length in 1..253 && host.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in ".:-" })
        require(host.any { it.isLetterOrDigit() })
        require(port in 1..65535)
    }

    fun binding(): String = "$networkId/$routerId/$host/$port"
    fun storageKey(): String = "$networkId/$routerId"
}

/** No generated toString, equals or copy containing secrets. */
internal class RouterCredentials(val username: String, val password: String) {
    init {
        require(username.isNotBlank() && username.length <= 256 && username.none { it.isISOControl() })
        require(password.length <= 1024 && password.none { it == '\u0000' })
    }
    override fun toString(): String = "RouterCredentials([REDACTED])"
}
