package com.hadramout.mobile.core.router

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.IOException

/** Immutable bounded snapshot. The digest and transfer bytes originate from the
 * same private copy; changing the caller's array cannot change the intent. */
internal class PreparedPortalBinary private constructor(bytes:ByteArray) {
    private val data=bytes.copyOf()
    val intent=PortalBinaryIntent.from(data)
    fun copyBytes()=data.copyOf()
    override fun toString()="PreparedPortalBinary([REDACTED])"
    companion object {
        fun from(bytes:ByteArray):PreparedPortalBinary? =
            if(bytes.size in 1..PortalDownload.MAX_BYTES) PreparedPortalBinary(bytes) else null
        fun read(input:InputStream):PreparedPortalBinary? {
            val buffer=ByteArray(4096)
            val out=ByteArrayOutputStream()
            return try {
                while(out.size()<=PortalDownload.MAX_BYTES) {
                    val count=input.read(buffer,0,minOf(buffer.size,PortalDownload.MAX_BYTES+1-out.size()))
                    if(count<0) return from(out.toByteArray())
                    if(count==0) return null
                    out.write(buffer,0,count)
                }
                null
            } catch(_:IOException){null}
            finally {buffer.fill(0)}
        }
    }
}
