package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion

internal data class ManagedUser(val id: String, val name: String, val profile: String, val disabled: Boolean, val uptimeLimit: String, val bytesLimit: Long, val server: String)
internal data class ManagedProfile(val id: String, val name: String, val rate: String, val shared: String)
internal data class ActiveSession(val id: String, val user: String, val address: String, val mac: String, val server: String, val login: String)
internal data class HotspotInventory(val users: List<ManagedUser>, val profiles: List<ManagedProfile>, val sessions: List<ActiveSession>)
internal sealed interface HotspotAction {
    data object ListAll : HotspotAction
    // Not a data class: password must never appear in generated toString.
    class AddUser(val name: String, val password: String, val profile: ManagedProfile, val seconds: Long, val bytes: Long) : HotspotAction {
        override fun toString() = "AddUser([REDACTED])"
    }
    data class EditUser(val expected: ManagedUser, val profile: ManagedProfile, val disabled: Boolean, val seconds: Long, val bytes: Long) : HotspotAction
    data class EditRate(val expected: ManagedProfile, val rate: String) : HotspotAction
    data class Disconnect(val expected: ActiveSession) : HotspotAction
}
internal sealed interface HotspotOutcome {
    data class Inventory(val value: HotspotInventory) : HotspotOutcome
    data object Verified : HotspotOutcome
    data object Invalid : HotspotOutcome
    data object Stale : HotspotOutcome
    data object Unavailable : HotspotOutcome
    data object Unknown : HotspotOutcome
}

internal object HotspotValidation {
    fun name(value: String) = value.length in 1..80 && value == value.trim() && value.none { it.isISOControl() }
    fun id(value: String) = Regex("\\*[0-9a-fA-F]{1,16}").matches(value)
    fun rate(value: String) = value.isEmpty() || Regex("[1-9][0-9]{0,8}[kKmM]?(?:/[1-9][0-9]{0,8}[kKmM]?)?").matches(value)
    fun limits(seconds: Long, bytes: Long) = seconds in 0..31536000 && bytes >= 0
    fun seconds(value: String): Long? {
        value.toLongOrNull()?.let { return it.takeIf { n -> n >= 0 } }
        val colon = Regex("(\\d{1,6}):(\\d{2}):(\\d{2})").matchEntire(value)
        if (colon != null) {
            val (h,m,s) = colon.destructured
            if (m.toInt() >= 60 || s.toInt() >= 60) return null
            return h.toLong()*3600 + m.toLong()*60 + s.toLong()
        }
        val match = Regex("(?:(\\d{1,6})w)?(?:(\\d{1,6})d)?(?:(\\d{1,6})h)?(?:(\\d{1,6})m)?(?:(\\d{1,6})s)?").matchEntire(value) ?: return null
        if (value.isEmpty()) return null
        return match.groupValues.drop(1).zip(listOf(604800L,86400L,3600L,60L,1L)).sumOf { (n,f) -> (n.toLongOrNull() ?: 0)*f }
    }
}

/** One authenticated session, fixed commands, preflight and read-back. No retry.
 * RouterOS offers no compare-and-swap for these commands; external concurrent changes can race.
 */
internal class HotspotEngine(private val exchange: (List<String>) -> ReadResult) {
    private fun read(command: ReadCommand): List<Map<String,String>>? = (exchange(command.words()) as? ReadResult.Success)?.rows
    private fun users(): List<ManagedUser>? {
        val rows = read(ReadCommand.HOTSPOT_MANAGE_USERS) ?: return null
        val parsed = rows.map { r ->
            val id = r[".id"]?.takeIf(HotspotValidation::id) ?: return null
            val name = r["name"]?.takeIf { it.isNotBlank() } ?: return null
            val profile = r["profile"] ?: return null
            val disabled = when (r["disabled"]) { "true","yes" -> true; "false","no" -> false; else -> return null }
            val uptime = r["limit-uptime"] ?: return null
            val bytes = r["limit-bytes-total"]?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
            ManagedUser(id,name,profile,disabled,uptime,bytes,r["server"] ?: return null)
        }
        return parsed.takeIf { it.map(ManagedUser::id).toSet().size == it.size }
    }
    private fun profiles(): List<ManagedProfile>? {
        val rows = read(ReadCommand.HOTSPOT_PROFILES) ?: return null
        val parsed = rows.map { r -> ManagedProfile(r[".id"]?.takeIf(HotspotValidation::id) ?: return null,
            r["name"] ?: return null,r["rate-limit"] ?: return null,r["shared-users"] ?: return null) }
        return parsed.takeIf { it.map(ManagedProfile::id).toSet().size == it.size }
    }
    private fun sessions(): List<ActiveSession>? {
        val rows = read(ReadCommand.HOTSPOT_ACTIVE) ?: return null
        val parsed = rows.map { r -> ActiveSession(r[".id"]?.takeIf(HotspotValidation::id) ?: return null,
            r["user"] ?: return null,r["address"] ?: return null,r["mac-address"] ?: return null,r["server"] ?: return null,r["login-by"] ?: return null) }
        return parsed.takeIf { it.map(ActiveSession::id).toSet().size == it.size }
    }
    fun run(action: HotspotAction): HotspotOutcome {
        val version = read(ReadCommand.SYSTEM)?.singleOrNull()?.get("version") ?: return HotspotOutcome.Unavailable
        if (RouterOsVersion.classify(version) !in listOf(RouterOsFamily.MODERN_V6,RouterOsFamily.V7)) return HotspotOutcome.Unavailable
        return when(action) {
            HotspotAction.ListAll -> HotspotOutcome.Inventory(HotspotInventory(users() ?: return HotspotOutcome.Unavailable,
                profiles() ?: return HotspotOutcome.Unavailable,sessions() ?: return HotspotOutcome.Unavailable))
            is HotspotAction.AddUser -> {
                if (!HotspotValidation.name(action.name) || action.password.length !in 1..128 || action.password.any { it.isISOControl() } ||
                    !HotspotValidation.limits(action.seconds,action.bytes)) return HotspotOutcome.Invalid
                if (profiles()?.contains(action.profile) != true) return HotspotOutcome.Stale
                val before = users() ?: return HotspotOutcome.Unavailable
                if (before.any { it.name == action.name }) return HotspotOutcome.Stale
                val words = listOf("/ip/hotspot/user/add","=name=${action.name}","=password=${action.password}","=profile=${action.profile.name}","=disabled=no","=limit-uptime=${action.seconds}s","=limit-bytes-total=${action.bytes}")
                if (!write(words)) return HotspotOutcome.Unknown
                val after = users()?.singleOrNull { it.name == action.name }
                verified(after != null && after.profile == action.profile.name && !after.disabled && HotspotValidation.seconds(after.uptimeLimit)==action.seconds && after.bytesLimit==action.bytes)
            }
            is HotspotAction.EditUser -> {
                if (!HotspotValidation.id(action.expected.id) || !HotspotValidation.limits(action.seconds,action.bytes)) return HotspotOutcome.Invalid
                if (profiles()?.contains(action.profile) != true) return HotspotOutcome.Stale
                if (users()?.singleOrNull { it.id == action.expected.id } != action.expected) return HotspotOutcome.Stale
                if (!write(listOf("/ip/hotspot/user/set","=.id=${action.expected.id}","=profile=${action.profile.name}","=disabled=${if(action.disabled) "yes" else "no"}","=limit-uptime=${action.seconds}s","=limit-bytes-total=${action.bytes}"))) return HotspotOutcome.Unknown
                val after = users()?.singleOrNull { it.id == action.expected.id }
                verified(after != null && after.name==action.expected.name && after.server==action.expected.server && after.profile==action.profile.name && after.disabled==action.disabled && HotspotValidation.seconds(after.uptimeLimit)==action.seconds && after.bytesLimit==action.bytes)
            }
            is HotspotAction.EditRate -> {
                if (!HotspotValidation.id(action.expected.id) || !HotspotValidation.rate(action.rate)) return HotspotOutcome.Invalid
                // Complex existing burst rules cannot be silently replaced by the simplified editor.
                if (!HotspotValidation.rate(action.expected.rate)) return HotspotOutcome.Invalid
                if (profiles()?.singleOrNull { it.id==action.expected.id } != action.expected) return HotspotOutcome.Stale
                if (!write(listOf("/ip/hotspot/user/profile/set","=.id=${action.expected.id}","=rate-limit=${action.rate}"))) return HotspotOutcome.Unknown
                val after = profiles()?.singleOrNull { it.id==action.expected.id }
                verified(after != null && after.name==action.expected.name && after.rate.equals(action.rate,ignoreCase=true) && after.shared==action.expected.shared)
            }
            is HotspotAction.Disconnect -> {
                if (!HotspotValidation.id(action.expected.id) || action.expected.user.isBlank() || action.expected.mac.isBlank()) return HotspotOutcome.Invalid
                if (sessions()?.singleOrNull { it.id==action.expected.id } != action.expected) return HotspotOutcome.Stale
                if (!write(listOf("/ip/hotspot/active/remove","=.id=${action.expected.id}"))) return HotspotOutcome.Unknown
                val after = sessions() ?: return HotspotOutcome.Unknown
                verified(after.none { it.id==action.expected.id })
            }
        }
    }
    private fun write(words: List<String>) = exchange(words) is ReadResult.Success
    private fun verified(ok: Boolean) = if (ok) HotspotOutcome.Verified else HotspotOutcome.Unknown
}
