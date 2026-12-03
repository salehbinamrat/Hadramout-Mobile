package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class PortalTextTest {
    @Test fun modernPolicyDoesNotAssumeLegacyOrPrereleaseSupport() {
        for(v in listOf("6.49.23","7.18","7.26rc1","7.26 (testing)","8.0","invalid"))
            assertEquals(4096,PortalText.limit(v))
        assertEquals(49152,PortalText.limit("7.26 (stable)"))
        assertEquals(49152,PortalText.limit("7.27.1"))
    }
    @Test fun utf8ByteLimitNotCharacterLimit() {
        val arabic="ع".repeat(24576)
        assertEquals(arabic,PortalText.decode(arabic.toByteArray(),49152))
        assertNull(PortalText.decode((arabic+"x").toByteArray(),49152))
        assertNull(PortalText.decode(arabic.toByteArray(),4096))
    }
    @Test fun malformedUtf8AndBinaryAreRejected() {
        assertNull(PortalText.decode(byteArrayOf(0xc3.toByte(),0x28),4096))
        assertNull(PortalText.decode(byteArrayOf(65,0,66),4096))
        assertNull(PortalText.decode(byteArrayOf(),4096))
        assertEquals("مرحبا\n",PortalText.decode("مرحبا\n".toByteArray(),4096))
    }
    @Test fun importReadsOnlyLimitPlusOne() {
        val input=ByteArrayInputStream(ByteArray(60000){65})
        assertNull(PortalText.readText(input,49152))
        assertEquals(60000-49153,input.available())
        assertEquals("x".repeat(4096),PortalText.readText(ByteArrayInputStream(ByteArray(4096){120}),4096))
    }
    @Test fun modernContentFitsCodecWordWithoutIncreasingProtocolBounds() {
        val original="ع".repeat(24576)
        val out=java.io.ByteArrayOutputStream()
        val words=listOf("/file/set","=.id=*1","=contents=$original")
        RouterCodec().writeSentence(out,words)
        assertEquals(words,RouterCodec().readSentence(ByteArrayInputStream(out.toByteArray())))
    }
}
