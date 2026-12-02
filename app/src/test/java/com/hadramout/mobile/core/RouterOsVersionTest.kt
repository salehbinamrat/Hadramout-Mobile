package com.hadramout.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RouterOsVersionTest {
    @Test fun legacyBoundary() {
        assertEquals(RouterOsFamily.LEGACY_V6, RouterOsVersion.classify("6.42.12"))
        assertEquals(RouterOsFamily.MODERN_V6, RouterOsVersion.classify("6.43"))
    }
    @Test fun supportedFamilies() {
        assertEquals(RouterOsFamily.MODERN_V6, RouterOsVersion.classify("6.49.18 (long-term)"))
        assertEquals(RouterOsFamily.V7, RouterOsVersion.classify("7.18.2 (stable)"))
        assertEquals(RouterOsFamily.V7, RouterOsVersion.classify("7.20rc1"))
    }
    @Test fun unknownOrMalformed() {
        listOf("", "RouterOS", "8.1", "6", "6.abc", "6.99999999999999", "7.1<script>").forEach {
            assertEquals(RouterOsFamily.UNSUPPORTED, RouterOsVersion.classify(it))
        }
    }
}
