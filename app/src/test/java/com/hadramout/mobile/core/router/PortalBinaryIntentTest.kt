package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class PortalBinaryIntentTest {
    @Test fun comparesLengthAndDigestWithoutClaimingPrefixMatch() {
        val bytes=byteArrayOf(0,-1,3)
        val intent=PortalBinaryIntent.from(bytes)
        fun compare(data:ByteArray)=intent.compare(ByteArrayInputStream(data))
        assertEquals(PortalBinaryIntent.Comparison.Exact,compare(bytes))
        assertEquals(PortalBinaryIntent.Comparison.Different,compare(byteArrayOf(0,-1,4)))
        assertEquals(PortalBinaryIntent.Comparison.Shorter,compare(byteArrayOf(9)))
        assertEquals(PortalBinaryIntent.Comparison.Longer,compare(bytes+byteArrayOf(4)))
    }
    @Test fun boundedComparisonReadsOnlyExpectedLengthPlusOne() {
        val input=ByteArrayInputStream(ByteArray(10000))
        val intent=PortalBinaryIntent.from(ByteArray(4097))
        assertEquals(PortalBinaryIntent.Comparison.Longer,intent.compare(input))
        assertEquals(5902,input.available())
    }
    @Test fun invalidOrFailedInputsAreUnavailable() {
        val intent=PortalBinaryIntent.from(byteArrayOf(1))
        assertEquals(PortalBinaryIntent.Comparison.Unavailable,intent.copy(digest="bad").compare(ByteArrayInputStream(byteArrayOf(1))))
        assertEquals(PortalBinaryIntent.Comparison.Unavailable,intent.compare(object:InputStream(){
            override fun read():Int=throw java.io.IOException("fixture")
        }))
        assertEquals(PortalBinaryIntent.Comparison.Unavailable,intent.compare(object:InputStream(){
            override fun read()=0
            override fun read(b:ByteArray,off:Int,len:Int)=0
        }))
    }
}
