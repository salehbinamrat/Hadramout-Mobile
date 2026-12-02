package com.hadramout.mobile.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AddNetworkTest {
    private class Fake : NetworkRepository {
        val rows = MutableStateFlow<List<Network>>(emptyList())
        private val keys = mutableSetOf<String>()
        override fun observe() = rows
        override suspend fun insert(network: Network, nameKey: String): Boolean {
            if (!keys.add(nameKey)) return false
            rows.value = rows.value + network
            return true
        }
    }

    @Test fun trimsAndRejectsDuplicates() = runTest {
        val repo = Fake()
        val add = AddNetwork(repo)
        assertEquals(AddNetworkResult.ADDED, add("  Test  "))
        assertEquals(AddNetworkResult.DUPLICATE, add("TEST"))
        assertEquals("Test", repo.rows.value.single().name)
    }
    @Test fun rejectsInvalidNamesWithoutWriting() = runTest {
        val repo = Fake()
        val add = AddNetwork(repo)
        listOf("", "  ", "x".repeat(81), "x\ny").forEach {
            assertEquals(AddNetworkResult.INVALID_NAME, add(it))
        }
        assertTrue(repo.rows.value.isEmpty())
    }
    @Test fun acceptsArabicAndGeneratesUniqueIds() = runTest {
        val repo = Fake()
        val add = AddNetwork(repo)
        assertEquals(AddNetworkResult.ADDED, add("حضرموت"))
        assertEquals(AddNetworkResult.ADDED, add("الجوهرة"))
        assertEquals(2, repo.rows.value.map { it.id }.toSet().size)
    }
}
