package com.hadramout.mobile.core.router

import com.jcraft.jsch.ChannelSubsystem
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** End-to-end protocol over real loopback SSH, ephemeral keys only. */
class AuthenticatedSftpLabTest {
    private data class Lab(val directory: File,val port: Int,val user: String,val pin: String)
    private fun lab(): Lab {
        val dir=System.getenv("HADRAMOUT_SSH_LAB_DIR")
        val port=System.getenv("HADRAMOUT_SSH_LAB_PORT")?.toIntOrNull()
        val user=System.getenv("HADRAMOUT_SSH_LAB_USER")
        if(System.getenv("CI")=="true") {
            assertNotNull("Authenticated SSH lab required",dir)
            assertNotNull("Authenticated SSH lab port required",port)
            assertNotNull("Authenticated SSH lab user required",user)
        } else org.junit.Assume.assumeTrue("Set up isolated SSH lab first",dir!=null && port!=null && user!=null)
        val base=File(requireNotNull(dir))
        return Lab(base,requireNotNull(port),requireNotNull(user),File(base,"host.pin").readText().trim())
    }
    private fun connect(lab:Lab,pin:String):com.jcraft.jsch.Session {
        val ssh=JSch()
        ssh.addIdentity(File(lab.directory,"client").absolutePath)
        val session=PinnedSshPolicy.session(ssh,lab.user,"127.0.0.1",lab.port,pin,"publickey")
        try {
            session.connect(5000)
            session.timeout=5000
            return session
        } catch(e:Exception){session.disconnect();throw e}
    }
    @Test(timeout=30000) fun authenticatedSubsystemCreatesVerifiesAndRefusesCollision() {
        val lab=lab()
        val suffix=UUID.randomUUID().toString().replace("-","")
        val path="portal/hadramout-$suffix.png"
        val original=ByteArray(65539){(it%256).toByte()}
        val file=File(lab.directory,path)
        val session=connect(lab,lab.pin)
        try {
            fun attempt(bytes:ByteArray):ExclusiveSftpPrototype.Result {
                val channel=session.openChannel("subsystem") as ChannelSubsystem
                try {
                    channel.setSubsystem("sftp")
                    channel.setWantReply(true)
                    val input=channel.inputStream
                    val output=channel.outputStream
                    channel.connect(5000)
                    return ExclusiveSftpPrototype.createVerified(input,output,path,bytes)
                } finally { channel.disconnect() }
            }
            assertEquals(ExclusiveSftpPrototype.Result.Verified,attempt(original))
            assertArrayEquals(original,file.readBytes())
            assertEquals(ExclusiveSftpPrototype.Result.Refused,attempt(byteArrayOf(9,8,7)))
            assertArrayEquals(original,file.readBytes())
        } finally {
            session.disconnect()
            if(file.exists()) assertTrue(file.delete())
        }
    }
    @Test(timeout=15000) fun incorrectHostFingerprintRejectsAuthenticatedConnection() {
        val lab=lab()
        val wrong=SftpPolicy.fingerprint(byteArrayOf(1,2,3,4))
        assertNotEquals(lab.pin,wrong)
        try {
            val session=connect(lab,wrong)
            session.disconnect()
            fail("SSH accepted an incorrect pin")
        } catch(_: JSchException) { /* expected rejection */ }
        // Positive control proves the rejection was not simply a dead server.
        val good=connect(lab,lab.pin)
        try { assertTrue(good.isConnected) } finally { good.disconnect() }
    }

    @Test(timeout=30000) fun productionSftpReaderVerifiesRealBinaryAndRejectsWrongSize() {
        val lab=lab()
        val dir=java.nio.file.Files.createTempDirectory("hadramout-reader-").toFile()
        val bytes=ByteArray(65539){(it%256).toByte()}
        val file=File(dir,"hadramout-logo.png")
        file.writeBytes(bytes)
        val row=CatalogRow("*1",file.absolutePath.removePrefix("/"),mapOf("size" to bytes.size.toString(),"type" to "png file"))
        val session=connect(lab,lab.pin)
        try {
            val outcome=PinnedSftpClient.readAuthenticated(session,row) as AuxiliaryOutcome.Downloaded
            assertEquals(PortalDownload.sha(bytes),outcome.digest)
            assertTrue(outcome.matches(java.io.ByteArrayInputStream(bytes)))
            assertEquals(AuxiliaryOutcome.Stale,PinnedSftpClient.readAuthenticated(session,row.copy(fields=row.fields+("size" to "3"))))
        } finally { session.disconnect();assertTrue(dir.deleteRecursively()) }
    }
    @Test(timeout=30000) fun productionSftpReaderRejectsSymbolicFileAndParent() {
        val lab=lab()
        val dir=java.nio.file.Files.createTempDirectory("hadramout-symlink-").toFile()
        val actual=File(dir,"actual");assertTrue(actual.mkdir())
        val file=File(actual,"hadramout-logo.png");file.writeBytes(byteArrayOf(1,2,3))
        val link=File(dir,"hadramout-link.png")
        java.nio.file.Files.createSymbolicLink(link.toPath(),file.toPath())
        val parentLink=File(dir,"linked")
        java.nio.file.Files.createSymbolicLink(parentLink.toPath(),actual.toPath())
        val session=connect(lab,lab.pin)
        try {
            for(target in listOf(link,File(parentLink,file.name))) {
                val row=CatalogRow("*1",target.absolutePath.removePrefix("/"),mapOf("size" to "3","type" to "png file"))
                assertEquals(AuxiliaryOutcome.Stale,PinnedSftpClient.readAuthenticated(session,row))
            }
        } finally {
            session.disconnect()
            java.nio.file.Files.deleteIfExists(link.toPath())
            java.nio.file.Files.deleteIfExists(parentLink.toPath())
            assertTrue(dir.deleteRecursively())
        }
    }

    private class LabJournalStore:PortalJournalStore {
        private val entries=mutableMapOf<String,PortalMutationEntry>()
        override fun read(key:String):JournalRead=entries[key]?.let{JournalRead.Present(it)}?:JournalRead.Missing
        override fun write(key:String,entry:PortalMutationEntry):Boolean { entries[key]=entry;return true }
    }
    private fun transfer(session:com.jcraft.jsch.Session,path:String,bytes:ByteArray,interrupt:Boolean):AuxiliaryOutcome {
        val channel=session.openChannel("subsystem") as ChannelSubsystem
        try {
            channel.setSubsystem("sftp")
            channel.setWantReply(true)
            val input=channel.inputStream
            val raw=channel.outputStream
            // Inject a deterministic transport failure before the second WRITE packet body.
            // The first WRITE has already received its acknowledgment.
            val output=if(!interrupt) raw else object:java.io.OutputStream() {
                var writes=0
                override fun write(b:Int)=raw.write(b)
                override fun write(b:ByteArray,off:Int,len:Int) {
                    if(len>4 && b[off].toInt()==6 && ++writes==2) throw java.io.IOException("injected transfer interruption")
                    raw.write(b,off,len)
                }
                override fun flush()=raw.flush()
            }
            channel.connect(5000)
            return when(ExclusiveSftpPrototype.createVerified(input,output,path,bytes)) {
                ExclusiveSftpPrototype.Result.Verified -> AuxiliaryOutcome.Verified
                ExclusiveSftpPrototype.Result.Invalid -> AuxiliaryOutcome.Invalid
                // A protocol refusal is conservatively uncertain for the shared journal.
                else -> AuxiliaryOutcome.Unknown
            }
        } finally { channel.disconnect() }
    }
    @Test(timeout=30000) fun guardedBinaryUploadRecordsVerifiedOnlyAfterAuthenticatedReadback()=kotlinx.coroutines.runBlocking {
        val lab=lab()
        val path="portal/hadramout-"+UUID.randomUUID().toString().replace("-","")+".png"
        val target=File(lab.directory,path)
        val bytes=ByteArray(32771){it.toByte()}
        val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"127.0.0.1",8729)
        val journal=PortalMutationJournal(LabJournalStore())
        val key=PortalMutationJournal.key(endpoint,path)
        val session=connect(lab,lab.pin)
        try {
            assertEquals(AuxiliaryOutcome.Verified,journal.guarded(endpoint,path,PortalOperation.BinaryCreate,PortalBinaryIntent.from(bytes)){
                assertEquals(PortalMutationState.Pending,(journal.inspect(key) as JournalRead.Present).entry.state)
                transfer(session,path,bytes,false)
            })
            assertArrayEquals(bytes,target.readBytes())
            assertEquals(PortalMutationState.Verified,(journal.inspect(key) as JournalRead.Present).entry.state)
            assertEquals(AuxiliaryOutcome.Unknown,journal.guarded(endpoint,path,PortalOperation.BinaryCreate,PortalBinaryIntent.from(byteArrayOf(9))){transfer(session,path,byteArrayOf(9),false)})
            assertArrayEquals(bytes,target.readBytes())
            assertEquals(PortalMutationState.Uncertain,(journal.inspect(key) as JournalRead.Present).entry.state)
        } finally { session.disconnect();if(target.exists())assertTrue(target.delete()) }
    }
    @Test(timeout=30000) fun interruptedAuthenticatedWriteLeavesPartialFileAndBlocksSecondAttempt()=kotlinx.coroutines.runBlocking {
        val lab=lab()
        val path="portal/hadramout-"+UUID.randomUUID().toString().replace("-","")+".png"
        val target=File(lab.directory,path)
        val bytes=ByteArray(32771){it.toByte()}
        val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"127.0.0.1",8729)
        val store=LabJournalStore()
        val journal=PortalMutationJournal(store)
        val session=connect(lab,lab.pin)
        try {
            assertEquals(AuxiliaryOutcome.Unknown,journal.guarded(endpoint,path,PortalOperation.BinaryCreate,PortalBinaryIntent.from(bytes)){transfer(session,path,bytes,true)})
            assertArrayEquals(bytes.copyOfRange(0,16384),target.readBytes())
            val expected=(journal.inspect(PortalMutationJournal.key(endpoint,path)) as JournalRead.Present).entry.intent!!
            assertEquals(PortalBinaryIntent.Comparison.Shorter,target.inputStream().use{expected.compare(it)})
            assertEquals(PortalBinaryIntent.Comparison.Exact,expected.compare(java.io.ByteArrayInputStream(bytes)))
            val recovered=PortalMutationJournal(store)
            assertTrue(recovered.guarded(endpoint,path,PortalOperation.BinaryCreate,PortalBinaryIntent.from(bytes)){error("must not send another write")} is AuxiliaryOutcome.JournalBlocked)
            assertArrayEquals(bytes.copyOfRange(0,16384),target.readBytes())
        } finally { session.disconnect();if(target.exists())assertTrue(target.delete()) }
    }
}
