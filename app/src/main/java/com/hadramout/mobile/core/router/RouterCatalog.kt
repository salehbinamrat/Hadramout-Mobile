package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion

internal enum class CatalogKind { COOKIES, BINDINGS, PORTAL, UM_USERS, UM_PROFILES, UM_SESSIONS, UM_ASSIGNMENTS }
internal data class CatalogRow(val id: String, val title: String, val fields: Map<String,String>)
internal sealed interface CatalogResult {
    data class Ready(val kind: CatalogKind, val version: String, val rows: List<CatalogRow>) : CatalogResult
    data object Unavailable : CatalogResult
    data object Unsupported : CatalogResult
}

/** Distinct legacy and modern adapters. A successful read establishes availability
 * for this command only; a trap is never interpreted as an empty catalog. */
internal object LegacyUserManager {
    fun command(kind: CatalogKind): ReadCommand? = when(kind) {
        CatalogKind.UM_USERS -> ReadCommand.V6_UM_USERS
        CatalogKind.UM_PROFILES -> ReadCommand.V6_UM_PROFILES
        CatalogKind.UM_SESSIONS -> ReadCommand.V6_UM_SESSIONS
        else -> null
    }
}
internal object ModernUserManager {
    fun command(kind: CatalogKind): ReadCommand? = when(kind) {
        CatalogKind.UM_USERS -> ReadCommand.V7_UM_USERS
        CatalogKind.UM_PROFILES -> ReadCommand.V7_UM_PROFILES
        CatalogKind.UM_SESSIONS -> ReadCommand.V7_UM_SESSIONS
        CatalogKind.UM_ASSIGNMENTS -> ReadCommand.V7_UM_ASSIGNMENTS
        else -> null
    }
}

internal class RouterCatalog(private val read: suspend (ReadCommand) -> List<Map<String,String>>?) {
    suspend fun load(kind: CatalogKind): CatalogResult {
        val version = read(ReadCommand.SYSTEM)?.singleOrNull()?.get("version") ?: return CatalogResult.Unavailable
        val family = RouterOsVersion.classify(version)
        if (family != RouterOsFamily.MODERN_V6 && family != RouterOsFamily.V7) return CatalogResult.Unsupported
        val rows = when(kind) {
            CatalogKind.PORTAL -> {
                val profiles = read(ReadCommand.PORTAL_PROFILES) ?: return CatalogResult.Unavailable
                val directories = profiles.flatMap { listOfNotNull(it["html-directory"],it["html-directory-override"]) }
                    .mapNotNull(PortalPath::directory).toSet()
                // Do not assume a default directory when the router did not report one.
                if (directories.isEmpty()) return CatalogResult.Unavailable
                val entries = read(ReadCommand.PORTAL_FILES) ?: return CatalogResult.Unavailable
                val scoped = entries.filter { entry -> entry["name"]?.let { PortalPath.inDirectories(it,directories) } == true }
                parse(ReadCommand.PORTAL_FILES,scoped,"name")
            }
            else -> {
                val command = when(kind) {
                    CatalogKind.COOKIES -> ReadCommand.HOTSPOT_COOKIES
                    CatalogKind.BINDINGS -> ReadCommand.HOTSPOT_BINDINGS
                    else -> if (family == RouterOsFamily.MODERN_V6) LegacyUserManager.command(kind) else ModernUserManager.command(kind)
                } ?: return CatalogResult.Unsupported
                val raw = read(command) ?: return CatalogResult.Unavailable
                val title = when(command) {
                    ReadCommand.V6_UM_USERS -> "username"
                    ReadCommand.HOTSPOT_COOKIES, ReadCommand.V6_UM_SESSIONS, ReadCommand.V7_UM_SESSIONS, ReadCommand.V7_UM_ASSIGNMENTS -> "user"
                    ReadCommand.HOTSPOT_BINDINGS -> null
                    else -> "name"
                }
                parse(command,raw,title)
            }
        } ?: return CatalogResult.Unavailable
        return CatalogResult.Ready(kind,version,rows)
    }

    private fun parse(command: ReadCommand, rows: List<Map<String,String>>, title: String?): List<CatalogRow>? {
        // Defense in depth: retain only projected properties, even if a peer returns extra data.
        val allowed = command.properties.split(',').toSet() - ".id"
        val parsed = rows.map { row ->
            val id = row[".id"]?.takeIf(HotspotValidation::id) ?: return null
            val label = if (title != null) row[title]?.takeIf { it.isNotBlank() } ?: return null
                else row["address"]?.takeIf { it.isNotBlank() } ?: row["mac-address"]?.takeIf { it.isNotBlank() } ?: id
            CatalogRow(id,label,row.filterKeys { it in allowed && it != title })
        }
        return parsed.takeIf { it.map(CatalogRow::id).toSet().size == it.size }
    }
}

internal object PortalPath {
    private fun valid(path: String): Boolean = path.length in 1..512 && path.none { it.isISOControl() || it == '\\' } &&
        !path.startsWith('/') && path.split('/').all { it.isNotBlank() && it != "." && it != ".." }
    fun directory(raw: String): String? {
        val path = raw.trim().trimEnd('/')
        return path.takeIf { valid(it) && !it.equals("none",true) }
    }
    fun inDirectories(file: String, dirs: Set<String>) = valid(file) &&
        dirs.any { valid(it) && file.startsWith("$it/") }
}
