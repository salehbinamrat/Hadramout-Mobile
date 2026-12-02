package com.hadramout.mobile.core.router

import org.junit.Assert.*
import org.junit.Test

class RouterCommandSelectorTest {
    @Test fun versionSpecificCommands() {
        val available = RouterCapabilities(Capability.AVAILABLE, Capability.AVAILABLE)
        val v6 = RouterCommandSelector("6.49.18", available)
        val v7 = RouterCommandSelector("7.18.2 (stable)", available)
        assertEquals(CommandSelection.Supported(ReadCommand.V6_UM_USERS), v6.select(Resource.UM_USERS))
        assertEquals(CommandSelection.Supported(ReadCommand.V7_UM_USERS), v7.select(Resource.UM_USERS))
        assertEquals(CommandSelection.Supported(ReadCommand.HOTSPOT_USERS), v7.select(Resource.HOTSPOT_USERS))
    }

    @Test fun unknownIsNotUnavailableOrDenied() {
        listOf(Capability.UNKNOWN to BlockReason.NOT_PROBED, Capability.UNAVAILABLE to BlockReason.UNAVAILABLE,
            Capability.DENIED to BlockReason.PERMISSION_DENIED).forEach { (capability, reason) ->
            assertEquals(CommandSelection.Blocked(reason), RouterCommandSelector("7.18", RouterCapabilities(userManager=capability)).select(Resource.UM_USERS))
        }
    }

    @Test fun unsupportedFamilyBlockedAndProjectionsReadOnly() {
        listOf("6.42.12", "8.1", "invalid").forEach {
            assertEquals(CommandSelection.Blocked(BlockReason.UNSUPPORTED_VERSION), RouterCommandSelector(it, RouterCapabilities()).select(Resource.SYSTEM))
        }
        assertTrue(ReadCommand.entries.all { it.path.endsWith("/print") && it.words().size == if (it.stats) 3 else 2 })
        assertTrue(ReadCommand.entries.none { it.properties.contains("password") })
    }
}
