package com.hadramout.mobile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hadramout.mobile.core.router.DiscoveryResult
import com.hadramout.mobile.core.router.CatalogKind
import com.hadramout.mobile.core.router.AuxiliaryAction
import com.hadramout.mobile.core.router.AuxiliaryOutcome
import com.hadramout.mobile.core.router.CatalogResult
import com.hadramout.mobile.core.router.HotspotAction
import com.hadramout.mobile.core.router.HotspotOutcome
import com.hadramout.mobile.core.router.LocalDiscovery
import com.hadramout.mobile.data.RouterRepository
import com.hadramout.mobile.data.RouterProbe
import com.hadramout.mobile.data.RouterWrite
import com.hadramout.mobile.data.MonitoringResult
import com.hadramout.mobile.domain.MonitoringSnapshot
import com.hadramout.mobile.domain.RouterInput
import com.hadramout.mobile.domain.RouterRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class RouterUiState(
    val network: String? = null,
    val routers: List<RouterRecord> = emptyList(),
    val loading: Boolean = false,
    val readError: Boolean = false,
    val busy: Boolean = false,
    val invalid: Boolean = false,
    val write: RouterWrite? = null,
    val probe: Pair<String, RouterProbe>? = null,
    val discovery: DiscoveryResult? = null,
    val monitoring: MonitoringResult? = null,
    val previous: MonitoringSnapshot? = null,
    val hotspot: Pair<RouterRecord, HotspotOutcome>? = null,
    val catalog: Pair<RouterRecord, CatalogResult>? = null,
    val auxiliary: Pair<RouterRecord, AuxiliaryOutcome>? = null
)

internal class RouterViewModel(private val repo: RouterRepository, private val discovery: LocalDiscovery) : ViewModel() {
    private val mutable = MutableStateFlow(RouterUiState())
    val state = mutable.asStateFlow()
    private var observation: Job? = null

    fun select(network: String?) {
        if (mutable.value.busy) return
        observation?.cancel()
        mutable.value = RouterUiState(network = network, loading = network != null)
        if (network == null) return
        observation = viewModelScope.launch {
            try {
                repo.observe(network).collect { rows ->
                    mutable.update { it.copy(routers = rows, loading = false, readError = false) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.update { it.copy(loading = false, readError = true) } }
        }
    }

    fun save(id: String?, label: String, host: String, port: String) {
        val network = mutable.value.network ?: return
        if (mutable.value.busy) return
        val record = RouterInput.parse(network, id, label, host, port)
        if (record == null) { mutable.update { it.copy(invalid = true, write = null) }; return }
        operation {
            val result = repo.save(record, id != null)
            mutable.update { it.copy(write = result, probe = null, monitoring = null, previous = null, hotspot = null, catalog = null, auxiliary = null) }
        }
    }
    fun remove(record: RouterRecord) = operation {
        mutable.update { it.copy(write = repo.remove(record), probe = null, monitoring = null, previous = null, hotspot = null, catalog = null, auxiliary = null) }
    }
    fun check(record: RouterRecord, username: String, password: String, remember: Boolean) = operation {
        val result = repo.check(record, username, password, remember)
        mutable.update { it.copy(probe = record.id.toString() to result, auxiliary = null, catalog = null, hotspot = null, monitoring = null, previous = null) }
    }
    fun monitor(record: RouterRecord) = operation {
        val old = (mutable.value.monitoring as? MonitoringResult.Ready)?.snapshot
        mutable.update { it.copy(monitoring = null, previous = null, hotspot = null, catalog = null, auxiliary = null) }
        val result = repo.monitor(record)
        mutable.update { it.copy(monitoring = result, previous = old?.takeIf { it.router == record }) }
    }
    fun hotspot(record: RouterRecord, action: HotspotAction) = operation {
        if (record.networkId.toString() != mutable.value.network) return@operation
        mutable.update { it.copy(hotspot = null, monitoring = null, previous = null, catalog = null, auxiliary = null) }
        val result = repo.hotspot(record, action)
        mutable.update { it.copy(hotspot = record to result) }
    }
    fun catalog(record: RouterRecord, kind: CatalogKind) = operation {
        if (record.networkId.toString() != mutable.value.network) return@operation
        mutable.update { it.copy(catalog = null, hotspot = null, monitoring = null, previous = null, auxiliary = null) }
        val result = repo.catalog(record, kind)
        mutable.update { it.copy(catalog = record to result) }
    }
    fun auxiliary(record: RouterRecord, action: AuxiliaryAction) = operation {
        if(record.networkId.toString()!=mutable.value.network) return@operation
        mutable.update { it.copy(auxiliary=null,hotspot=null,monitoring=null,previous=null) }
        val result=repo.auxiliary(record,action)
        val keep=action is AuxiliaryAction.ListBackups || action is AuxiliaryAction.Backup || action is AuxiliaryAction.Preview || action is AuxiliaryAction.Download || action is AuxiliaryAction.FindBackups || action is AuxiliaryAction.SftpDownload || action is AuxiliaryAction.BinaryPreflight || action is AuxiliaryAction.ReconcileBinary || action is AuxiliaryAction.InspectJournal || action is AuxiliaryAction.ReviewJournal || result is AuxiliaryOutcome.JournalBlocked || result==AuxiliaryOutcome.JournalFailed
        mutable.update { it.copy(auxiliary=record to result,catalog=if(keep) it.catalog else null) }
    }
    fun discover() = operation {
        mutable.update { it.copy(discovery = null) }
        val result = discovery.listen()
        mutable.update { it.copy(discovery = result) }
    }
    private fun operation(block: suspend () -> Unit) {
        if (mutable.value.busy || mutable.value.network == null) return
        mutable.update { it.copy(busy = true, invalid = false, write = null) }
        viewModelScope.launch {
            try { block() } finally { mutable.update { it.copy(busy = false) } }
        }
    }
    companion object {
        fun factory(repo: RouterRepository, discovery: LocalDiscovery) = viewModelFactory {
            initializer { RouterViewModel(repo, discovery) }
        }
    }
}
