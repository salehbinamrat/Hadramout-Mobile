package com.hadramout.mobile.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkDao {
    @Query("SELECT * FROM networks ORDER BY nameKey, id")
    fun observe(): Flow<List<NetworkEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(network: NetworkEntity): Long
}

@Dao
interface RouterDao {
    @Query("SELECT * FROM routers WHERE networkId = :networkId ORDER BY label, id")
    fun observe(networkId: String): Flow<List<RouterEntity>>

    @Insert
    suspend fun insert(router: RouterEntity)

    @Query("SELECT * FROM routers WHERE networkId = :networkId AND id = :id LIMIT 1")
    suspend fun find(networkId: String, id: String): RouterEntity?

    @Query("UPDATE routers SET label = :label, host = :host, port = :port WHERE networkId = :networkId AND id = :id")
    suspend fun update(networkId: String, id: String, label: String, host: String, port: Int): Int

    @Query("DELETE FROM routers WHERE networkId = :networkId AND id = :id")
    suspend fun delete(networkId: String, id: String): Int
}
