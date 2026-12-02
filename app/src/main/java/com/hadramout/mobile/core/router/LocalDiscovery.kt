package com.hadramout.mobile.core.router

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class Neighbor(val host: String, val identity: String)
internal sealed interface DiscoveryResult {
    data class Found(val neighbors: List<Neighbor>) : DiscoveryResult
    data object Unavailable : DiscoveryResult
}

/** Passive, user-triggered MNDP observation. No probing, credentials, or auto-enrollment.
 * Unauthenticated announcements are hints only, not proof of identity.
 */
internal object MndpParser {
    fun identity(bytes: ByteArray, length: Int): String? {
        if (length !in 4..1500 || length > bytes.size) return null
        var i = 4
        var identity: String? = null
        var routerOs = false
        fun word(offset: Int) = ((bytes[offset].toInt() and 255) shl 8) or (bytes[offset + 1].toInt() and 255)
        while (i < length) {
            if (length - i < 4) return null
            val type = word(i)
            val size = word(i + 2)
            i += 4
            if (size > length - i) return null
            if (type == 5 && size in 1..80) {
                identity = String(bytes, i, size, Charsets.UTF_8).filterNot { it.isISOControl() || it == '\uFFFD' }.trim().take(80)
            }
            if (type == 8 && size in 1..80) {
                routerOs = String(bytes, i, size, Charsets.UTF_8).contains("MikroTik", ignoreCase = true)
            }
            i += size
        }
        return identity?.takeIf { routerOs && it.isNotBlank() }
    }
}

internal class LocalDiscovery(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    suspend fun listen(): DiscoveryResult = withContext(Dispatchers.IO) {
        try {
            val network = cm.activeNetwork ?: return@withContext DiscoveryResult.Unavailable
            val caps = cm.getNetworkCapabilities(network) ?: return@withContext DiscoveryResult.Unavailable
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return@withContext DiscoveryResult.Unavailable
            val links = cm.getLinkProperties(network)?.linkAddresses?.filter { it.address is Inet4Address }
                ?: return@withContext DiscoveryResult.Unavailable
            if (links.isEmpty()) return@withContext DiscoveryResult.Unavailable
            val found = linkedMapOf<String, Neighbor>()
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                network.bindSocket(socket)
                socket.bind(InetSocketAddress(5678))
                socket.soTimeout = 250
                val end = android.os.SystemClock.elapsedRealtime() + 5000L
                val buffer = ByteArray(1501)
                while (android.os.SystemClock.elapsedRealtime() < end && found.size < 64) {
                    coroutineContext.ensureActive()
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                    val address = packet.address as? Inet4Address ?: continue
                    if (!links.any { link -> sameSubnet(link.address.address, address.address, link.prefixLength) }) continue
                    val name = MndpParser.identity(buffer, packet.length) ?: continue
                    val host = address.hostAddress ?: continue
                    found[host] = Neighbor(host, name)
                }
            }
            DiscoveryResult.Found(found.values.toList())
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { DiscoveryResult.Unavailable }
    }
}

internal fun sameSubnet(a: ByteArray, b: ByteArray, prefix: Int): Boolean {
    if (a.size != 4 || b.size != 4 || prefix !in 1..32) return false
    for (i in 0 until prefix) {
        val mask = 1 shl (7 - i % 8)
        if ((a[i / 8].toInt() and mask) != (b[i / 8].toInt() and mask)) return false
    }
    return true
}
