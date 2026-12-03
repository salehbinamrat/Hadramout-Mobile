package com.hadramout.mobile.core.router

import java.io.InputStream
import java.security.MessageDigest
import kotlin.io.encoding.Base64

/** Explicit independent SSH trust, with no TOFU or weak algorithm fallback. */
internal object SftpPolicy {
    fun fingerprint(key: ByteArray): String =
        "SHA256:"+Base64.encode(MessageDigest.getInstance("SHA-256").digest(key)).trimEnd('=')
    fun validPin(pin: String): Boolean =
        Regex("SHA256:[A-Za-z0-9+/]{43}").matches(pin) &&
            runCatching { Base64.encode(Base64.decode(pin.substringAfter(':')+"=")).trimEnd('=')==pin.substringAfter(':') }.getOrDefault(false)
    fun matches(pin: String,key: ByteArray): Boolean = validPin(pin) &&
        MessageDigest.isEqual(pin.toByteArray(Charsets.US_ASCII),fingerprint(key).toByteArray(Charsets.US_ASCII))
    // JSch supports glob expansion; intentionally exclude glob and escape characters.
    fun path(path: String): Boolean = PortalDownload.validPath(path) &&
        path.split('/').all { Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,127}").matches(it) }
    fun eligible(row: CatalogRow,port: Int,pin: String): Boolean =
        port in 1..65535 && validPin(pin) && PortalDownload.eligible(row) && path(row.title)
    fun exact(input: InputStream,size: Int): ByteArray? {
        if(size !in 1..PortalDownload.MAX_BYTES) return null
        val bytes=ByteArray(size)
        var offset=0
        while(offset<size) {
            val n=input.read(bytes,offset,size-offset)
            if(n<=0) return null
            offset+=n
        }
        return bytes.takeIf { input.read()==-1 }
    }
    fun verified(first: ByteArray?,second: ByteArray?,size: Int): ByteArray? =
        first?.takeIf { size in 1..PortalDownload.MAX_BYTES && it.size==size && second!=null && it.contentEquals(second) }
}
