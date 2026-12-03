package com.hadramout.mobile.core.router

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RouterCatalogTest {
    private fun fixture(version: String, data: Map<ReadCommand,List<Map<String,String>>>): Pair<RouterCatalog,MutableList<ReadCommand>> {
        val calls = mutableListOf<ReadCommand>()
        return RouterCatalog { cmd -> calls.add(cmd); if(cmd == ReadCommand.SYSTEM) listOf(mapOf("version" to version)) else data[cmd] } to calls
    }
    @Test fun legacyUserUsesUsernameAndDropsUnrequestedSecrets() = runTest {
        val (catalog,calls) = fixture("6.49.23",mapOf(ReadCommand.V6_UM_USERS to listOf(mapOf(".id" to "*1","username" to "alice","actual-profile" to "daily","password" to "secret","otp-secret" to "secret"))))
        val result = catalog.load(CatalogKind.UM_USERS) as CatalogResult.Ready
        assertEquals("alice",result.rows.single().title)
        assertEquals(mapOf("actual-profile" to "daily"),result.rows.single().fields)
        assertEquals(listOf(ReadCommand.SYSTEM,ReadCommand.V6_UM_USERS),calls)
    }
    @Test fun modernUsesSeparateAssignmentsAndName() = runTest {
        val (catalog,calls)=fixture("7.18",mapOf(ReadCommand.V7_UM_USERS to listOf(mapOf(".id" to "*1","name" to "alice","group" to "default")),ReadCommand.V7_UM_ASSIGNMENTS to listOf(mapOf(".id" to "*2","user" to "alice","profile" to "weekly","state" to "running active"))))
        assertEquals("alice",(catalog.load(CatalogKind.UM_USERS) as CatalogResult.Ready).rows.single().title)
        assertEquals("weekly",(catalog.load(CatalogKind.UM_ASSIGNMENTS) as CatalogResult.Ready).rows.single().fields["profile"])
        assertTrue(ReadCommand.V7_UM_ASSIGNMENTS in calls)
    }
    @Test fun legacyNeverQueriesModernAssignmentMenu() = runTest {
        val (catalog,calls)=fixture("6.49.23",emptyMap())
        assertEquals(CatalogResult.Unsupported,catalog.load(CatalogKind.UM_ASSIGNMENTS))
        assertEquals(listOf(ReadCommand.SYSTEM),calls)
    }
    @Test fun missingPackageIsNotEmptyCatalog() = runTest {
        assertEquals(CatalogResult.Unavailable,fixture("7.18",emptyMap()).first.load(CatalogKind.UM_USERS))
        val empty=fixture("7.18",mapOf(ReadCommand.V7_UM_USERS to emptyList())).first.load(CatalogKind.UM_USERS)
        assertTrue(empty is CatalogResult.Ready && empty.rows.isEmpty())
    }
    @Test fun portalScopedToReportedDirectoriesAndNoContents() = runTest {
        val (catalog,calls)=fixture("7.18",mapOf(ReadCommand.PORTAL_PROFILES to listOf(mapOf("html-directory" to "flash/hotspot","html-directory-override" to "none")),ReadCommand.PORTAL_FILES to listOf(
            mapOf(".id" to "*1","name" to "flash/hotspot/login.html","size" to "100","contents" to "private"),
            mapOf(".id" to "*2","name" to "flash/hotspot-other/login.html"),
            mapOf(".id" to "*3","name" to "flash/hotspot/../secret.txt"))))
        val result=catalog.load(CatalogKind.PORTAL) as CatalogResult.Ready
        assertEquals(listOf("flash/hotspot/login.html"),result.rows.map{it.title})
        assertFalse(result.rows.single().fields.containsKey("contents"))
        assertEquals(listOf(ReadCommand.SYSTEM,ReadCommand.PORTAL_PROFILES,ReadCommand.PORTAL_FILES),calls)
    }
    @Test fun invalidDuplicateRowsAndUnsupportedVersionsAreBlocked() = runTest {
        val row=mapOf(".id" to "*1","user" to "a")
        assertEquals(CatalogResult.Unavailable,fixture("7.18",mapOf(ReadCommand.HOTSPOT_COOKIES to listOf(row,row))).first.load(CatalogKind.COOKIES))
        assertEquals(CatalogResult.Unsupported,fixture("6.42",emptyMap()).first.load(CatalogKind.COOKIES))
        assertTrue(ReadCommand.entries.none { it.properties.split(',').any { field -> field in setOf("password","otp-secret","contents","shared-secret") } })
    }
}
