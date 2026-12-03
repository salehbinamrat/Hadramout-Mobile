package com.hadramout.mobile.core.router

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UserInfo
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** No shell, exec, forwarding, or write operation. The SSH key is verified before
 * authentication; the pin is supplied out of band for this one explicit operation.
 */
internal class PinnedHostKey(private val host: String, private val port: Int, private val pin: String): HostKeyRepository {
    override fun check(name: String?, key: ByteArray?): Int {
        val expected=if(port==22) host else "[$host]:$port"
        return if(name==expected && key!=null && SftpPolicy.matches(pin,key)) HostKeyRepository.OK else HostKeyRepository.CHANGED
    }
    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "explicit-pin"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}
internal object PinnedSftpClient {
    private val workers=ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,ArrayBlockingQueue(4),
        { task -> Thread(task,"portal-sftp").apply { isDaemon=true } },ThreadPoolExecutor.AbortPolicy())
    suspend fun read(endpoint: RouterEndpoint,credentials: RouterCredentials,row: CatalogRow,port: Int,pin: String): AuxiliaryOutcome {
        if(!SftpPolicy.eligible(row,port,pin)) return AuxiliaryOutcome.Invalid
        return withTimeoutOrNull(30000L) {
            suspendCancellableCoroutine<AuxiliaryOutcome> { continuation ->
                val raw=Socket()
                fun close() { runCatching { raw.close() } }
                continuation.invokeOnCancellation { close() }
                try {
                    workers.execute {
                        if(!continuation.isActive) { close();return@execute }
                        val result=try { transfer(raw,endpoint,credentials,row,port,pin) }
                        catch(_: Exception) { AuxiliaryOutcome.Unavailable }
                        finally { close() }
                        continuation.resume(result)
                    }
                } catch(_: RejectedExecutionException) { close();continuation.resume(AuxiliaryOutcome.Unavailable) }
            }
        } ?: AuxiliaryOutcome.Unavailable
    }
    private fun transfer(raw: Socket,endpoint: RouterEndpoint,credentials: RouterCredentials,row: CatalogRow,port: Int,pin: String): AuxiliaryOutcome {
        val ssh=JSch()
        val session=PinnedSshPolicy.session(ssh,credentials.username,endpoint.host,port,pin,"password")
        val password=credentials.password.toByteArray(Charsets.UTF_8)
        try {
            session.setSocketFactory(object: SocketFactory {
                override fun createSocket(host: String,requestedPort: Int): Socket {
                    require(host==endpoint.host && requestedPort==port)
                    raw.connect(InetSocketAddress(host,requestedPort),5000)
                    raw.soTimeout=5000
                    return raw
                }
                override fun getInputStream(socket: Socket)=socket.getInputStream()
                override fun getOutputStream(socket: Socket)=socket.getOutputStream()
            })
            session.setPassword(password)
            session.connect(5000)
            session.timeout=5000
            return readAuthenticated(session,row)
        } finally { password.fill(0);session.disconnect() }
    }

    // Used by the production password session and by the authenticated loopback lab.
    // Repository must separately verify API catalog scope before and after this call.
    internal fun readAuthenticated(session: com.jcraft.jsch.Session,row: CatalogRow): AuxiliaryOutcome {
        if(!session.isConnected || !PortalDownload.eligible(row) || !SftpPolicy.path(row.title)) return AuxiliaryOutcome.Invalid
        val channel=session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(5000)
            val path="/"+row.title
            val size=row.fields.getValue("size").toInt()
            fun metadata(): Pair<Int,Int>? {
                var prefix=""
                for(part in row.title.split('/').dropLast(1)) {
                    prefix+="/$part"
                    val attr=channel.lstat(prefix)
                    if(!attr.isDir || attr.isLink) return null
                }
                val attr=channel.lstat(path)
                if(!attr.isReg || attr.isLink || attr.size!=size.toLong()) return null
                return attr.getMTime() to attr.getPermissions()
            }
            val before=metadata() ?: return AuxiliaryOutcome.Stale
            val first=channel.get(path).use { SftpPolicy.exact(it,size) } ?: return AuxiliaryOutcome.Unavailable
            if(metadata()!=before) return AuxiliaryOutcome.Stale
            val second=channel.get(path).use { SftpPolicy.exact(it,size) } ?: return AuxiliaryOutcome.Unavailable
            if(metadata()!=before) return AuxiliaryOutcome.Stale
            val verified=SftpPolicy.verified(first,second,size) ?: return AuxiliaryOutcome.Stale
            return AuxiliaryOutcome.Downloaded(row.title,verified)
        } catch(_: com.jcraft.jsch.SftpException) {
            return AuxiliaryOutcome.Unavailable
        } finally { channel.disconnect() }
    }
}
