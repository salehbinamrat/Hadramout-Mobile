package com.hadramout.mobile.core.router

import com.hadramout.mobile.core.RouterOsFamily
import com.hadramout.mobile.core.RouterOsVersion

internal enum class Capability { UNKNOWN, AVAILABLE, UNAVAILABLE, DENIED }
internal enum class Resource { IDENTITY, SYSTEM, HOTSPOT_USERS, HOTSPOT_ACTIVE, UM_USERS, UM_PROFILES, UM_SESSIONS }

internal data class RouterCapabilities(
    val hotspot: Capability = Capability.UNKNOWN,
    val userManager: Capability = Capability.UNKNOWN
)

internal sealed interface CommandSelection {
    data class Supported(val command: ReadCommand) : CommandSelection
    data class Blocked(val reason: BlockReason) : CommandSelection
}
internal enum class BlockReason { UNSUPPORTED_VERSION, NOT_PROBED, UNAVAILABLE, PERMISSION_DENIED }

/** Fixed read-only commands and projected fields; no arbitrary script or mutation input. */
internal enum class ReadCommand(val path: String, val properties: String, val stats: Boolean = false) {
    IDENTITY("/system/identity/print", "name"),
    SYSTEM("/system/resource/print", "version,board-name,uptime,cpu-load,free-memory,total-memory,free-hdd-space,total-hdd-space"),
    HEALTH("/system/health/print", "name,value,type,temperature,cpu-temperature,board-temperature"),
    INTERFACE_STATS("/interface/print", ".id,name,running,disabled,rx-byte,tx-byte", true),
    HOTSPOT_USERS("/ip/hotspot/user/print", ".id,name,profile,disabled,uptime,bytes-in,bytes-out"),
    HOTSPOT_ACTIVE("/ip/hotspot/active/print", ".id,user,address,uptime,mac-address,server,login-by"),
    HOTSPOT_PROFILES("/ip/hotspot/user/profile/print", ".id,name,rate-limit,shared-users"),
    HOTSPOT_MANAGE_USERS("/ip/hotspot/user/print", ".id,name,profile,disabled,limit-uptime,limit-bytes-total,server"),
    HOTSPOT_COOKIES("/ip/hotspot/cookie/print", ".id,user,domain,mac-address,expires-in"),
    HOTSPOT_SERVERS("/ip/hotspot/print", ".id,name,disabled"),
    HOTSPOT_BINDINGS("/ip/hotspot/ip-binding/print", ".id,address,to-address,mac-address,server,type,disabled,dynamic"),
    PORTAL_PROFILES("/ip/hotspot/profile/print", ".id,name,html-directory,html-directory-override"),
    PORTAL_FILES("/file/print", ".id,name,type,size"),
    V6_UM_USERS("/tool/user-manager/user/print", ".id,username,customer,actual-profile,disabled"),
    V6_UM_PROFILES("/tool/user-manager/profile/print", ".id,name,owner,validity,price"),
    V6_UM_SESSIONS("/tool/user-manager/session/print", ".id,user,customer,from-time,till-time,uptime,download,upload"),
    V7_UM_USERS("/user-manager/user/print", ".id,name,disabled,group,shared-users"),
    V7_UM_PROFILES("/user-manager/profile/print", ".id,name,validity,price,starts-when"),
    V7_UM_SESSIONS("/user-manager/session/print", ".id,user,active,uptime,download,upload,status"),
    V7_UM_ASSIGNMENTS("/user-manager/user-profile/print", ".id,user,profile,state,end-time");

    fun words(): List<String> = listOf(path, "=.proplist=$properties") + if (stats) listOf("=stats=") else emptyList()
}

/** Version family is not proof of an installed package or sufficient permissions. */
internal class RouterCommandSelector(version: String, private val capabilities: RouterCapabilities) {
    private val family = RouterOsVersion.classify(version)

    fun select(resource: Resource): CommandSelection {
        if (family != RouterOsFamily.MODERN_V6 && family != RouterOsFamily.V7) {
            return CommandSelection.Blocked(BlockReason.UNSUPPORTED_VERSION)
        }
        val capability = when (resource) {
            Resource.HOTSPOT_USERS, Resource.HOTSPOT_ACTIVE -> capabilities.hotspot
            Resource.UM_USERS, Resource.UM_PROFILES, Resource.UM_SESSIONS -> capabilities.userManager
            else -> Capability.AVAILABLE
        }
        when (capability) {
            Capability.UNKNOWN -> return CommandSelection.Blocked(BlockReason.NOT_PROBED)
            Capability.DENIED -> return CommandSelection.Blocked(BlockReason.PERMISSION_DENIED)
            Capability.UNAVAILABLE -> return CommandSelection.Blocked(BlockReason.UNAVAILABLE)
            Capability.AVAILABLE -> Unit
        }
        val v7 = family == RouterOsFamily.V7
        return CommandSelection.Supported(when (resource) {
            Resource.IDENTITY -> ReadCommand.IDENTITY
            Resource.SYSTEM -> ReadCommand.SYSTEM
            Resource.HOTSPOT_USERS -> ReadCommand.HOTSPOT_USERS
            Resource.HOTSPOT_ACTIVE -> ReadCommand.HOTSPOT_ACTIVE
            Resource.UM_USERS -> if (v7) ReadCommand.V7_UM_USERS else ReadCommand.V6_UM_USERS
            Resource.UM_PROFILES -> if (v7) ReadCommand.V7_UM_PROFILES else ReadCommand.V6_UM_PROFILES
            Resource.UM_SESSIONS -> if (v7) ReadCommand.V7_UM_SESSIONS else ReadCommand.V6_UM_SESSIONS
        })
    }
}
