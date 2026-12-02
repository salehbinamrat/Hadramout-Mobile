package com.hadramout.mobile.data

import com.hadramout.mobile.data.local.NetworkDao
import com.hadramout.mobile.data.local.NetworkEntity
import com.hadramout.mobile.domain.Network
import com.hadramout.mobile.domain.NetworkRepository
import kotlinx.coroutines.flow.map

class RoomNetworkRepository(private val dao: NetworkDao) : NetworkRepository {
    override fun observe() = dao.observe().map { rows ->
        rows.map { Network(it.id, it.name) }
    }
    override suspend fun insert(network: Network, nameKey: String): Boolean =
        dao.insert(NetworkEntity(network.id, network.name, nameKey)) != -1L
}
