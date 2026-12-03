package com.hadramout.mobile.core.router

import android.os.Build
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal enum class ConnectionFailure { TLS, AUTHENTICATION, LEGACY_UNSUPPORTED, PROTOCOL, TIMEOUT, IO, BUSY }
internal sealed interface ConnectionResult {
    data class Read(val result: ReadResult) : ConnectionResult
    data class Hotspot(val result: HotspotOutcome) : ConnectionResult
    data class Auxiliary(val result: AuxiliaryOutcome) : ConnectionResult
    data class Failed(val reason: ConnectionFailure) : ConnectionResult
}

/** Each explicit read owns one socket. No global session, retry, or insecure fallback.
 * Bounded IO pool; outer deadline includes queue time and DNS. Cancellation closes raw socket.
 * A DNS resolver may remain blocked on a worker until the OS returns, bounded by pool size.
 */
internal class SecureRouterClient(
    private val connectTimeoutMs: Int = 5000,
    private val readTimeoutMs: Int = 5000,
    private val totalTimeoutMs: Long = 15000
) {
    init {
        require(connectTimeoutMs in 1..30000 && readTimeoutMs in 1..30000)
        require(totalTimeoutMs in 1..60000)
    }

    suspend fun read(endpoint: RouterEndpoint, credentials: RouterCredentials, command: ReadCommand): ConnectionResult =
        connect(endpoint, credentials) { ConnectionResult.Read(it.read(command)) }

    suspend fun hotspot(endpoint: RouterEndpoint, credentials: RouterCredentials, action: HotspotAction): ConnectionResult =
        connect(endpoint, credentials) { ConnectionResult.Hotspot(HotspotEngine(it::exchange).run(action)) }

    suspend fun auxiliary(endpoint: RouterEndpoint, credentials: RouterCredentials, action: AuxiliaryAction, backups: PortalBackups): ConnectionResult =
        connect(endpoint, credentials) { ConnectionResult.Auxiliary(AuxiliaryEngine(it::exchange,backups,it::fileChunk).run(action)) }

    private suspend fun connect(endpoint: RouterEndpoint, credentials: RouterCredentials, operation: (RouterReadSession) -> ConnectionResult): ConnectionResult =
        withTimeoutOrNull(totalTimeoutMs) {
            suspendCancellableCoroutine<ConnectionResult> { continuation ->
                val raw = Socket()
                continuation.invokeOnCancellation {
                    try { raw.close() } catch (_: IOException) { }
                }
                try {
                    workers.execute {
                        if (!continuation.isActive) {
                            try { raw.close() } catch (_: IOException) { }
                            return@execute
                        }
                        val result = try {
                            raw.use { socket -> execute(socket, endpoint, credentials, operation) }
                        } catch (_: SocketTimeoutException) {
                            ConnectionResult.Failed(ConnectionFailure.TIMEOUT)
                        } catch (_: SSLException) {
                            ConnectionResult.Failed(ConnectionFailure.TLS)
                        } catch (_: ProtocolException) {
                            ConnectionResult.Failed(ConnectionFailure.PROTOCOL)
                        } catch (_: IOException) {
                            ConnectionResult.Failed(ConnectionFailure.IO)
                        } catch (_: Exception) {
                            // Do not propagate provider exceptions containing endpoint or credential details.
                            ConnectionResult.Failed(ConnectionFailure.IO)
                        }
                        continuation.resume(result)
                    }
                } catch (_: RejectedExecutionException) {
                    try { raw.close() } catch (_: IOException) { }
                    continuation.resume(ConnectionResult.Failed(ConnectionFailure.BUSY))
                }
            }
        } ?: ConnectionResult.Failed(ConnectionFailure.TIMEOUT)

    private fun execute(raw: Socket, endpoint: RouterEndpoint, credentials: RouterCredentials, operation: (RouterReadSession) -> ConnectionResult): ConnectionResult {
        raw.connect(InetSocketAddress(endpoint.host, endpoint.port), connectTimeoutMs)
        raw.soTimeout = readTimeoutMs
        val context = SSLContext.getInstance("TLS")
        context.init(null, null, null) // platform trust managers only; no permissive verifier
        val tls = context.socketFactory.createSocket(raw, endpoint.host, endpoint.port, true) as SSLSocket
        return tls.use { socket ->
            socket.soTimeout = readTimeoutMs
            val protocols = socket.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }
            if (protocols.isEmpty()) throw SSLHandshakeException("No supported secure TLS protocol")
            socket.enabledProtocols = protocols.toTypedArray()
            if (Build.VERSION.SDK_INT >= 24) {
                socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            }
            socket.startHandshake()
            // API 23 lacks SSLParameters endpoint identification. Verify before sending any credentials.
            if (Build.VERSION.SDK_INT < 24 &&
                !HttpsURLConnection.getDefaultHostnameVerifier().verify(endpoint.host, socket.session)) {
                throw SSLHandshakeException("Endpoint identity rejected")
            }
            val input = socket.inputStream
            val output = socket.outputStream
            when (RouterLogin.authenticate(input, output, credentials)) {
                LoginResult.AUTHENTICATED -> RouterReadSession(input, output).use {
                    operation(it)
                }
                LoginResult.REJECTED -> ConnectionResult.Failed(ConnectionFailure.AUTHENTICATION)
                LoginResult.LEGACY_UNSUPPORTED -> ConnectionResult.Failed(ConnectionFailure.LEGACY_UNSUPPORTED)
                LoginResult.PROTOCOL_ERROR -> ConnectionResult.Failed(ConnectionFailure.PROTOCOL)
            }
        }
    }

    companion object {
        private val workers = ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16),
            { task -> Thread(task, "router-io").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()).apply { allowCoreThreadTimeOut(true) }
    }
}
