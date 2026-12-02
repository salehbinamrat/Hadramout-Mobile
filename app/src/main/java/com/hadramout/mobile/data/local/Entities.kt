package com.hadramout.mobile.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "networks", indices = [Index(value = ["nameKey"], unique = true)])
data class NetworkEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String
)

/** Non-secret connection metadata only. Credentials belong in a future Keystore-backed store. */
@Entity(
    tableName = "routers",
    foreignKeys = [ForeignKey(
        entity = NetworkEntity::class,
        parentColumns = ["id"],
        childColumns = ["networkId"],
        onDelete = ForeignKey.RESTRICT
    )],
    indices = [Index(value = ["networkId", "host", "port"], unique = true)]
)
data class RouterEntity(
    @PrimaryKey val id: String,
    val networkId: String,
    val label: String,
    val host: String,
    val port: Int
)
