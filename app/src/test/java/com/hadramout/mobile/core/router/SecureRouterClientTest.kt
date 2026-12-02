package com.hadramout.mobile.core.router

import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class SecureRouterClientTest {
    @Test fun silentPeerTimesOutAndClosesSocket() = runBlocking {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val closed = CountDownLatch(1)
            val peer = Thread {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        while (socket.inputStream.read() != -1) { }
                        closed.countDown()
                    }
                } catch (_: java.io.IOException) { }
            }.apply { isDaemon = true; start() }
            val endpoint = RouterEndpoint(UUID.randomUUID(), UUID.randomUUID(), "127.0.0.1", server.localPort)
            val result = SecureRouterClient(2000, 4000, 1000).read(endpoint, RouterCredentials("a", "b"), ReadCommand.IDENTITY)
            assertEquals(ConnectionResult.Failed(ConnectionFailure.TIMEOUT), result)
            assertTrue(closed.await(5, TimeUnit.SECONDS))
            peer.join(1000)
        }
    }

    @Test fun closedPortReturnsIoFailure() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val endpoint = RouterEndpoint(UUID.randomUUID(), UUID.randomUUID(), "127.0.0.1", port)
        assertEquals(ConnectionResult.Failed(ConnectionFailure.IO),
            SecureRouterClient(1000, 1000, 4000).read(endpoint, RouterCredentials("a", "b"), ReadCommand.IDENTITY))
    }
}
