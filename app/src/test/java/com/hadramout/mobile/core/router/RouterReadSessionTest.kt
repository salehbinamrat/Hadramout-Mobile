package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import org.junit.Assert.*
import org.junit.Test

class RouterReadSessionTest {
    private fun session(vararg replies: List<String>, maxReplies: Int = 10): RouterReadSession {
        val out = ByteArrayOutputStream()
        replies.forEach { RouterCodec().writeSentence(out, it) }
        return RouterReadSession(ByteArrayInputStream(out.toByteArray()), ByteArrayOutputStream(), maxReplies = maxReplies)
    }

    @Test fun dataAndDone() {
        val s = session(listOf("!re", "=name=a=b", "=disabled=false"), listOf("!done"))
        assertEquals(ReadResult.Success(listOf(mapOf("name" to "a=b", "disabled" to "false"))), s.read(ReadCommand.IDENTITY))
    }

    @Test fun emptyIsSuccess() {
        assertEquals(ReadResult.Success(emptyList()), session(listOf("!done")).read(ReadCommand.IDENTITY))
        assertEquals(ReadResult.Success(emptyList()), session(listOf("!empty"), listOf("!done")).read(ReadCommand.IDENTITY))
    }

    @Test fun trapIsNotSuccessAndRetiresConnection() {
        val s = session(listOf("!re", "=name=a"), listOf("!trap", "=message=denied"), listOf("!done"))
        assertEquals(ReadResult.Failure(ReadFailure.TRAP), s.read(ReadCommand.IDENTITY))
        assertEquals(ReadResult.Failure(ReadFailure.CLOSED), s.read(ReadCommand.IDENTITY))
    }

    @Test fun fatalUnknownDuplicateAndUnexpectedTag() {
        assertEquals(ReadResult.Failure(ReadFailure.FATAL), session(listOf("!fatal")).read(ReadCommand.IDENTITY))
        listOf(listOf("!other"), listOf("!re", "=name=a", "=name=b"), listOf("!done", ".tag=wrong")).forEach {
            assertEquals(ReadResult.Failure(ReadFailure.PROTOCOL), session(it).read(ReadCommand.IDENTITY))
        }
    }

    @Test fun eofAndResponseLimit() {
        assertEquals(ReadResult.Failure(ReadFailure.IO), session(listOf("!re", "=name=a")).read(ReadCommand.IDENTITY))
        assertEquals(ReadResult.Failure(ReadFailure.RESPONSE_LIMIT), session(listOf("!re", "=name=a"), listOf("!done"), maxReplies=1).read(ReadCommand.IDENTITY))
    }

    @Test fun timeoutIsTyped() {
        val input = object : InputStream() { override fun read(): Int = throw SocketTimeoutException() }
        val s = RouterReadSession(input, ByteArrayOutputStream())
        assertEquals(ReadResult.Failure(ReadFailure.TIMEOUT), s.read(ReadCommand.IDENTITY))
    }
}
