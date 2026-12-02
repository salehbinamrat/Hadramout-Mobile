package com.hadramout.mobile.domain

import java.net.IDN
import java.util.Locale
import java.util.UUID

internal data class RouterRecord(val networkId: UUID, val id: UUID, val label: String, val host: String, val port: Int)

internal object RouterInput {
    fun parse(networkId: String, id: String?, label: String, host: String, port: String): RouterRecord? {
        return try {
            val name = label.trim()
            if (name.isEmpty() || name.length > 80 || name.any { it.isISOControl() }) return null
            val address = host.trim()
            if (address.isEmpty() || address.length > 253 || address.any { it.isWhitespace() || it.isISOControl() }) return null
            // Initial UI accepts IPv4 or DNS; IPv6 entry is deferred until address normalization is tested.
            val normalized = IDN.toASCII(address, IDN.USE_STD3_ASCII_RULES).trimEnd('.').lowercase(Locale.ROOT)
            if (normalized.isEmpty() || normalized.length > 253 || normalized.split('.').any { it.isEmpty() || it.length > 63 }) return null
            if (normalized.all { it.isDigit() || it == '.' }) {
                val parts = normalized.split('.')
                if (parts.size != 4 || parts.any { it.length !in 1..3 || (it.toIntOrNull() ?: -1) !in 0..255 || (it.length > 1 && it.startsWith('0')) }) return null
            }
            val p = port.trim().toIntOrNull() ?: return null
            if (p !in 1..65535) return null
            RouterRecord(UUID.fromString(networkId), id?.let(UUID::fromString) ?: UUID.randomUUID(), name, normalized, p)
        } catch (_: IllegalArgumentException) { null }
    }
}
