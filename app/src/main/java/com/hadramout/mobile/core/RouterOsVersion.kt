package com.hadramout.mobile.core

/** Only identifies the version family. Package availability is a separate capability. */
enum class RouterOsFamily { LEGACY_V6, MODERN_V6, V7, UNSUPPORTED }

object RouterOsVersion {
    private val pattern = Regex("""^(\d+)\.(\d+)(?:\.\d+)?(?:[a-zA-Z][a-zA-Z0-9.-]*)?(?:\s+\([^)]+\))?$""")

    fun classify(raw: String): RouterOsFamily {
        val match = pattern.matchEntire(raw.trim()) ?: return RouterOsFamily.UNSUPPORTED
        val major = match.groupValues[1].toIntOrNull() ?: return RouterOsFamily.UNSUPPORTED
        val minor = match.groupValues[2].toIntOrNull() ?: return RouterOsFamily.UNSUPPORTED
        return when {
            major == 6 && minor < 43 -> RouterOsFamily.LEGACY_V6
            major == 6 -> RouterOsFamily.MODERN_V6
            major == 7 -> RouterOsFamily.V7
            else -> RouterOsFamily.UNSUPPORTED
        }
    }
}
