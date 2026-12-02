package com.hadramout.mobile.data.local

import androidx.room.Room
import com.hadramout.mobile.data.RoomNetworkRepository
import com.hadramout.mobile.domain.AddNetwork
import com.hadramout.mobile.domain.AddNetworkResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HadramoutDatabaseTest {
    private lateinit var db: HadramoutDatabase

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), HadramoutDatabase::class.java).build()
    }
    @After fun close() { db.close() }

    @Test fun duplicateAndArabicRoundTrip() = runBlocking {
        val repo = RoomNetworkRepository(db.networks())
        val add = AddNetwork(repo)
        assertEquals(AddNetworkResult.ADDED, add(" حضرموت "))
        assertEquals(AddNetworkResult.DUPLICATE, add("حضرموت"))
        assertEquals("حضرموت", repo.observe().first().single().name)
    }

    @Test fun routersAreIsolatedByNetwork() = runBlocking {
        db.networks().insert(NetworkEntity("a", "A", "a"))
        db.networks().insert(NetworkEntity("b", "B", "b"))
        db.routers().insert(RouterEntity("r1", "a", "Main", "192.168.88.1", 8729))
        db.routers().insert(RouterEntity("r2", "b", "Main", "192.168.88.1", 8729))
        assertEquals(listOf("r1"), db.routers().observe("a").first().map { it.id })
        assertEquals(listOf("r2"), db.routers().observe("b").first().map { it.id })
    }

    @Test fun orphanRouterIsRejected() = runBlocking {
        val failure = runCatching {
            db.routers().insert(RouterEntity("r1", "missing", "Main", "192.168.88.1", 8729))
        }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(db.routers().observe("missing").first().isEmpty())
    }

    @Test fun updateAndDeleteRequireCorrectNetworkScope() = runBlocking {
        db.networks().insert(NetworkEntity("a", "A", "a"))
        db.networks().insert(NetworkEntity("b", "B", "b"))
        db.routers().insert(RouterEntity("r1", "a", "Main", "192.168.88.1", 8729))
        assertEquals(0, db.routers().update("b", "r1", "Wrong", "192.168.88.2", 8729))
        assertEquals(0, db.routers().delete("b", "r1"))
        assertEquals("Main", db.routers().find("a", "r1")?.label)
        assertEquals(1, db.routers().update("a", "r1", "Edited", "192.168.88.2", 8729))
        assertEquals("Edited", db.routers().find("a", "r1")?.label)
        assertEquals(1, db.routers().delete("a", "r1"))
        assertNull(db.routers().find("a", "r1"))
    }

    @Test fun duplicateEndpointUpdatePreservesOriginalRecord() = runBlocking {
        db.networks().insert(NetworkEntity("a", "A", "a"))
        db.routers().insert(RouterEntity("r1", "a", "One", "192.168.88.1", 8729))
        db.routers().insert(RouterEntity("r2", "a", "Two", "192.168.88.2", 8729))
        assertNotNull(runCatching { db.routers().update("a", "r1", "Conflict", "192.168.88.2", 8729) }.exceptionOrNull())
        assertEquals("192.168.88.1", db.routers().find("a", "r1")?.host)
        assertEquals("One", db.routers().find("a", "r1")?.label)
    }
}
