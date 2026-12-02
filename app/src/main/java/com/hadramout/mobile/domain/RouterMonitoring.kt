package com.hadramout.mobile.domain

import java.util.Locale

internal data class Usage(val free: Long, val total: Long) {
    val used: Long get() = total - free
}
internal data class Resources(val version: String, val board: String?, val uptime: String?, val cpu: Int?, val memory: Usage?, val disk: Usage?)
internal data class Temperature(val label: String, val celsius: Double)
internal data class PortCounter(val id: String, val name: String, val running: Boolean?, val rx: Long?, val tx: Long?)
internal data class PortRate(val rxBits: Double?, val txBits: Double?)
internal data class HotspotUser(val id: String, val name: String, val profile: String?, val disabled: Boolean?, val uptime: String?, val rx: Long?, val tx: Long?)
internal sealed interface Section<out T> {
    data class Data<T>(val value: T) : Section<T>
    data object Unavailable : Section<Nothing>
}
internal data class MonitoringSnapshot(
    val router: RouterRecord, val sampledAt: Long, val resources: Resources,
    val temperatures: Section<List<Temperature>>, val ports: Section<List<PortCounter>>,
    val countersAt: Long, val users: Section<List<HotspotUser>>, val active: Section<Int>
)
internal object MonitorParser {
    fun number(raw: String?): Long? = raw?.toLongOrNull()?.takeIf { it >= 0 }
    fun bool(raw: String?): Boolean? = when (raw?.lowercase(Locale.ROOT)) {
        "true", "yes" -> true
        "false", "no" -> false
        else -> null
    }
    fun usage(free: String?, total: String?): Usage? {
        val f = number(free) ?: return null
        val t = number(total)?.takeIf { it > 0 } ?: return null
        return if (f <= t) Usage(f, t) else null
    }
    fun resources(row: Map<String, String>): Resources? {
        val version = row["version"]?.takeIf { it.isNotBlank() } ?: return null
        return Resources(version, row["board-name"], row["uptime"], row["cpu-load"]?.removeSuffix("%")?.toIntOrNull()?.takeIf { it in 0..100 },
            usage(row["free-memory"], row["total-memory"]), usage(row["free-hdd-space"], row["total-hdd-space"]))
    }
    fun temperatures(rows: List<Map<String, String>>): List<Temperature> {
        fun valid(label: String, raw: String?): Temperature? = raw?.trim()?.removeSuffix("C")?.trim()?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it in -100.0..200.0 }?.let { Temperature(label, it) }
        return rows.flatMap { row ->
            val name = row["name"]
            if (name != null && row["type"]?.lowercase(Locale.ROOT) == "c") listOfNotNull(valid(name, row["value"]))
            else listOf("temperature", "cpu-temperature", "board-temperature").mapNotNull { valid(it, row[it]) }
        }.distinctBy { it.label }
    }
    fun ports(rows: List<Map<String, String>>): List<PortCounter>? {
        val result = rows.map { row ->
            val id = row[".id"]?.takeIf { it.isNotBlank() } ?: return null
            val name = row["name"]?.takeIf { it.isNotBlank() } ?: return null
            PortCounter(id, name, bool(row["running"]), number(row["rx-byte"]), number(row["tx-byte"]))
        }
        return result.takeIf { it.map(PortCounter::id).toSet().size == it.size }
    }
    fun users(rows: List<Map<String, String>>): List<HotspotUser>? {
        val result = rows.map { row ->
            val id = row[".id"]?.takeIf { it.isNotBlank() } ?: return null
            val name = row["name"]?.takeIf { it.isNotBlank() } ?: return null
            HotspotUser(id, name, row["profile"], bool(row["disabled"]), row["uptime"], number(row["bytes-in"]), number(row["bytes-out"]))
        }
        return result.takeIf { it.map(HotspotUser::id).toSet().size == it.size }
    }
    fun rate(before: PortCounter, after: PortCounter, elapsedMs: Long): PortRate {
        if (before.id != after.id || before.name != after.name || before.running != true || after.running != true || elapsedMs !in 1000..120000) return PortRate(null, null)
        fun delta(a: Long?, b: Long?): Double? =
            if (a == null || b == null || b < a) null else (b - a).toDouble() * 8000.0 / elapsedMs
        return PortRate(delta(before.rx, after.rx), delta(before.tx, after.tx))
    }
    fun filtered(users: List<HotspotUser>, query: String, descending: Boolean): List<HotspotUser> {
        val q = query.trim()
        val sorted = users.filter { it.name.contains(q, ignoreCase = true) || it.profile.orEmpty().contains(q, ignoreCase = true) }
            .sortedWith(compareBy<HotspotUser> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
        return if (descending) sorted.asReversed() else sorted
    }
}
