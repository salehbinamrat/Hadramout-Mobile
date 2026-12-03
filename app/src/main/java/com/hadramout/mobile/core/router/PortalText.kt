package com.hadramout.mobile.core.router

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Conservative version policy: only stable numeric 7.26+ versions are candidates
 * for larger contents operations. A version is not proof of device support.
 * No protocol limits are increased; 48 KiB plus the attribute fits a 64 KiB word.
 */
internal object PortalText {
    const val LEGACY_LIMIT = 4096
    const val MODERN_LIMIT = 48 * 1024
    const val ENVELOPE_OVERHEAD = 29
    fun limit(version: String): Int {
        val match = Regex("""^7\.(\d+)(?:\.\d+)?(?:\s+\((?:stable|long-term)\))?$""").matchEntire(version.trim())
        val minor = match?.groupValues?.get(1)?.toIntOrNull()
        return if (minor != null && minor >= 26) MODERN_LIMIT else LEGACY_LIMIT
    }

    fun decode(bytes: ByteArray, maxBytes: Int): String? {
        if (maxBytes !in 1..MODERN_LIMIT || bytes.size !in 1..maxBytes) return null
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                .takeIf { AuxiliaryValidation.text(it,maxBytes) }
        } catch (_: java.nio.charset.CharacterCodingException) { null }
    }

    /** Reads at most limit+1 bytes, never trusts a provider's length metadata.
     * The caller owns the stream and runs this operation off the UI thread.
     */
    fun readText(input: InputStream, maxBytes: Int): String? {
        if (maxBytes !in 1..MODERN_LIMIT) return null
        val output=ByteArrayOutputStream()
        val buffer=ByteArray(4096)
        while (output.size() <= maxBytes) {
            val count=input.read(buffer,0,minOf(buffer.size,maxBytes+1-output.size()))
            if(count<0) break
            if(count==0) return null
            output.write(buffer,0,count)
        }
        return decode(output.toByteArray(),maxBytes)
    }
}
