package com.hadramout.mobile.core.router

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PortalMutationJournalTest {
    private class Memory:PortalJournalStore {
        val entries=mutableMapOf<String,PortalMutationEntry>()
        var readFails=false
        var writeFails=false
        override fun read(key:String):JournalRead=if(readFails) JournalRead.Failed else entries[key]?.let{JournalRead.Present(it)}?:JournalRead.Missing
        override fun write(key:String,entry:PortalMutationEntry):Boolean {
            if(writeFails)return false
            entries[key]=entry;return true
        }
    }
    private val key="key"
    @Test fun pendingSurvivesReconstructionAndBlocksSecondMutation() {
        val store=Memory()
        val first=PortalMutationJournal(store){1L}
        val entry=(first.begin(key,PortalOperation.Create) as JournalStart.Ready).entry
        val restarted=PortalMutationJournal(store)
        assertEquals(JournalStart.Blocked(entry),restarted.begin(key,PortalOperation.Replace))
        assertEquals(JournalRead.Present(entry),restarted.inspect(key))
    }
    @Test fun uncertainCannotRetryUntilExactManualReview() {
        val journal=PortalMutationJournal(Memory()){1L}
        val entry=(journal.begin(key,PortalOperation.Remove) as JournalStart.Ready).entry
        assertTrue(journal.finish(key,entry,AuxiliaryOutcome.Unknown))
        assertEquals(JournalStart.Blocked(entry.copy(state=PortalMutationState.Uncertain)),journal.begin(key,PortalOperation.Create))
        assertFalse(journal.review(key,UUID.randomUUID().toString()))
        assertTrue(journal.review(key,entry.id))
        assertEquals(JournalRead.Present(entry.copy(state=PortalMutationState.Reviewed)),journal.inspect(key))
        assertTrue(journal.begin(key,PortalOperation.Create) is JournalStart.Ready)
    }
    @Test fun verifiedOrKnownRefusalAllowsNewExplicitOperation() {
        val journal=PortalMutationJournal(Memory()){1L}
        val first=(journal.begin(key,PortalOperation.Replace) as JournalStart.Ready).entry
        assertTrue(journal.finish(key,first,AuxiliaryOutcome.FileVerified("backup")))
        assertEquals(JournalRead.Present(first.copy(state=PortalMutationState.Verified)),journal.inspect(key))
        val next=(journal.begin(key,PortalOperation.Restore) as JournalStart.Ready).entry
        assertFalse(journal.finish(key,first,AuxiliaryOutcome.Verified))
        assertTrue(journal.finish(key,next,AuxiliaryOutcome.BackupFailed))
        assertEquals(JournalRead.Present(next.copy(state=PortalMutationState.Refused)),journal.inspect(key))
    }
    @Test fun storageErrorsFailClosedAndPendingRemainsOnFailedCompletion() {
        val store=Memory()
        val journal=PortalMutationJournal(store){1L}
        store.readFails=true
        assertEquals(JournalStart.Failed,journal.begin(key,PortalOperation.Create))
        store.readFails=false;store.writeFails=true
        assertEquals(JournalStart.Failed,journal.begin(key,PortalOperation.Create))
        store.writeFails=false
        val entry=(journal.begin(key,PortalOperation.Create) as JournalStart.Ready).entry
        store.writeFails=true
        assertFalse(journal.finish(key,entry,AuxiliaryOutcome.Verified))
        assertEquals(JournalStart.Blocked(entry),journal.begin(key,PortalOperation.Replace))
    }
    @Test fun keyScopesEndpointAndPathAndNormalizesCase() {
        val e=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"router.local",8729)
        val path="flash/hotspot/login.html"
        val k=PortalMutationJournal.key(e,path)
        assertEquals(64,k.length)
        assertEquals(k,PortalMutationJournal.key(e,path.uppercase()))
        assertNotEquals(k,PortalMutationJournal.key(e.copy(port=8730),path))
        assertNotEquals(k,PortalMutationJournal.key(e.copy(routerId=UUID.randomUUID()),path))
        assertNotEquals(k,PortalMutationJournal.key(e,"flash/hotspot/status.html"))
        assertFalse(PortalMutationJournal.pathValid("flash/hotspot/../login.html"))
    }
    @Test fun onlyPortalMutationsRequireJournal() {
        val row=CatalogRow("*1","flash/hotspot/login.html",emptyMap())
        assertEquals(row.title to PortalOperation.Replace,AuxiliaryAction.Replace(row,"new","digest").portalMutation())
        assertEquals(row.title to PortalOperation.Remove,AuxiliaryAction.RemoveFile(row,"digest").portalMutation())
        assertNull(AuxiliaryAction.Download(row).portalMutation())
        assertNull(AuxiliaryAction.Backup(row).portalMutation())
    }
}
