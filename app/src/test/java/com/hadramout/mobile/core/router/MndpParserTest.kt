package com.hadramout.mobile.core.router

import org.junit.Assert.*
import org.junit.Test

class MndpParserTest {
    private fun tlv(type: Int, text: String): ByteArray {
        val b = text.toByteArray(Charsets.UTF_8)
        return byteArrayOf(0, type.toByte(), 0, b.size.toByte()) + b
    }
    @Test fun parsesCandidateAndRejectsUnknownPlatform() {
        val header = ByteArray(4)
        val valid = header + tlv(5, "حضرموت") + tlv(8, "MikroTik")
        assertEquals("حضرموت", MndpParser.identity(valid, valid.size))
        val unknown = header + tlv(5, "router") + tlv(8, "other")
        assertNull(MndpParser.identity(unknown, unknown.size))
    }
    @Test fun rejectsTruncatedTlvAndOversize() {
        val broken = ByteArray(4) + byteArrayOf(0, 5, 0, 80, 65)
        assertNull(MndpParser.identity(broken, broken.size))
        assertNull(MndpParser.identity(ByteArray(1501), 1501))
    }
    @Test fun subnetBoundaries() {
        assertTrue(sameSubnet(byteArrayOf(10, 0, 0, 1), byteArrayOf(10, 0, 0, 99), 24))
        assertFalse(sameSubnet(byteArrayOf(10, 0, 0, 1), byteArrayOf(10, 0, 1, 1), 24))
        assertFalse(sameSubnet(byteArrayOf(10, 0, 0, 1), byteArrayOf(10, 0, 1, 1), 0))
    }
}
