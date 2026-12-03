package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class PortalDownloadTest {
    private val size=PortalDownload.CHUNK_BYTES+3
    private val path="flash/hotspot/image.png"
    private val row=CatalogRow("*1",path,mapOf("size" to size.toString(),"type" to "png file"))
    private val bytes=ByteArray(size){(it%256).toByte()}
    private fun query(command: ReadCommand): List<Map<String,String>>? = when(command) {
        ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to "flash/hotspot"))
        ReadCommand.PORTAL_FILES -> listOf(row.fields+mapOf(".id" to row.id,"name" to path))
        else -> null
    }
    @Test fun verifiesBinaryBytesAcrossTwoCompletePasses() {
        val offsets=mutableListOf<Int>()
        val result=PortalDownload.read(row,"7.26 (stable)",::query){p,o,n->
            assertEquals(path,p);offsets.add(o);bytes.copyOfRange(o,o+n)
        } as AuxiliaryOutcome.Downloaded
        assertEquals(listOf(0,PortalDownload.CHUNK_BYTES,0,PortalDownload.CHUNK_BYTES),offsets)
        val output=ByteArrayOutputStream();result.write(output)
        assertArrayEquals(bytes,output.toByteArray())
        assertTrue(result.matches(ByteArrayInputStream(bytes)))
        assertFalse(result.matches(ByteArrayInputStream(bytes+byteArrayOf(0))))
    }
    @Test fun mismatchingSecondPassOrTruncatedChunkNeverExports() {
        var calls=0
        val changed=PortalDownload.read(row,"7.26",::query){_,o,n->
            bytes.copyOfRange(o,o+n).also{if(++calls==3)it[0]=99}
        }
        assertEquals(AuxiliaryOutcome.Stale,changed)
        assertEquals(AuxiliaryOutcome.Unavailable,PortalDownload.read(row,"7.26",::query){_,_,_->byteArrayOf(0)})
    }
    @Test fun rejectsOutOfScopeLegacyAndOversizeBeforeReadingChunks() {
        fun noChunk(p:String,o:Int,n:Int): ByteArray?=error("must not read")
        assertEquals(AuxiliaryOutcome.Invalid,PortalDownload.read(row,"6.49.23",::query,::noChunk))
        assertEquals(AuxiliaryOutcome.Invalid,PortalDownload.read(row.copy(fields=row.fields+("size" to "262145")),"7.26",::query,::noChunk))
        assertEquals(AuxiliaryOutcome.Unavailable,PortalDownload.read(row.copy(title="other/image.png"),"7.26",::query,::noChunk))
        assertFalse(PortalDownload.validPath("flash/hotspot/../secret.png"))
        assertFalse(PortalDownload.validPath("flash/hotspot/config.backup"))
    }
    @Test fun metadataChangeBlocksExport() {
        var reads=0
        val result=PortalDownload.read(row,"7.26",{command->
            if(command==ReadCommand.PORTAL_FILES && ++reads==2) listOf(row.fields+mapOf(".id" to "*2","name" to path))
            else query(command)
        }){_,o,n->bytes.copyOfRange(o,o+n)}
        assertEquals(AuxiliaryOutcome.Stale,result)
    }
    private fun sentence(vararg words:ByteArray):ByteArray {
        val out=ByteArrayOutputStream()
        words.forEach { RouterCodec.writeLength(out,it.size);out.write(it) }
        out.write(0)
        return out.toByteArray()
    }
    @Test fun binaryChunkDoesNotDecodePayloadAsUtf8() {
        val raw=byteArrayOf(0,-1,-128,61)
        val reply=sentence("!re".toByteArray(),"=data=".toByteArray()+raw)+sentence("!done".toByteArray())
        val out=ByteArrayOutputStream()
        val session=RouterReadSession(ByteArrayInputStream(reply),out)
        assertArrayEquals(raw,session.fileChunk(path,0,4))
        assertEquals(listOf("/file/read","=file=$path","=offset=0","=chunk-size=4"),RouterCodec().readSentence(ByteArrayInputStream(out.toByteArray())))
    }
    @Test fun malformedOrIncompleteChunkRetiresSession() {
        val reply=sentence("!re".toByteArray(),"=data=x".toByteArray())+sentence("!done".toByteArray())
        val out=ByteArrayOutputStream()
        val session=RouterReadSession(ByteArrayInputStream(reply),out)
        assertNull(session.fileChunk(path,0,2))
        assertEquals(ReadResult.Failure(ReadFailure.CLOSED),session.read(ReadCommand.SYSTEM))
        val malformed=sentence("!done".toByteArray(),"=unexpected=x".toByteArray())
        assertNull(RouterReadSession(ByteArrayInputStream(malformed),ByteArrayOutputStream()).fileChunk(path,0,1))
    }

    @Test fun comparisonDistinguishesExactMatchingPrefixesAndDifferentBytes() {
        val expected=byteArrayOf(0,-1,3)
        fun compare(local:ByteArray)=PortalDownload.compare(ByteArrayInputStream(local),expected)
        assertEquals(PortalDownload.Comparison.Exact,compare(expected))
        assertEquals(PortalDownload.Comparison.LocalShorter,compare(byteArrayOf(0,-1)))
        assertEquals(PortalDownload.Comparison.LocalLonger,compare(expected+byteArrayOf(4)))
        assertEquals(PortalDownload.Comparison.Different,compare(byteArrayOf(1)))
        assertEquals(PortalDownload.Comparison.Different,compare(byteArrayOf(1,-1,3,4)))
        assertEquals(PortalDownload.Comparison.Different,compare(byteArrayOf(0,-1,4)))
    }
    @Test fun comparisonNeverReadsBeyondExpectedLengthPlusOne() {
        val source=ByteArrayInputStream(ByteArray(20000){5})
        val expected=ByteArray(5000){5}
        assertEquals(PortalDownload.Comparison.LocalLonger,PortalDownload.compare(source,expected))
        assertEquals(14999,source.available())
    }
    @Test fun comparisonRejectsNonProgressAndIoFailure() {
        val stalled=object:java.io.InputStream(){
            override fun read()=0
            override fun read(b:ByteArray,off:Int,len:Int)=0
        }
        val failed=object:java.io.InputStream(){
            override fun read():Int=throw java.io.IOException("fixture")
        }
        assertEquals(PortalDownload.Comparison.Unavailable,PortalDownload.compare(stalled,byteArrayOf(1)))
        assertEquals(PortalDownload.Comparison.Unavailable,PortalDownload.compare(failed,byteArrayOf(1)))
        assertEquals(PortalDownload.Comparison.Unavailable,PortalDownload.compare(ByteArrayInputStream(byteArrayOf()),byteArrayOf()))
    }
    @Test fun downloadedSnapshotIsIndependentOfCallerBuffer() {
        val original=byteArrayOf(1,2,3)
        val downloaded=AuxiliaryOutcome.Downloaded(path,original)
        original[0]=9
        assertEquals(PortalDownload.Comparison.Exact,downloaded.compare(ByteArrayInputStream(byteArrayOf(1,2,3))))
        assertEquals(PortalDownload.Comparison.Different,downloaded.compare(ByteArrayInputStream(original)))
    }
}
