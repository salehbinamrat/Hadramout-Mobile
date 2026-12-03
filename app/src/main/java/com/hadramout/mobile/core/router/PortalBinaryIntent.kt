package com.hadramout.mobile.core.router

import java.io.InputStream
import java.io.IOException
import java.security.MessageDigest

/** Only expected length and digest; never persists file contents.
 * Match is evidence for manual reconciliation, not proof of a successful write.
 */
internal data class PortalBinaryIntent(val size:Int,val digest:String) {
    fun valid()=size in 1..PortalDownload.MAX_BYTES && Regex("[0-9a-f]{64}").matches(digest)
    enum class Comparison { Exact, Shorter, Longer, Different, Unavailable }
    fun compare(input:InputStream):Comparison {
        if(!valid()) return Comparison.Unavailable
        val hash=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(4096)
        var remaining=size
        try {
            while(remaining>0) {
                val n=input.read(buffer,0,minOf(buffer.size,remaining))
                if(n<0) return Comparison.Shorter
                if(n==0) return Comparison.Unavailable
                hash.update(buffer,0,n)
                remaining-=n
            }
            if(input.read()!=-1) return Comparison.Longer
            val actual=hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            return if(actual==digest) Comparison.Exact else Comparison.Different
        } catch(_:IOException){return Comparison.Unavailable}
        finally {buffer.fill(0)}
    }
    companion object {
        fun from(bytes:ByteArray)=PortalBinaryIntent(bytes.size,PortalDownload.sha(bytes))
    }
}
