package com.hadramout.mobile.core.router

import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class PrivatePortalJournalStoreTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private val directory get()=File(context.noBackupFilesDir,"portal-mutation-journal-v1")
    private fun key()=PortalDownload.sha(UUID.randomUUID().toString().toByteArray())
    @Test fun diskRoundTripAndRecreatedJournalRetainPending() {
        val key=key()
        try {
            val initial=PortalMutationJournal(PrivatePortalJournalStore(context)){123L}
            val entry=(initial.begin(key,PortalOperation.Replace) as JournalStart.Ready).entry
            val restarted=PortalMutationJournal(PrivatePortalJournalStore(context))
            assertEquals(JournalRead.Present(entry),restarted.inspect(key))
            assertEquals(JournalStart.Blocked(entry),restarted.begin(key,PortalOperation.Restore))
            assertTrue(restarted.review(key,entry.id))
            val persisted=PrivatePortalJournalStore(context).read(key)
            assertEquals(JournalRead.Present(entry.copy(state=PortalMutationState.Reviewed)),persisted)
        } finally { File(directory,key).delete() }
    }
    @Test fun malformedAndOversizedRecordsFailClosed() {
        val key=key()
        assertTrue(directory.isDirectory || directory.mkdirs())
        val file=File(directory,key)
        try {
            for(value in listOf("invalid","x".repeat(513),"1|bad|Replace|Pending|1")) {
                file.writeText(value)
                val store=PrivatePortalJournalStore(context)
                assertEquals(JournalRead.Failed,store.read(key))
                assertEquals(JournalStart.Failed,PortalMutationJournal(store).begin(key,PortalOperation.Create))
            }
        } finally { file.delete() }
    }
    @Test fun orphanedAtomicWriteDoesNotBecomeMissing() {
        val key=key()
        assertTrue(directory.isDirectory || directory.mkdirs())
        val orphan=File(directory,"$key.new")
        try {
            orphan.writeText("partial")
            val journal=PortalMutationJournal(PrivatePortalJournalStore(context))
            assertEquals(JournalRead.Failed,journal.inspect(key))
            assertEquals(JournalStart.Failed,journal.begin(key,PortalOperation.Create))
        } finally { orphan.delete() }
    }

    @Test fun binaryIntentRoundTripAndLegacyRecordCompatibility() {
        val key=key()
        try {
            val store=PrivatePortalJournalStore(context)
            val intent=PortalBinaryIntent.from(byteArrayOf(0,-1,3))
            val journal=PortalMutationJournal(store){123L}
            val entry=(journal.begin(key,PortalOperation.BinaryCreate,intent) as JournalStart.Ready).entry
            assertEquals(JournalRead.Present(entry),PrivatePortalJournalStore(context).read(key))
            assertTrue(journal.finish(key,entry,AuxiliaryOutcome.Unknown))
            assertEquals(JournalRead.Present(entry.copy(state=PortalMutationState.Uncertain)),PrivatePortalJournalStore(context).read(key))
            val legacy=entry.copy(intent=null)
            File(directory,key).writeText("1|${legacy.id}|BinaryCreate|Pending|123")
            assertEquals(JournalRead.Present(legacy),store.read(key))
            assertTrue(journal.begin(key,PortalOperation.BinaryCreate,intent) is JournalStart.Blocked)
        } finally { File(directory,key).delete() }
    }
    @Test fun malformedVersionTwoRecordFailsClosed() {
        val key=key()
        assertTrue(directory.isDirectory || directory.mkdirs())
        val file=File(directory,key)
        val id=UUID.randomUUID()
        try {
            for(record in listOf("2|$id|BinaryCreate|Pending|123|0|"+"a".repeat(64),
                "2|$id|BinaryCreate|Pending|123|3|bad",
                "2|$id|Replace|Pending|123|3|"+"a".repeat(64),
                "2|$id|BinaryCreate|Pending|123")) {
                file.writeText(record)
                assertEquals(JournalRead.Failed,PrivatePortalJournalStore(context).read(key))
            }
        } finally {file.delete()}
    }
}
