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
            assertEquals(AuxiliaryOutcome.Verified,journal.guardedBinary(endpoint,path,PreparedPortalBinary.from(bytes)!!){prepared ->
                assertEquals(PortalMutationState.Pending,(journal.inspect(key) as JournalRead.Present).entry.state)
                transfer(session,path,prepared,false)
            })
            assertArrayEquals(bytes,target.readBytes())
            assertEquals(PortalMutationState.Verified,(journal.inspect(key) as JournalRead.Present).entry.state)
            assertEquals(AuxiliaryOutcome.Unknown,journal.guardedBinary(endpoint,path,PreparedPortalBinary.from(byteArrayOf(9))!!){prepared -> transfer(session,path,prepared,false)})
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
            assertEquals(AuxiliaryOutcome.Unknown,journal.guardedBinary(endpoint,path,PreparedPortalBinary.from(bytes)!!){prepared -> transfer(session,path,prepared,true)})
            assertArrayEquals(bytes.copyOfRange(0,16384),target.readBytes())
            val expected=(journal.inspect(PortalMutationJournal.key(endpoint,path)) as JournalRead.Present).entry.intent!!
            assertEquals(PortalBinaryIntent.Comparison.Shorter,target.inputStream().use{expected.compare(it)})
            assertEquals(PortalBinaryIntent.Comparison.Exact,expected.compare(java.io.ByteArrayInputStream(bytes)))
            val recovered=PortalMutationJournal(store)
            assertTrue(recovered.guardedBinary(endpoint,path,PreparedPortalBinary.from(bytes)!!){error("must not send another write")} is AuxiliaryOutcome.JournalBlocked)
            assertArrayEquals(bytes.copyOfRange(0,16384),target.readBytes())
        } finally { session.disconnect();if(target.exists())assertTrue(target.delete()) }
    }

    @Test(timeout=30000) fun journalReconciliationReadsActualPartialFileWithoutChangingIt()=kotlinx.coroutines.runBlocking {
        val lab=lab()
        val dir=java.nio.file.Files.createTempDirectory("hadramout-reconcile-").toFile()
        val file=File(dir,"hadramout-logo.png")
        val intended=ByteArray(32771){it.toByte()}
        val partial=intended.copyOfRange(0,16384)
        file.writeBytes(partial)
        val path=file.absolutePath.removePrefix("/")
        val parent=path.substringBeforeLast('/')
        val entry=PortalMutationEntry(UUID.randomUUID().toString(),PortalOperation.BinaryCreate,PortalMutationState.Uncertain,1L,PortalBinaryIntent.from(intended))
        val session=connect(lab,lab.pin)
        try {
            val result=PortalBinaryReconciliation.inspect(path,entry,{command ->
                when(command) {
                    ReadCommand.SYSTEM -> listOf(mapOf("version" to "7.26"))
                    ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to parent))
                    ReadCommand.PORTAL_FILES -> listOf(mapOf(".id" to "*1","name" to parent,"type" to "directory"),
                        mapOf(".id" to "*2","name" to path,"type" to "png file","size" to file.length().toString()))
                    else -> error("unexpected command")
                }
            },{row->PinnedSftpClient.readAuthenticated(session,row)},{true})
            assertEquals(AuxiliaryOutcome.BinaryReconciled(path,entry,PortalBinaryIntent.from(partial),PortalBinaryIntent.Comparison.Shorter),result)
            assertArrayEquals(partial,file.readBytes())
            assertEquals(PortalMutationState.Uncertain,entry.state)
        } finally {session.disconnect();assertTrue(dir.deleteRecursively())}
    }

    private fun absentAbsolute(session:com.jcraft.jsch.Session,path:String):Boolean {
        val channel=session.openChannel("sftp") as com.jcraft.jsch.ChannelSftp
        try {
            channel.connect(5000)
            var parent=""
            for(segment in path.split('/').dropLast(1)) {
                parent+="/$segment"
                val attr=channel.lstat(parent)
                if(!attr.isDir || attr.isLink)return false
            }
            return try {
                channel.lstat("/$path")
                false
            } catch(e:com.jcraft.jsch.SftpException) {
                e.id==com.jcraft.jsch.ChannelSftp.SSH_FX_NO_SUCH_FILE
            }
        } catch(_:com.jcraft.jsch.SftpException){return false}
        finally{channel.disconnect()}
    }
    private fun absoluteCreate(session:com.jcraft.jsch.Session,path:String,bytes:ByteArray):AuxiliaryOutcome {
        val channel=session.openChannel("subsystem") as ChannelSubsystem
        try {
            channel.setSubsystem("sftp");channel.setWantReply(true)
            val input=channel.inputStream;val output=channel.outputStream
            channel.connect(5000)
            return if(ExclusiveSftpPrototype.createVerifiedAbsolute(input,output,path,bytes)==ExclusiveSftpPrototype.Result.Verified)
                AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown
        } finally {channel.disconnect()}
    }
    @Test(timeout=30000) fun scopedCreateUsesAbsolutePathAndIndependentPinnedReadback()=kotlinx.coroutines.runBlocking {
        val lab=lab()
        val dir=java.nio.file.Files.createTempDirectory("hadramout-scoped-").toFile()
        val file=File(dir,"hadramout-logo.png")
        val path=file.absolutePath.removePrefix("/")
        val parent=path.substringBeforeLast('/')
        val original=ByteArray(65539){it.toByte()}
        val payload=PreparedPortalBinary.from(original)!!
        val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"127.0.0.1",8729)
        val journal=PortalMutationJournal(LabJournalStore())
        val session=connect(lab,lab.pin)
        var writes=0
        try {
            suspend fun attempt()=ScopedSftpCreateLab.create(endpoint,path,payload,journal,read={command ->
                when(command) {
                    ReadCommand.SYSTEM -> listOf(mapOf("version" to "7.26"))
                    ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to parent))
                    ReadCommand.PORTAL_FILES -> listOf(mapOf(".id" to "*1","name" to parent,"type" to "directory"))+
                        if(file.exists())listOf(mapOf(".id" to "*2","name" to path,"type" to "png file","size" to file.length().toString())) else emptyList()
                    else -> error("unexpected command")
                }
            },absentOnSsh={absentAbsolute(session,path)},write={data->writes++;absoluteCreate(session,path,data)},
                download={row->PinnedSftpClient.readAuthenticated(session,row)})
            assertEquals(AuxiliaryOutcome.Verified,attempt())
            assertArrayEquals(original,file.readBytes())
            val key=PortalMutationJournal.key(endpoint,path)
            val verified=journal.inspect(key)
            assertEquals(PortalMutationState.Verified,(verified as JournalRead.Present).entry.state)
            assertEquals(AuxiliaryOutcome.Stale,attempt())
            assertEquals(1,writes)
            assertEquals(verified,journal.inspect(key))
            assertArrayEquals(original,file.readBytes())
        } finally {session.disconnect();assertTrue(dir.deleteRecursively())}
    }
    @Test(timeout=30000) fun sshParentSymlinkBlocksScopedCreateEvenWithFavorableApiFixture()=kotlinx.coroutines.runBlocking {
        val lab=lab()
        val dir=java.nio.file.Files.createTempDirectory("hadramout-scope-link-").toFile()
        val actual=File(dir,"actual");assertTrue(actual.mkdir())
        val link=File(dir,"linked")
        java.nio.file.Files.createSymbolicLink(link.toPath(),actual.toPath())
        val path=File(link,"hadramout-logo.png").absolutePath.removePrefix("/")
        val parent=path.substringBeforeLast('/')
        val endpoint=RouterEndpoint(UUID.randomUUID(),UUID.randomUUID(),"127.0.0.1",8729)
        val journal=PortalMutationJournal(LabJournalStore())
        val session=connect(lab,lab.pin)
        try {
            val result=ScopedSftpCreateLab.create(endpoint,path,PreparedPortalBinary.from(byteArrayOf(1))!!,journal,read={command ->
                when(command) {
                    ReadCommand.SYSTEM -> listOf(mapOf("version" to "7.26"))
                    ReadCommand.PORTAL_PROFILES -> listOf(mapOf("html-directory" to parent))
                    ReadCommand.PORTAL_FILES -> listOf(mapOf(".id" to "*1","name" to parent,"type" to "directory"))
                    else -> error("unexpected read")
                }
            },absentOnSsh={absentAbsolute(session,path)},write={error("must not write")},download={error("must not read")})
            assertEquals(AuxiliaryOutcome.Stale,result)
            assertFalse(File(actual,"hadramout-logo.png").exists())
        } finally {session.disconnect();java.nio.file.Files.deleteIfExists(link.toPath());assertTrue(dir.deleteRecursively())}
    }
}
