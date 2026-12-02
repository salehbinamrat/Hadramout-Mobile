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
}
