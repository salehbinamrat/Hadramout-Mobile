package com.hadramout.mobile.core.router

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

internal sealed interface ReadResult {
    data class Success(val rows: List<Map<String, String>>) : ReadResult
    data class Failure(val reason: ReadFailure) : ReadResult
}
internal enum class ReadFailure { CLOSED, TRAP, FATAL, TIMEOUT, PROTOCOL, IO, RESPONSE_LIMIT }

/** One serialized request at a time on a supplied stream pair.
 * Caller must supply an authenticated, deadline-bound transport in later phases.
 * On incomplete/error replies retire the entire stream; never retry automatically.
 */
internal class RouterReadSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val codec: RouterCodec = RouterCodec(),
    private val maxReplies: Int = 10002,
    private val maxResponseBytes: Long = 8L * 1024 * 1024
) : Closeable {
    private var closed = false

    init { require(maxReplies in 1..50002); require(maxResponseBytes in 1..(64L * 1024 * 1024)) }

    @Synchronized
    fun read(command: ReadCommand): ReadResult = exchange(command.words())

    @Synchronized
    internal fun exchange(request: List<String>): ReadResult {
        if (closed) return ReadResult.Failure(ReadFailure.CLOSED)
        val rows = ArrayList<Map<String, String>>()
        var bytes = 0L
        var empty = false
        return try {
            codec.writeSentence(output, request)
            repeat(maxReplies) {
                val words = codec.readSentence(input)
                bytes += words.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() }
                if (bytes > maxResponseBytes) return fail(ReadFailure.RESPONSE_LIMIT)
                if (words.isEmpty()) return fail(ReadFailure.PROTOCOL)
                when (words.first()) {
                    "!fatal" -> return fail(ReadFailure.FATAL)
                    "!trap" -> return fail(ReadFailure.TRAP)
                    "!empty" -> {
                        if (empty || rows.isNotEmpty() || words.size != 1) return fail(ReadFailure.PROTOCOL)
                        empty = true
                    }
                    "!done" -> {
                        if (attributes(words.drop(1)) == null) return fail(ReadFailure.PROTOCOL)
                        return ReadResult.Success(rows.toList())
                    }
                    "!re" -> {
                        if (empty) return fail(ReadFailure.PROTOCOL)
                        rows.add(attributes(words.drop(1)) ?: return fail(ReadFailure.PROTOCOL))
                    }
                    else -> return fail(ReadFailure.PROTOCOL)
                }
            }
            fail(ReadFailure.RESPONSE_LIMIT)
        } catch (_: SocketTimeoutException) {
            fail(ReadFailure.TIMEOUT)
        } catch (_: ProtocolException) {
            fail(ReadFailure.PROTOCOL)
        } catch (_: IOException) {
            fail(ReadFailure.IO)
        }
    }

    /** Narrow raw data path for /file/read. All other commands remain strict UTF-8.
     * At most one data field and one terminal reply; no arbitrary raw command.
     * Unknown reply shapes retire the session instead of returning partial bytes.
     */
    @Synchronized
    internal fun fileChunk(path: String, offset: Int, count: Int): ByteArray? {
        if (closed || !PortalDownload.validPath(path) || offset !in 0 until PortalDownload.MAX_BYTES ||
            count !in 1..PortalDownload.CHUNK_BYTES || offset + count > PortalDownload.MAX_BYTES) return null
        fun invalid(): ByteArray? { close(); return null }
        val prefix = "=data=".toByteArray(Charsets.UTF_8)
        fun data(words: List<ByteArray>): ByteArray? {
            val word=words.singleOrNull() ?: return null
            if(word.size < prefix.size || !word.copyOfRange(0,prefix.size).contentEquals(prefix)) return null
            return word.copyOfRange(prefix.size,word.size)
        }
        return try {
            codec.writeSentence(output,listOf("/file/read","=file=$path","=offset=$offset","=chunk-size=$count"))
            var payload: ByteArray? = null
            repeat(2) {
                val words=codec.readRawSentence(input)
                if(words.isEmpty()) return invalid()
                when(codec.decodeWord(words.first())) {
                    "!re" -> {
                        if(payload!=null) return invalid()
                        payload=data(words.drop(1)) ?: return invalid()
                        if(payload?.size!=count) return invalid()
                    }
                    "!done" -> {
                        if(words.size>1) {
                            if(payload!=null) return invalid()
                            payload=data(words.drop(1)) ?: return invalid()
                        }
                        val complete=payload ?: return invalid()
                        return if(complete.size==count) complete else invalid()
                    }
                    else -> return invalid()
                }
            }
            invalid()
        } catch(_: IOException) { invalid() }
    }

    private fun attributes(words: List<String>): Map<String, String>? {
        val values = linkedMapOf<String, String>()
        for (word in words) {
            if (!word.startsWith("=")) return null
            val delimiter = word.indexOf('=', 1)
            if (delimiter <= 1) return null
            val key = word.substring(1, delimiter)
            if (values.containsKey(key)) return null
            values[key] = word.substring(delimiter + 1)
        }
        return values.toMap()
    }

    private fun fail(reason: ReadFailure): ReadResult.Failure {
        close()
        return ReadResult.Failure(reason)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try { input.close() } catch (_: IOException) { /* already retired */ }
        try { output.close() } catch (_: IOException) { /* already retired */ }
    }
}
