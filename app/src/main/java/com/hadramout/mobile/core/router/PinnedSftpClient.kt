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
        ssh.setHostKeyRepository(PinnedHostKey(endpoint.host,port,pin))
        val session=ssh.getSession(credentials.username,endpoint.host,port)
        val password=credentials.password.toByteArray(Charsets.UTF_8)
        try {
            session.setConfig("StrictHostKeyChecking","yes")
            session.setConfig("PreferredAuthentications","password")
            session.setConfig("MaxAuthTries","1")
            session.setConfig("kex","curve25519-sha256,ecdh-sha2-nistp256,diffie-hellman-group14-sha256")
            session.setConfig("server_host_key","ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256")
            session.setConfig("cipher.c2s","aes256-ctr,aes128-ctr")
            session.setConfig("cipher.s2c","aes256-ctr,aes128-ctr")
            session.setConfig("mac.c2s","hmac-sha2-256,hmac-sha2-512")
            session.setConfig("mac.s2c","hmac-sha2-256,hmac-sha2-512")
            session.setConfig("compression.c2s","none")
            session.setConfig("compression.s2c","none")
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
            val channel=session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(5000)
                val path="/"+row.title
                val size=row.fields.getValue("size").toInt()
                fun valid(): Boolean {
                    var prefix=""
                    val segments=row.title.split('/')
                    for(part in segments.dropLast(1)) {
                        prefix+="/$part"
                        val attr=channel.lstat(prefix)
                        if(!attr.isDir || attr.isLink) return false
                    }
                    val attr=channel.lstat(path)
                    return attr.isReg && !attr.isLink && attr.size==size.toLong()
                }
                if(!valid()) return AuxiliaryOutcome.Stale
                val first=channel.get(path).use { SftpPolicy.exact(it,size) } ?: return AuxiliaryOutcome.Unavailable
                if(!valid()) return AuxiliaryOutcome.Stale
                val second=channel.get(path).use { SftpPolicy.exact(it,size) } ?: return AuxiliaryOutcome.Unavailable
                if(!valid()) return AuxiliaryOutcome.Stale
                val verified=SftpPolicy.verified(first,second,size) ?: return AuxiliaryOutcome.Stale
                return AuxiliaryOutcome.Downloaded(row.title,verified)
            } finally { channel.disconnect() }
        } finally { password.fill(0);session.disconnect() }
    }
}
