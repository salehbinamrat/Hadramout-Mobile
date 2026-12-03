package com.hadramout.mobile.core.router

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ExclusiveSftpPrototypeTest {
    private val path="portal/hadramout-logo.png"
    private val handle=byteArrayOf(1,2,3)
    private fun packet(type:Int,body:DataOutputStream.()->Unit):ByteArray {
        val content=ByteArrayOutputStream()
        DataOutputStream(content).apply { writeByte(type);body();flush() }
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(content.size());write(content.toByteArray());flush() }
        return bytes.toByteArray()
    }
    private fun version(n:Int=3)=packet(2){writeInt(n)}
    private fun opened(id:Int=1)=packet(102){writeInt(id);writeInt(handle.size);write(handle)}
    private fun status(id:Int,code:Int=0)=packet(101){writeInt(id);writeInt(code);writeInt(0);writeInt(0)}
    private fun run(reply:ByteArray,bytes:ByteArray=byteArrayOf(0,-1,3),target:String=path):Pair<ExclusiveSftpPrototype.Result,ByteArray>{
        val out=ByteArrayOutputStream()
        return ExclusiveSftpPrototype.create(ByteArrayInputStream(reply),out,target,bytes) to out.toByteArray()
    }
    private fun packets(bytes:ByteArray):List<ByteArray> {
        val input=DataInputStream(ByteArrayInputStream(bytes))
        val result=mutableListOf<ByteArray>()
        while(input.available()>0){val len=input.readInt();result.add(ByteArray(len).also{input.readFully(it)})}
        return result
    }
    @Test fun openUsesExclusiveCreateWithoutTruncateAndWritesExactBytes() {
        val bytes=byteArrayOf(0,-1,-128,61)
        val (result,wire)=run(version()+opened()+status(2)+status(3),bytes)
        assertEquals(ExclusiveSftpPrototype.Result.Acknowledged,result)
        val p=packets(wire)
        assertEquals(listOf(1,3,6,4),p.map{it[0].toInt()})
        DataInputStream(ByteArrayInputStream(p[1])).apply {
            assertEquals(3,readUnsignedByte());assertEquals(1,readInt())
            val name=ByteArray(readInt());readFully(name)
            assertEquals(path,String(name,Charsets.UTF_8))
            assertEquals(0x2a,readInt());assertEquals(0,readInt());assertEquals(0,available())
        }
        DataInputStream(ByteArrayInputStream(p[2])).apply {
            assertEquals(6,readUnsignedByte());assertEquals(2,readInt())
            val h=ByteArray(readInt());readFully(h);assertArrayEquals(handle,h)
            assertEquals(0L,readLong());val payload=ByteArray(readInt());readFully(payload)
            assertArrayEquals(bytes,payload);assertEquals(0,available())
        }
    }
    @Test fun existingOrDeniedOpenNeverWritesOrRetries() {
        val (result,wire)=run(version()+status(1,4))
        assertEquals(ExclusiveSftpPrototype.Result.Refused,result)
        assertEquals(listOf(1,3),packets(wire).map{it[0].toInt()})
    }
    @Test fun lostWriteAcknowledgmentNeverRetriesOrDeletes() {
        val (result,wire)=run(version()+opened())
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,result)
        assertEquals(listOf(1,3,6),packets(wire).map{it[0].toInt()})
    }
    @Test fun mismatchedRequestIdOrOversizedReplyIsUncertainAfterOpen() {
        val (wrong,wire)=run(version()+opened(99))
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,wrong)
        assertEquals(listOf(1,3),packets(wire).map{it[0].toInt()})
        val large=ByteArrayOutputStream().also{DataOutputStream(it).writeInt(32769)}.toByteArray()
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,run(version()+large).first)
    }
    @Test fun unsupportedProtocolAndUnsafePathsNeverOpen() {
        assertEquals(listOf(1),packets(run(version(4)).second).map{it[0].toInt()})
        for(name in listOf("portal/hadramout-run.auto.rsc","portal/login.html","portal/../hadramout-a.png","portal/hadramout-*.png","portal/hadramout-a.npk")) {
            val (r,w)=run(byteArrayOf(),target=name)
            assertEquals(ExclusiveSftpPrototype.Result.Invalid,r);assertEquals(0,w.size)
        }
        assertEquals(ExclusiveSftpPrototype.Result.Invalid,run(byteArrayOf(),ByteArray(262145)).first)
    }
    @Test fun multipleChunksUseMonotonicOffsetsAndCloseOnlyAfterAcknowledgment() {
        val payload=ByteArray(16385){it.toByte()}
        val (r,w)=run(version()+opened()+status(2)+status(3)+status(4),payload)
        assertEquals(ExclusiveSftpPrototype.Result.Acknowledged,r)
        val p=packets(w)
        assertEquals(listOf(1,3,6,6,4),p.map{it[0].toInt()})
        val chunks=p.filter{it[0].toInt()==6}.map { raw ->
            val inData=DataInputStream(ByteArrayInputStream(raw))
            inData.readByte();inData.readInt()
            val h=ByteArray(inData.readInt());inData.readFully(h)
            inData.readLong() to inData.readInt()
        }
        assertEquals(listOf(0L to 16384,16384L to 1),chunks)
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,run(version()+opened()+status(2)+status(3,4)).first)
    }

    // On the two mandatory Ubuntu CI jobs this test is never optional. Outside CI,
    // developers may provide HADRAMOUT_SFTP_SERVER; non-Linux machines can run unit fixtures.
    @Test(timeout=15000) fun realOpenSftpServerRejectsCollisionAndPreservesOriginalBytes() {
        val server=File(System.getenv("HADRAMOUT_SFTP_SERVER") ?: "/usr/lib/openssh/sftp-server")
        if(System.getenv("CI")=="true") assertTrue("OpenSSH sftp-server required in CI",server.canExecute())
        else org.junit.Assume.assumeTrue("Set HADRAMOUT_SFTP_SERVER for local lab",server.canExecute())
        val dir=Files.createTempDirectory("hadramout-sftp-lab").toFile()
        try {
            val portal=File(dir,"portal");assertTrue(portal.mkdir())
            val destination=File(portal,"hadramout-logo.png")
            val original=ByteArray(32771){(it%251).toByte()}
            fun attempt(bytes:ByteArray):ExclusiveSftpPrototype.Result {
                val process=ProcessBuilder(server.absolutePath,"-d",dir.absolutePath)
                    .redirectError(File(dir,"sftp-stderr.log")).start()
                try {
                    return ExclusiveSftpPrototype.create(process.inputStream,process.outputStream,path,bytes)
                } finally {
                    process.outputStream.close()
                    if(!process.waitFor(2,TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor(2,TimeUnit.SECONDS)}
                    process.inputStream.close()
                }
            }
            assertEquals(ExclusiveSftpPrototype.Result.Acknowledged,attempt(original))
            assertArrayEquals(original,destination.readBytes())
            assertEquals(ExclusiveSftpPrototype.Result.Refused,attempt(byteArrayOf(9,8,7)))
            assertArrayEquals(original,destination.readBytes())
        } finally { assertTrue(dir.deleteRecursively()) }
    }

    private fun data(id:Int,bytes:ByteArray)=packet(103){writeInt(id);writeInt(bytes.size);write(bytes)}
    private fun verify(reply:ByteArray,bytes:ByteArray=byteArrayOf(0,-1,3)):Pair<ExclusiveSftpPrototype.Result,ByteArray>{
        val out=ByteArrayOutputStream()
        return ExclusiveSftpPrototype.createVerified(ByteArrayInputStream(reply),out,path,bytes) to out.toByteArray()
    }
    private fun writeThenOpen()=version()+opened()+status(2)+status(3)+opened(4)
    @Test fun verifiedUploadRequiresExactReadbackEofAndClose() {
        val payload=byteArrayOf(0,-1,3)
        val (result,wire)=verify(writeThenOpen()+data(5,payload)+status(6,1)+status(7))
        assertEquals(ExclusiveSftpPrototype.Result.Verified,result)
        val p=packets(wire)
        assertEquals(listOf(1,3,6,4,3,5,5,4),p.map{it[0].toInt()})
        DataInputStream(ByteArrayInputStream(p[4])).apply {
            assertEquals(3,readUnsignedByte());assertEquals(4,readInt())
            val name=ByteArray(readInt());readFully(name)
            assertEquals(path,String(name,Charsets.UTF_8))
            assertEquals(1,readInt());assertEquals(0,readInt());assertEquals(0,available())
        }
    }
    @Test fun differingMissingAndExtraBytesAreNeverVerified() {
        for(reply in listOf(data(5,byteArrayOf(0,-1,9)),status(5,1),
            data(5,byteArrayOf(0,-1,3))+data(6,byteArrayOf(4)),
            data(5,byteArrayOf(0,-1,3))+status(6,4))) {
            val (result,wire)=verify(writeThenOpen()+reply)
            assertEquals(ExclusiveSftpPrototype.Result.Unknown,result)
            assertEquals(1,packets(wire).count{it[0].toInt()==6})
            assertTrue(packets(wire).none{it[0].toInt() in listOf(13,18)})
        }
    }
    @Test fun shortPositiveReadCanCompleteButZeroLengthIsRejected() {
        val (result,wire)=verify(writeThenOpen()+data(5,byteArrayOf(0))+data(6,byteArrayOf(-1,3))+status(7,1)+status(8))
        assertEquals(ExclusiveSftpPrototype.Result.Verified,result)
        assertEquals(3,packets(wire).count{it[0].toInt()==5})
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,verify(writeThenOpen()+data(5,byteArrayOf())).first)
    }
    @Test fun verificationRejectsMalformedWrongIdOrUnacknowledgedClose() {
        val overlong=data(5,byteArrayOf(0,-1,3,4))
        val trailing=packet(103){writeInt(5);writeInt(3);write(byteArrayOf(0,-1,3));writeByte(1)}
        for(reply in listOf(overlong,trailing,data(99,byteArrayOf(0,-1,3)),
            data(5,byteArrayOf(0,-1,3))+status(6,1),data(5,byteArrayOf(0,-1,3))+status(6,1)+status(7,4))) {
            assertEquals(ExclusiveSftpPrototype.Result.Unknown,verify(writeThenOpen()+reply).first)
        }
    }
    @Test fun verifiedUploadDoesNotRetryCollisionOrReopenAfterFailedWrite() {
        val (collision,wire)=verify(version()+status(1,4))
        assertEquals(ExclusiveSftpPrototype.Result.Refused,collision)
        assertEquals(listOf(1,3),packets(wire).map{it[0].toInt()})
        val (lost,partial)=verify(version()+opened()+status(2,4))
        assertEquals(ExclusiveSftpPrototype.Result.Unknown,lost)
        assertEquals(listOf(1,3,6),packets(partial).map{it[0].toInt()})
    }
    @Test(timeout=15000) fun realOpenSftpServerVerifiesFullBinaryReadbackAcrossChunks() {
        val server=File(System.getenv("HADRAMOUT_SFTP_SERVER") ?: "/usr/lib/openssh/sftp-server")
        if(System.getenv("CI")=="true") assertTrue("OpenSSH sftp-server required in CI",server.canExecute())
        else org.junit.Assume.assumeTrue("Set HADRAMOUT_SFTP_SERVER for local lab",server.canExecute())
        val dir=Files.createTempDirectory("hadramout-sftp-readback").toFile()
        try {
            val portal=File(dir,"portal");assertTrue(portal.mkdir())
            val original=ByteArray(65539){(it%256).toByte()}
            fun attempt(bytes:ByteArray):ExclusiveSftpPrototype.Result {
                val process=ProcessBuilder(server.absolutePath,"-d",dir.absolutePath)
                    .redirectError(File(dir,"sftp-stderr.log")).start()
                try {
                    return ExclusiveSftpPrototype.createVerified(process.inputStream,process.outputStream,path,bytes)
                } finally {
                    process.outputStream.close()
                    if(!process.waitFor(2,TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor(2,TimeUnit.SECONDS)}
                    process.inputStream.close()
                }
            }
            assertEquals(ExclusiveSftpPrototype.Result.Verified,attempt(original))
            val target=File(portal,"hadramout-logo.png")
            assertArrayEquals(original,target.readBytes())
            assertEquals(ExclusiveSftpPrototype.Result.Refused,attempt(byteArrayOf(5,6)))
            assertArrayEquals(original,target.readBytes())
        } finally { assertTrue(dir.deleteRecursively()) }
    }
}
