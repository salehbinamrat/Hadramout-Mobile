package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PreparedPortalBinaryTest {
    @Test fun snapshotAndCopiesCannotChangeRecordedIntent() {
        val source=byteArrayOf(0,-1,3)
        val file=PreparedPortalBinary.from(source)!!
        val intent=file.intent
        source[0]=9
        file.copyBytes()[1]=9
        assertEquals(intent,PortalBinaryIntent.from(file.copyBytes()))
        assertArrayEquals(byteArrayOf(0,-1,3),file.copyBytes())
    }
    @Test fun boundedReaderAcceptsMaximumAndRejectsOverflowOrEmpty() {
        val size=PortalDownload.MAX_BYTES
        assertEquals(size,PreparedPortalBinary.read(ByteArrayInputStream(ByteArray(size)))!!.intent.size)
        val large=ByteArrayInputStream(ByteArray(size+10))
        assertNull(PreparedPortalBinary.read(large))
        assertEquals(9,large.available())
        assertNull(PreparedPortalBinary.read(ByteArrayInputStream(byteArrayOf())))
    }
    @Test fun readerRejectsStalledOrBrokenInput() {
        assertNull(PreparedPortalBinary.read(object:InputStream(){
            override fun read()=0
            override fun read(b:ByteArray,off:Int,len:Int)=0
        }))
        assertNull(PreparedPortalBinary.read(object:InputStream(){
            override fun read():Int=throw java.io.IOException("fixture")
        }))
    }
    @Test fun guardedWriterReceivesSameBytesAsPersistedIntent()=kotlinx.coroutines.runBlocking {
        val store=object:PortalJournalStore{
            var entry:PortalMutationEntry?=null
            override fun read(key:String):JournalRead=entry?.let{JournalRead.Present(it)}?:JournalRead.Missing
            override fun write(key:String,entry:PortalMutationEntry):Boolean {this.entry=entry;return true}
        }
        val original=byteArrayOf(1,2,3)
        val prepared=PreparedPortalBinary.from(original)!!
        original.fill(9)
        val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"router.local",8729)
        val journal=PortalMutationJournal(store)
        var handed:ByteArray?=null
        assertEquals(AuxiliaryOutcome.Verified,journal.guardedBinary(endpoint,"flash/hotspot/hadramout-logo.png",prepared){bytes ->
            handed=bytes
            assertArrayEquals(byteArrayOf(1,2,3),bytes)
            assertEquals(PortalBinaryIntent.from(bytes),store.entry?.intent)
            AuxiliaryOutcome.Verified
        })
        assertArrayEquals(ByteArray(3),handed!!)
        assertEquals(PortalMutationState.Verified,store.entry?.state)
    }
}
