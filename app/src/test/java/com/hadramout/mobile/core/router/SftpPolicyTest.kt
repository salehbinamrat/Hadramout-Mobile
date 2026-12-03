package com.hadramout.mobile.core.router

import com.jcraft.jsch.HostKeyRepository
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class SftpPolicyTest {
    private val key=byteArrayOf(1,2,3)
    private val pin=SftpPolicy.fingerprint(key)
    @Test fun pinMatchesOnlyExactKey() {
        assertTrue(SftpPolicy.validPin(pin))
        assertTrue(SftpPolicy.matches(pin,key))
        assertFalse(SftpPolicy.matches(pin,byteArrayOf(1,2,4)))
        assertFalse(SftpPolicy.validPin("SHA256:unknown"))
    }
    @Test fun pinRepositoryRejectsWrongHostPortAndKey() {
        val repo=PinnedHostKey("router.local",2222,pin)
        assertEquals(HostKeyRepository.OK,repo.check("[router.local]:2222",key))
        assertEquals(HostKeyRepository.CHANGED,repo.check("router.local",key))
        assertEquals(HostKeyRepository.CHANGED,repo.check("[router.local]:2222",byteArrayOf(0)))
        assertEquals(HostKeyRepository.CHANGED,repo.check(null,key))
    }
    @Test fun pathCannotExpandGlobsOrEscapePortal() {
        assertTrue(SftpPolicy.path("flash/hotspot/logo.png"))
        for(p in listOf("flash/hotspot/*.png","flash/hotspot/a?.png","flash/hotspot/../a.png","/flash/hotspot/a.png","flash/hotspot/a\\b.png","flash/hotspot/a.auto.rsc")) assertFalse(SftpPolicy.path(p))
    }
    @Test fun exactReadRejectsShortOrOversizedData() {
        assertArrayEquals(key,SftpPolicy.exact(ByteArrayInputStream(key),3))
        assertNull(SftpPolicy.exact(ByteArrayInputStream(key),2))
        assertNull(SftpPolicy.exact(ByteArrayInputStream(key),4))
        assertNull(SftpPolicy.exact(ByteArrayInputStream(key),PortalDownload.MAX_BYTES+1))
    }
    @Test fun twoPassesMustMatchExactly() {
        assertArrayEquals(key,SftpPolicy.verified(key,key.copyOf(),3))
        assertNull(SftpPolicy.verified(key,byteArrayOf(1,2,4),3))
        assertNull(SftpPolicy.verified(key,null,3))
    }
    @Test fun eligibilityRequiresPinAndBoundedFile() {
        val row=CatalogRow("*1","flash/hotspot/a.png",mapOf("size" to "3","type" to "png file"))
        assertTrue(SftpPolicy.eligible(row,22,pin))
        assertFalse(SftpPolicy.eligible(row,0,pin))
        assertFalse(SftpPolicy.eligible(row,22,""))
        assertFalse(SftpPolicy.eligible(row.copy(fields=mapOf("size" to "262145")),22,pin))
    }
}
