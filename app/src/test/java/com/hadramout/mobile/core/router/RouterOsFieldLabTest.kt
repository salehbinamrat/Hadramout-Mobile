package com.hadramout.mobile.core.router

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RouterOsFieldLabTest {
    private val path="flash/hadramout-lab-12345678/hadramout-probe-12345678.png"
    @Test fun defaultsToReadOnlyAndRequiresExactWriteConfirmation() {
        assertEquals(false,RouterOsFieldLab.mode(null,null,path))
        assertEquals(false,RouterOsFieldLab.mode("read",null,path))
        assertNull(RouterOsFieldLab.mode("write",null,path))
        assertNull(RouterOsFieldLab.mode("write","yes",path))
        assertNull(RouterOsFieldLab.mode("read","I_ACCEPT_DISPOSABLE_LAB_WRITE",path))
        assertEquals(true,RouterOsFieldLab.mode("write","I_ACCEPT_DISPOSABLE_LAB_WRITE",path))
    }
    @Test fun rejectsProductionDirectoriesAndNonDisposableNames() {
        for(p in listOf("flash/hotspot/hadramout-probe-12345678.png",
            "flash/hadramout-lab-12345678/login.html",
            "flash/hadramout-lab-12345678/hadramout-logo.png",
            "flash/hadramout-lab-12345678/../hadramout-probe-12345678.png",
            "flash/hadramout-lab-12345678/hadramout-probe-12345678.auto.rsc")) {
            assertFalse(RouterOsFieldLab.allowedPath(p))
            assertNull(RouterOsFieldLab.mode("write","I_ACCEPT_DISPOSABLE_LAB_WRITE",p))
        }
    }
    @Test fun permanentMarkerIsExclusiveAndPreservesOriginalIntent() {
        val dir=Files.createTempDirectory("hadramout-field-marker-").toFile()
        val key="a".repeat(64)
        val intent=PortalBinaryIntent.from(byteArrayOf(1,2,3))
        try {
            assertTrue(RouterOsFieldLab.reserve(dir,key,intent))
            val marker=File(dir,key+".attempt")
            val recorded=marker.readText()
            assertTrue(recorded.contains(intent.digest))
            assertFalse(RouterOsFieldLab.reserve(dir,key,PortalBinaryIntent.from(byteArrayOf(9))))
            assertEquals(recorded,marker.readText())
            assertFalse(RouterOsFieldLab.reserve(dir,"../bad",intent))
            assertFalse(RouterOsFieldLab.reserve(dir,"b".repeat(64),intent.copy(size=0)))
        } finally {assertTrue(dir.deleteRecursively())}
    }
}
