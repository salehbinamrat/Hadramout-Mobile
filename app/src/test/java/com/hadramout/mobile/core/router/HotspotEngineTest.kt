package com.hadramout.mobile.core.router

import org.junit.Assert.*
import org.junit.Test

class HotspotEngineTest {
    private val profile=ManagedProfile("*A","daily","2M/5M","1")
    private val row=mapOf(".id" to "*A","name" to "daily","rate-limit" to "2M/5M","shared-users" to "1")
    private val userRow=mapOf(".id" to "*1","name" to "alice","profile" to "daily","disabled" to "false","limit-uptime" to "1h","limit-bytes-total" to "100","server" to "all")
    private val user=ManagedUser("*1","alice","daily",false,"1h",100,"all")
    private val version=ReadResult.Success(listOf(mapOf("version" to "7.18")))
    private fun ok(vararg rows: Map<String,String>)=ReadResult.Success(rows.toList())
    private fun fixture(vararg replies: ReadResult): Pair<HotspotEngine,MutableList<List<String>>> {
        val calls=mutableListOf<List<String>>()
        val iterator=replies.iterator()
        return HotspotEngine { words -> calls.add(words); iterator.next() } to calls
    }
    @Test fun addChecksAndVerifiesWithoutPasswordReadback() {
        val (engine,calls)=fixture(version,ok(row),ok(),ok(),ok(userRow))
        assertEquals(HotspotOutcome.Verified,engine.run(HotspotAction.AddUser("alice","secret",profile,3600,100)))
        assertEquals("/ip/hotspot/user/add",calls[3][0])
        assertTrue(calls[3].contains("=password=secret"))
        assertFalse(calls[4].joinToString().contains("password"))
        assertFalse(HotspotAction.AddUser("alice","secret",profile,3600,100).toString().contains("secret"))
    }
    @Test fun duplicateBlocksWrite() {
        val (engine,calls)=fixture(version,ok(row),ok(userRow))
        assertEquals(HotspotOutcome.Stale,engine.run(HotspotAction.AddUser("alice","pw",profile,3600,100)))
        assertTrue(calls.all{it.first().endsWith("/print")})
    }
    @Test fun staleEditNeverWrites() {
        val (engine,calls)=fixture(version,ok(row),ok(userRow+("disabled" to "true")))
        assertEquals(HotspotOutcome.Stale,engine.run(HotspotAction.EditUser(user,profile,true,3600,100)))
        assertEquals(3,calls.size)
    }
    @Test fun lostReplyNeverRetries() {
        val (engine,calls)=fixture(version,ok(row),ok(userRow),ReadResult.Failure(ReadFailure.TIMEOUT))
        assertEquals(HotspotOutcome.Unknown,engine.run(HotspotAction.EditUser(user,profile,true,3600,100)))
        assertEquals(1,calls.count{it.first().endsWith("/set")})
    }
    @Test fun editVerifiesReadback() {
        val (engine,_)=fixture(version,ok(row),ok(userRow),ok(),ok(userRow+("disabled" to "true")))
        assertEquals(HotspotOutcome.Verified,engine.run(HotspotAction.EditUser(user,profile,true,3600,100)))
    }
    @Test fun disconnectChecksFullIdentityAndAbsence() {
        val session=ActiveSession("*B","alice","10.0.0.2","AA:BB:CC:DD:EE:FF","hotspot","http-chap")
        val active=mapOf(".id" to "*B","user" to session.user,"address" to session.address,"mac-address" to session.mac,"server" to session.server,"login-by" to session.login)
        val (engine,calls)=fixture(version,ok(active),ok(),ok())
        assertEquals(HotspotOutcome.Verified,engine.run(HotspotAction.Disconnect(session)))
        assertEquals(listOf("/ip/hotspot/active/remove","=.id=*B"),calls[2])
        val (stale,other)=fixture(version,ok(active+("user" to "bob")))
        assertEquals(HotspotOutcome.Stale,stale.run(HotspotAction.Disconnect(session)))
        assertEquals(2,other.size)
    }
    @Test fun sharedRateComplexRulesBlockedAndSimpleVerified() {
        val (engine,calls)=fixture(version,ok(row),ok(),ok(row+("rate-limit" to "3M/6M")))
        assertEquals(HotspotOutcome.Verified,engine.run(HotspotAction.EditRate(profile,"3M/6M")))
        assertEquals("/ip/hotspot/user/profile/set",calls[2][0])
        val (blocked,reads)=fixture(version)
        assertEquals(HotspotOutcome.Invalid,blocked.run(HotspotAction.EditRate(profile.copy(rate="2M/5M 3M/6M"),"1M")))
        assertEquals(1,reads.size)
    }
    @Test fun validatesTimeAndRate() {
        assertEquals(3600L,HotspotValidation.seconds("1h"))
        assertEquals(90061L,HotspotValidation.seconds("1d1h1m1s"))
        assertEquals(3600L,HotspotValidation.seconds("01:00:00"))
        assertNull(HotspotValidation.seconds("00:99:00"))
        assertFalse(HotspotValidation.rate("1M; /system reset"))
        assertFalse(HotspotValidation.id("*1\n"))
        assertTrue(HotspotValidation.limits(0,0))
    }
}
