package com.hadramout.mobile.domain

import org.junit.Assert.*
import org.junit.Test

class MonitorParserTest {
    @Test fun missingAndInvalidNeverBecomeZero() {
        assertNull(MonitorParser.number("-1"))
        assertNull(MonitorParser.number("99999999999999999999999"))
        assertEquals(0L, MonitorParser.number("0"))
        assertNull(MonitorParser.usage("20", "10"))
        assertNull(MonitorParser.usage("0", "0"))
        assertEquals(80L, MonitorParser.usage("20","100")!!.used)
        assertNull(MonitorParser.resources(mapOf("cpu-load" to "10")))
        assertNull(MonitorParser.resources(mapOf("version" to "7.18", "cpu-load" to "101"))!!.cpu)
    }
    @Test fun bothHealthShapes() {
        assertEquals(listOf(Temperature("cpu-temperature", 42.0)), MonitorParser.temperatures(listOf(mapOf("cpu-temperature" to "42"))))
        assertEquals(listOf(Temperature("cpu", 50.5)), MonitorParser.temperatures(listOf(mapOf("name" to "cpu", "type" to "C", "value" to "50.5"))))
        assertTrue(MonitorParser.temperatures(listOf(mapOf("name" to "v", "type" to "V", "value" to "24"))).isEmpty())
    }
    @Test fun rateRejectsResetAndInvalidInterval() {
        val a = PortCounter("a","ether1",true,100,200)
        val b = a.copy(rx=1100,tx=2200)
        assertEquals(PortRate(8000.0,16000.0), MonitorParser.rate(a,b,1000))
        assertEquals(PortRate(null,16000.0), MonitorParser.rate(a,b.copy(rx=50),1000))
        assertEquals(PortRate(null,null), MonitorParser.rate(a,b,10))
        assertEquals(PortRate(null,null), MonitorParser.rate(a,b.copy(id="b"),1000))
    }
    @Test fun listsRejectMalformedAndDuplicateIdentifiers() {
        val row = mapOf(".id" to "*1","name" to "a","disabled" to "false")
        assertNull(MonitorParser.users(listOf(row,row)))
        assertNull(MonitorParser.ports(listOf(mapOf("name" to "eth"))))
        assertEquals(emptyList<HotspotUser>(), MonitorParser.users(emptyList()))
        assertEquals(false, MonitorParser.users(listOf(row))!!.single().disabled)
    }
    @Test fun hotspotSearchSortAndArabic() {
        val a = HotspotUser("1","Z","يومي",false,null,null,null)
        val b = a.copy(id="2",name="a",profile="شهري")
        assertEquals(listOf(b,a), MonitorParser.filtered(listOf(a,b),"",false))
        assertEquals(listOf(a), MonitorParser.filtered(listOf(a,b),"يومي",true))
        assertEquals(listOf(a,b), MonitorParser.filtered(listOf(a,b),"",true))
    }
}
