package com.hadramout.mobile.domain

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class RouterInputTest {
    private val network = UUID.randomUUID().toString()
    @Test fun normalizesDnsAndPreservesScope() {
        val id = UUID.randomUUID().toString()
        val record = RouterInput.parse(network, id, " حضرموت ", "ROUTER.Example.", "8729")!!
        assertEquals("router.example", record.host)
        assertEquals("حضرموت", record.label)
        assertEquals(id, record.id.toString())
        assertEquals(network, record.networkId.toString())
    }
    @Test fun rejectsMalformedEndpoints() {
        listOf("http://router", "192.168.0.999", "192.168.01.1", "router/path", "a..b", " ", "127.1", "::1").forEach {
            assertNull(RouterInput.parse(network, null, "r", it, "8729"))
        }
        listOf("0", "65536", "-1", "x").forEach { assertNull(RouterInput.parse(network, null, "r", "192.168.1.1", it)) }
    }
    @Test fun acceptsValidIpv4AndRejectsInvalidOwner() {
        assertNotNull(RouterInput.parse(network, null, "r", "192.168.1.1", "8729"))
        assertNull(RouterInput.parse("bad", null, "r", "router.example", "8729"))
    }
}
