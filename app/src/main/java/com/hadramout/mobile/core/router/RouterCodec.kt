package com.hadramout.mobile.core.router

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal class ProtocolException : IOException("Invalid or oversized RouterOS response")

/** Bounded RouterOS binary word framing. No socket or credential handling. */
internal class RouterCodec(
    private val maxWordBytes: Int = 65536,
    private val maxSentenceBytes: Int = 262144,
    private val maxWords: Int = 256
) {
    init {
        require(maxWordBytes in 1..1048576)
        require(maxSentenceBytes in maxWordBytes..4194304)
        require(maxWords in 1..4096)
    }

    fun writeSentence(output: OutputStream, words: List<String>) {
        require(words.isNotEmpty() && words.size <= maxWords)
        val encoded = words.map { it.toByteArray(Charsets.UTF_8) }
        require(encoded.all { it.isNotEmpty() && it.size <= maxWordBytes })
        require(encoded.sumOf { it.size.toLong() } <= maxSentenceBytes)
        encoded.forEach {
            writeLength(output, it.size)
            output.write(it)
        }
        output.write(0)
        output.flush()
    }

    fun readSentence(input: InputStream): List<String> = readRawSentence(input).map(::decodeWord)

    internal fun decodeWord(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw ProtocolException()
    }

    internal fun readRawSentence(input: InputStream): List<ByteArray> {
        val data = DataInputStream(input)
        val words = ArrayList<ByteArray>()
        var total = 0L
        while (true) {
            val length = readLength(data)
            if (length == 0L) return words
            if (length > maxWordBytes || words.size >= maxWords ||
                total + length > maxSentenceBytes) throw ProtocolException()
            total += length
            val bytes = ByteArray(length.toInt())
            data.readFully(bytes)
            words.add(bytes)
        }
    }

    companion object {
        internal fun writeLength(out: OutputStream, length: Int) {
            require(length >= 0)
            val n = length.toLong()
            when {
                n < 0x80 -> out.write(length)
                n < 0x4000 -> { out.write((length ushr 8) or 0x80); out.write(length) }
                n < 0x200000 -> {
                    out.write((length ushr 16) or 0xC0); out.write(length ushr 8); out.write(length)
                }
                n < 0x10000000 -> {
                    out.write((length ushr 24) or 0xE0); out.write(length ushr 16)
                    out.write(length ushr 8); out.write(length)
                }
                else -> {
                    out.write(0xF0); out.write(length ushr 24); out.write(length ushr 16)
                    out.write(length ushr 8); out.write(length)
                }
            }
        }

        internal fun readLength(input: InputStream): Long {
            fun next(): Long {
                val byte = input.read()
                if (byte < 0) throw EOFException()
                return byte.toLong()
            }
            val first = next()
            return when {
                first < 0x80 -> first
                first < 0xC0 -> ((first and 0x3F) shl 8) or next()
                first < 0xE0 -> ((first and 0x1F) shl 16) or (next() shl 8) or next()
                first < 0xF0 -> ((first and 0x0F) shl 24) or (next() shl 16) or (next() shl 8) or next()
                first == 0xF0L -> (next() shl 24) or (next() shl 16) or (next() shl 8) or next()
                else -> throw ProtocolException()
            }
        }
    }
}
