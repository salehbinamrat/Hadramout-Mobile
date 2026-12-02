package com.hadramout.mobile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hadramout.mobile.domain.AddNetwork
import com.hadramout.mobile.domain.AddNetworkResult
import com.hadramout.mobile.domain.Network
import com.hadramout.mobile.domain.NetworkRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetworkUiState(
    val networks: List<Network> = emptyList(),
    val loading: Boolean = true,
    val readError: Boolean = false,
    val saving: Boolean = false,
    val result: AddNetworkResult? = null
)

class NetworkViewModel(private val repository: NetworkRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(NetworkUiState())
    val state = mutableState.asStateFlow()
    private val addNetwork = AddNetwork(repository)
    private var readJob: Job? = null

    init { refresh() }

    fun refresh() {
        readJob?.cancel()
        mutableState.update { it.copy(loading = true, readError = false) }
        readJob = viewModelScope.launch {
            try {
                repository.observe().collect { networks ->
                    mutableState.update { it.copy(networks = networks, loading = false, readError = false) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(loading = false, readError = true) }
            }
        }
    }

    fun add(name: String) {
        if (mutableState.value.saving) return
        mutableState.update { it.copy(saving = true, result = null) }
        viewModelScope.launch {
            try {
                val result = addNetwork(name)
                mutableState.update { it.copy(saving = false, result = result) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(saving = false, result = AddNetworkResult.STORAGE_ERROR) }
            }
        }
    }

    fun clearResult() { mutableState.update { it.copy(result = null) } }

    companion object {
        fun factory(repository: NetworkRepository) = viewModelFactory {
            initializer { NetworkViewModel(repository) }
        }
    }
}
