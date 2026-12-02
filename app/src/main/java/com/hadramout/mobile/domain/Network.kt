package com.hadramout.mobile.domain

import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow

data class Network(val id: String, val name: String)
enum class AddNetworkResult { ADDED, INVALID_NAME, DUPLICATE, STORAGE_ERROR }

interface NetworkRepository {
    fun observe(): Flow<List<Network>>
    suspend fun insert(network: Network, nameKey: String): Boolean
}

class AddNetwork(private val repository: NetworkRepository) {
    suspend operator fun invoke(rawName: String): AddNetworkResult {
        val name = rawName.trim()
        if (name.isEmpty() || name.length > 80 || name.any { it.isISOControl() }) {
            return AddNetworkResult.INVALID_NAME
        }
        val key = name.lowercase(Locale.ROOT)
        return if (repository.insert(Network(UUID.randomUUID().toString(), name), key)) {
            AddNetworkResult.ADDED
        } else AddNetworkResult.DUPLICATE
    }
}
