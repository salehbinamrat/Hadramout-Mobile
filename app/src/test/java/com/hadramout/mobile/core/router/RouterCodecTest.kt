package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import org.junit.Assert.*
import org.junit.Test

class RouterCodecTest {
    @Test fun lengthBoundaries() {
        val vectors = listOf(
            0 to listOf(0), 127 to listOf(127), 128 to listOf(0x80, 0x80),
            16383 to listOf(0xBF, 0xFF), 16384 to listOf(0xC0, 0x40, 0),
            2097151 to listOf(0xDF, 0xFF, 0xFF), 2097152 to listOf(0xE0, 0x20, 0, 0),
            268435455 to listOf(0xEF, 0xFF, 0xFF, 0xFF),
            268435456 to listOf(0xF0, 0x10, 0, 0, 0),
            Int.MAX_VALUE to listOf(0xF0, 0x7F, 0xFF, 0xFF, 0xFF)
        )
        vectors.forEach { (length, expected) ->
            val out = ByteArrayOutputStream()
            RouterCodec.writeLength(out, length)
            assertArrayEquals(expected.map { it.toByte() }.toByteArray(), out.toByteArray())
            assertEquals(length.toLong(), RouterCodec.readLength(ByteArrayInputStream(out.toByteArray())))
        }
        assertEquals(4294967295L, RouterCodec.readLength(ByteArrayInputStream(byteArrayOf(0xF0.toByte(), -1, -1, -1, -1))))
    }

    @Test fun unicodeAndEqualsRoundTrip() {
        val codec = RouterCodec()
        val out = ByteArrayOutputStream()
        val words = listOf("!re", "=name=حضرموت=نت")
        codec.writeSentence(out, words)
        assertEquals(words, codec.readSentence(ByteArrayInputStream(out.toByteArray())))
    }

    @Test fun oversizedAndReservedPrefixRejected() {
        val codec = RouterCodec(16, 32, 4)
        assertThrows(ProtocolException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(17))) }
        assertThrows(ProtocolException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(0xF8.toByte()))) }
        assertThrows(ProtocolException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(0xF0.toByte(), -1,-1,-1,-1))) }
    }

    @Test fun malformedAndTruncatedRejected() {
        val codec = RouterCodec()
        assertThrows(EOFException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(4, 65))) }
        assertThrows(EOFException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(0x80.toByte()))) }
        assertThrows(ProtocolException::class.java) { codec.readSentence(ByteArrayInputStream(byteArrayOf(1, 0xFF.toByte(), 0))) }
    }

    @Test fun invalidOutgoingDoesNotWritePartialSentence() {
        val codec = RouterCodec(16, 32, 4)
        val out = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) { codec.writeSentence(out, listOf("valid", "")) }
        assertEquals(0, out.size())
    }
}
