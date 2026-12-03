package com.hadramout.mobile.core.router

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PortalBinaryReconciliationTest {
    private val path="flash/hotspot/hadramout-logo.png"
    private val dir=path.substringBeforeLast('/')
    private val bytes=byteArrayOf(1,2,3)
    private val entry=PortalMutationEntry(UUID.randomUUID().toString(),PortalOperation.BinaryCreate,PortalMutationState.Uncertain,1L,PortalBinaryIntent.from(bytes))
    private fun rows(command:ReadCommand,size:Int=3):List<Map<String,String>>?=when(command) {
        ReadCommand.SYSTEM -> listOf(mapOf("version" to "7.26"))
        ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to dir))
        ReadCommand.PORTAL_FILES -> listOf(mapOf(".id" to "*1","name" to dir,"type" to "directory"),
            mapOf(".id" to "*2","name" to path,"type" to "png file","size" to size.toString()))
        else -> error("unexpected command")
    }
    @Test fun classifiesOnlyVerifiedSnapshotsAgainstExpectedSizeAndHash()=runBlocking {
        for((data,comparison) in listOf(bytes to PortalBinaryIntent.Comparison.Exact,
            byteArrayOf(9,2,3) to PortalBinaryIntent.Comparison.Different,
            byteArrayOf(9) to PortalBinaryIntent.Comparison.Shorter,
            byteArrayOf(1,2,3,4) to PortalBinaryIntent.Comparison.Longer)) {
            val result=PortalBinaryReconciliation.inspect(path,entry,{rows(it,data.size)},
                {AuxiliaryOutcome.Downloaded(it.title,data)},{true})
            assertEquals(AuxiliaryOutcome.BinaryReconciled(path,entry,PortalBinaryIntent.from(data),comparison),result)
        }
    }
    @Test fun requiresUnresolvedBinaryRecordWithValidIntent()=runBlocking {
        for(invalid in listOf(entry.copy(intent=null),entry.copy(state=PortalMutationState.Verified),
            entry.copy(operation=PortalOperation.Replace),entry.copy(intent=entry.intent!!.copy(size=0)))) {
            assertEquals(AuxiliaryOutcome.Invalid,PortalBinaryReconciliation.inspect(path,invalid,{error("no read")},{error("no download")},{true}))
        }
    }
    @Test fun absentOutOfScopeAndAmbiguousRowsDoNotStartSftp()=runBlocking {
        for(entries in listOf(emptyList(),rows(ReadCommand.PORTAL_FILES)!!+mapOf(".id" to "*3","name" to path.uppercase()),
            rows(ReadCommand.PORTAL_FILES,0)!!,rows(ReadCommand.PORTAL_FILES,262145)!!)) {
            assertEquals(AuxiliaryOutcome.Unavailable,PortalBinaryReconciliation.inspect(path,entry,
                {if(it==ReadCommand.PORTAL_FILES)entries else rows(it)},{error("no download")},{true}))
        }
        assertEquals(AuxiliaryOutcome.Unavailable,PortalBinaryReconciliation.inspect(path,entry,
            {if(it==ReadCommand.PORTAL_PROFILES) emptyList() else rows(it)},{error("no download")},{true}))
    }
    @Test fun catalogOrJournalChangeDuringReadInvalidatesEvidence()=runBlocking {
        var catalogs=0
        assertEquals(AuxiliaryOutcome.Stale,PortalBinaryReconciliation.inspect(path,entry,
            {if(it==ReadCommand.PORTAL_FILES)rows(it,if(++catalogs==1)3 else 2) else rows(it)},
            {AuxiliaryOutcome.Downloaded(path,bytes)},{true}))
        var checks=0
        assertEquals(AuxiliaryOutcome.Stale,PortalBinaryReconciliation.inspect(path,entry,{rows(it)},
            {AuxiliaryOutcome.Downloaded(path,bytes)},{++checks==1}))
    }
    @Test fun rejectsDownloadFailureWrongPathOrSize()=runBlocking {
        for((outcome,expected) in listOf(
            AuxiliaryOutcome.Unavailable to AuxiliaryOutcome.Unavailable,
            AuxiliaryOutcome.Stale to AuxiliaryOutcome.Stale,
            AuxiliaryOutcome.Downloaded("other/hadramout-logo.png",bytes) to AuxiliaryOutcome.Stale,
            AuxiliaryOutcome.Downloaded(path,byteArrayOf(1)) to AuxiliaryOutcome.Stale)) {
            assertEquals(expected,PortalBinaryReconciliation.inspect(path,entry,{rows(it)},{outcome},{true}))
        }
    }
}
