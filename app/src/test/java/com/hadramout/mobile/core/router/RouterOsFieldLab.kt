package com.hadramout.mobile.core.router

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelSubsystem
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.runBlocking
import kotlin.io.encoding.Base64

/** Manual JVM-only lab. No JUnit test entrypoint, no CI invocation, no APK/AAB code.
 * Only isolated RouterOS devices and disposable, explicitly configured lab folders.
 */
internal object RouterOsFieldLab {
    private const val WRITE_CONFIRMATION="I_ACCEPT_DISPOSABLE_LAB_WRITE"
    private val png=Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aK28AAAAASUVORK5CYII=")
    internal fun allowedPath(path:String):Boolean =
        PortalBinaryPolicy.path(path) &&
        Regex("hadramout-lab-[a-z0-9]{8,32}").matches(path.substringBeforeLast('/').substringAfterLast('/')) &&
        Regex("hadramout-probe-[a-z0-9]{8,32}\\.png").matches(path.substringAfterLast('/'))
    internal fun mode(value:String?,confirmation:String?,path:String):Boolean? =
        if(!allowedPath(path)) null else when(value ?: "read") {
            "read" -> if(confirmation.isNullOrEmpty()) false else null
            "write" -> if(confirmation==WRITE_CONFIRMATION) true else null
            else -> null
        }
    // Permanent, local, single-attempt marker before any write. Never auto-remove.
    internal fun reserve(directory:File,key:String,intent:PortalBinaryIntent):Boolean {
        if(!directory.isDirectory || !Regex("[0-9a-f]{64}").matches(key) || !intent.valid())return false
        return try {
            FileChannel.open(File(directory,key+".attempt").toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE).use { channel ->
                val record=ByteBuffer.wrap("PENDING|${intent.size}|${intent.digest}\n".toByteArray(Charsets.UTF_8))
                while(record.hasRemaining())channel.write(record)
                channel.force(true)
            }
            true
        } catch(_:Exception){false}
    }
    private class Store:PortalJournalStore {
        private val records=mutableMapOf<String,PortalMutationEntry>()
        override fun read(key:String):JournalRead=records[key]?.let{JournalRead.Present(it)}?:JournalRead.Missing
        override fun write(key:String,entry:PortalMutationEntry):Boolean {records[key]=entry;return true}
    }
    private fun readApi(endpoint:RouterEndpoint,credentials:RouterCredentials,command:ReadCommand):List<Map<String,String>>? {
        return try {
            Socket().use { raw ->
                raw.connect(InetSocketAddress(endpoint.host,endpoint.port),5000)
                raw.soTimeout=5000
                val ssl=SSLContext.getDefault().socketFactory.createSocket(raw,endpoint.host,endpoint.port,true) as SSLSocket
                ssl.use { socket ->
                    socket.soTimeout=5000
                    socket.enabledProtocols=socket.supportedProtocols.filter{it in setOf("TLSv1.2","TLSv1.3")}.toTypedArray()
                    socket.sslParameters=socket.sslParameters.apply{endpointIdentificationAlgorithm="HTTPS"}
                    socket.startHandshake()
                    if(RouterLogin.authenticate(socket.inputStream,socket.outputStream,credentials)!=LoginResult.AUTHENTICATED) return null
                    RouterReadSession(socket.inputStream,socket.outputStream).use {
                        (it.read(command) as? ReadResult.Success)?.rows
                    }
                }
            }
        } catch(_:Exception){null}
    }
    private fun absent(session:Session,path:String):Boolean {
        val channel=session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(5000)
            var parent=""
            for(segment in path.split('/').dropLast(1)){
                parent+="/$segment"
                val attr=channel.lstat(parent)
                if(!attr.isDir || attr.isLink)return false
            }
            return try {channel.lstat("/$path");false}
            catch(e:SftpException){e.id==ChannelSftp.SSH_FX_NO_SUCH_FILE}
        } catch(_:Exception){return false}
        finally {channel.disconnect()}
    }
    private fun create(session:Session,path:String,bytes:ByteArray):ExclusiveSftpPrototype.Result {
        val channel=session.openChannel("subsystem") as ChannelSubsystem
        try {
            channel.setSubsystem("sftp");channel.setWantReply(true)
            val input=channel.inputStream
            val output=channel.outputStream
            channel.connect(5000)
            return ExclusiveSftpPrototype.createVerifiedAbsolute(input,output,path,bytes)
        } finally {channel.disconnect()}
    }
    private fun outcome(result:AuxiliaryOutcome):String=when(result) {
        AuxiliaryOutcome.Verified -> "VERIFIED"
        AuxiliaryOutcome.Stale -> "STALE"
        AuxiliaryOutcome.Invalid -> "INVALID"
        AuxiliaryOutcome.Unavailable -> "UNAVAILABLE"
        AuxiliaryOutcome.JournalFailed -> "JOURNAL_FAILED"
        is AuxiliaryOutcome.JournalBlocked -> "JOURNAL_BLOCKED"
        else -> "UNKNOWN"
    }
    @JvmStatic fun main(args:Array<String>) {
        // No network access from hosted CI or even a mistakenly configured CI job.
        if(System.getenv("CI")=="true" || System.getenv("GITHUB_ACTIONS")=="true") error("Manual local lab only")
        val env=System.getenv()
        val path=env["HADRAMOUT_FIELD_PATH"] ?: error("Missing lab path")
        val write=mode(env["HADRAMOUT_FIELD_MODE"],env["HADRAMOUT_FIELD_CONFIRM"],path)
            ?: error("Invalid mode, lab-only path or confirmation")
        val host=env["HADRAMOUT_FIELD_HOST"] ?: error("Missing host")
        fun port(key:String,fallback:Int):Int = env[key]?.let{it.toIntOrNull()?.takeIf{n->n in 1..65535} ?: error("Invalid configured port")} ?: fallback
        val apiPort=port("HADRAMOUT_FIELD_API_PORT",8729)
        val sshPort=port("HADRAMOUT_FIELD_SSH_PORT",22)
        val pin=env["HADRAMOUT_FIELD_PIN"] ?: error("Missing independent SSH pin")
        require(sshPort in 1..65535 && SftpPolicy.validPin(pin))
        val id=UUID.nameUUIDFromBytes("$host:$apiPort:$sshPort".toByteArray(Charsets.UTF_8))
        val endpoint=RouterEndpoint(id,id,host,apiPort)
        val user=env["HADRAMOUT_FIELD_USER"] ?: error("Missing lab user")
        val passwordFile=File(env["HADRAMOUT_FIELD_PASSWORD_FILE"] ?: error("Missing private password file")).canonicalFile
        val repo=File(System.getProperty("user.dir")).canonicalFile
        require(passwordFile.isFile && passwordFile.length() in 1..4096 && !passwordFile.toPath().startsWith(repo.toPath())) {"Use a private password file outside the project"}
        val credentials=RouterCredentials(user,passwordFile.readText(Charsets.UTF_8).trimEnd('\r','\n'))
        val payload=PreparedPortalBinary.from(png)!!
        var session:Session?=null
        try {
            val version=readApi(endpoint,credentials,ReadCommand.SYSTEM)?.singleOrNull()?.get("version")
            if(version==null)error("TLS API read unavailable")
            require(com.hadramout.mobile.core.RouterOsVersion.classify(version) in setOf(
                com.hadramout.mobile.core.RouterOsFamily.MODERN_V6,com.hadramout.mobile.core.RouterOsFamily.V7)){"Unsupported RouterOS family"}
            println("ROUTEROS_VERSION="+version.filter{it.isLetterOrDigit() || it in ".()- "}.take(80))
            val preliminary=PortalBinaryPreflight.check(path,payload){readApi(endpoint,credentials,it)}
            if(preliminary !is AuxiliaryOutcome.BinaryPreflightReady)error("API_SCOPE="+outcome(preliminary))
            println("API_SCOPE=READY")
            val connected=PinnedSshPolicy.session(JSch(),user,host,sshPort,pin,"password")
            session=connected
            connected.setPassword(credentials.password)
            connected.connect(5000)
            connected.timeout=5000
            if(!absent(connected,path))error("SSH_PARENT_OR_TARGET_NOT_SAFE")
            println("SSH_PIN_AND_ABSENCE=READY")
            println("EXPECTED_SIZE="+payload.intent.size)
            println("EXPECTED_SHA256="+payload.intent.digest)
            if(!write){println("READ_ONLY_COMPLETE=true");return}
            val directory=File(env["HADRAMOUT_FIELD_MARKER_DIR"] ?: error("Missing external marker directory")).canonicalFile
            require(directory.isDirectory && !directory.toPath().startsWith(repo.toPath())) {"Marker directory must be outside the project"}
            val key=PortalMutationJournal.key(endpoint,path)
            if(!reserve(directory,key,payload.intent))error("LOCAL_ATTEMPT_ALREADY_EXISTS_OR_UNAVAILABLE")
            println("ATTEMPT_MARKER_CREATED=true")
            val journal=PortalMutationJournal(Store())
            val result=runBlocking {
                ScopedSftpCreateLab.create(endpoint,path,payload,journal,read={readApi(endpoint,credentials,it)},
                    absentOnSsh={absent(connected,path)},
                    write={data->if(create(connected,path,data)==ExclusiveSftpPrototype.Result.Verified)AuxiliaryOutcome.Verified else AuxiliaryOutcome.Unknown},
                    download={row->PinnedSftpClient.readAuthenticated(connected,row)})
            }
            println("CREATE_RESULT="+outcome(result))
            if(result!=AuxiliaryOutcome.Verified)error("Creation not verified; inspect manually; no retry")
            // Explicitly authorized disposable target only. This is a second deliberate
            // collision probe, never a retry; a nonconforming server could overwrite it.
            fun scopedRow():CatalogRow? {
                val dirs=readApi(endpoint,credentials,ReadCommand.PORTAL_PROFILES)?.flatMap{
                    listOfNotNull(it["html-directory"],it["html-directory-override"])
                }?.mapNotNull(PortalPath::directory)?.toSet() ?: return null
                val parent=path.substringBeforeLast('/')
                if(parent !in dirs)return null
                val catalog=readApi(endpoint,credentials,ReadCommand.PORTAL_FILES) ?: return null
                if(catalog.count{it["name"]?.equals(path,true)==true}!=1 ||
                    catalog.count{it["name"]==parent && it["type"].equals("directory",true)}!=1)return null
                val item=catalog.singleOrNull{it["name"]==path} ?: return null
                val id=item[".id"] ?: return null
                if(catalog.count{it[".id"]==id}!=1)return null
                return CatalogRow(id,path,item.filterKeys{it in setOf("size","type")})
            }
            val row=scopedRow() ?: error("Pre-collision scope unavailable")
            val original=PinnedSftpClient.readAuthenticated(connected,row) as? AuxiliaryOutcome.Downloaded ?: error("Pre-collision read unavailable")
            if(original.digest!=payload.intent.digest || original.size!=payload.intent.size || scopedRow()!=row)
                error("Pre-collision target changed")
            val different=png.copyOf().also{it[it.lastIndex]=(it.last().toInt() xor 1).toByte()}
            val collision=create(connected,path,different)
            val after=scopedRow() ?: error("Post-collision scope unavailable")
            val observed=PinnedSftpClient.readAuthenticated(connected,after) as? AuxiliaryOutcome.Downloaded ?: error("Post-collision read unavailable")
            if(after!=row || scopedRow()!=after)error("Post-collision target changed")
            println("COLLISION_RESULT="+collision.name)
            println("OBSERVED_SIZE="+observed.size)
            println("OBSERVED_SHA256="+observed.digest)
            if(collision!=ExclusiveSftpPrototype.Result.Refused || observed.digest!=payload.intent.digest || observed.size!=payload.intent.size)
                error("EXCL collision protection NOT verified; do not enable upload")
            println("EXCL_COLLISION_VERIFIED=true")
            println("LAB_FILE_RETAINED=true")
        } catch(_:Exception) {
            // Keep credentials, network details and provider exceptions out of logs.
            error("Field lab stopped; inspect preceding stage markers and disposable target. No automatic retry or cleanup.")
        } finally {session?.disconnect()}
    }
}
