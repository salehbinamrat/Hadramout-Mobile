package com.hadramout.mobile.core.router

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ScopedSftpCreateLabTest {
    private val path="flash/hotspot/hadramout-logo.png"
    private val dir="flash/hotspot"
    private val bytes=byteArrayOf(0,-1,3)
    private val payload=PreparedPortalBinary.from(bytes)!!
    private val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"router.local",8729)
    private val folder=mapOf(".id" to "*1","name" to dir,"type" to "directory")
    private val file=mapOf(".id" to "*2","name" to path,"type" to "png file","size" to "3")
    private class Store:PortalJournalStore {
        var entry:PortalMutationEntry?=null
        override fun read(key:String)=entry?.let{JournalRead.Present(it)}?:JournalRead.Missing
        override fun write(key:String,entry:PortalMutationEntry):Boolean{this.entry=entry;return true}
    }
    private class Fixture(val store:Store=Store()) {
        var writes=0
        var downloads=0
        var reads=0
        var gates=0
        var present=false
        var allowed=true
        var changedBeforeWrite=false
        var changedAfterWrite=false
        var wrongBytes=false
        var failWrite=false
        val journal=PortalMutationJournal(store)
    }
    private suspend fun run(f:Fixture):AuxiliaryOutcome=ScopedSftpCreateLab.create(endpoint,path,payload,f.journal,read={command ->
        when(command) {
            ReadCommand.SYSTEM -> listOf(mapOf("version" to "7.26"))
            ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to dir))
            ReadCommand.PORTAL_FILES -> {
                f.reads++
                val d=if((f.changedBeforeWrite && f.reads>=2) || (f.changedAfterWrite && f.writes>0)) folder+(".id" to "*9") else folder
                if(f.present)listOf(d,file) else listOf(d)
            }
            else -> error("unexpected read")
        }
    },absentOnSsh={f.gates++;f.allowed},write={actual ->
        f.writes++
        assertEquals(PortalMutationState.Pending,f.store.entry?.state)
        assertEquals(payload.intent,f.store.entry?.intent)
        assertArrayEquals(bytes,actual)
        f.present=true
        if(f.failWrite)AuxiliaryOutcome.Unknown else AuxiliaryOutcome.Verified
    },download={row ->
        f.downloads++
        AuxiliaryOutcome.Downloaded(row.title,if(f.wrongBytes)byteArrayOf(0,-1,9) else bytes)
    })
    @Test fun allGatesAndIndependentReadbackRequiredForVerified()=runBlocking {
        val f=Fixture()
        assertEquals(AuxiliaryOutcome.Verified,run(f))
        assertEquals(1,f.writes);assertEquals(1,f.downloads)
        assertEquals(PortalMutationState.Verified,f.store.entry?.state)
    }
    @Test fun existingFileNeverStartsJournalOrWrites()=runBlocking {
        val f=Fixture();f.present=true
        assertEquals(AuxiliaryOutcome.Stale,run(f))
        assertNull(f.store.entry);assertEquals(0,f.writes);assertEquals(0,f.gates)
    }
    @Test fun changedCatalogOrSshGatePreventsMutation()=runBlocking {
        val changed=Fixture();changed.changedBeforeWrite=true
        assertEquals(AuxiliaryOutcome.Stale,run(changed))
        assertEquals(0,changed.writes);assertEquals(0,changed.gates)
        assertEquals(PortalMutationState.Refused,changed.store.entry?.state)
        val denied=Fixture();denied.allowed=false
        assertEquals(AuxiliaryOutcome.Stale,run(denied))
        assertEquals(0,denied.writes)
    }
    @Test fun failuresAfterWriterNeverBecomeRefusedOrVerified()=runBlocking {
        for(mode in 0..2) {
            val f=Fixture()
            when(mode){0->f.failWrite=true;1->f.changedAfterWrite=true;2->f.wrongBytes=true}
            assertEquals(AuxiliaryOutcome.Unknown,run(f))
            assertEquals(PortalMutationState.Uncertain,f.store.entry?.state)
            assertEquals(1,f.writes)
            // Direct journal guard proves an unresolved write cannot be replayed.
            assertTrue(f.journal.guardedBinary(endpoint,path,payload){error("no replay")} is AuxiliaryOutcome.JournalBlocked)
        }
    }
}
