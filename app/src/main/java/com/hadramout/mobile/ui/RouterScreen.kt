package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.DiscoveryResult
import com.hadramout.mobile.data.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun RouterScreen(networks: NetworkViewModel, routers: RouterViewModel) {
    val ns by networks.state.collectAsStateWithLifecycle()
    val state by routers.state.collectAsStateWithLifecycle()
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("8729") }
    var editing by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf<RouterRecord?>(null) }
    var deleting by remember { mutableStateOf<RouterRecord?>(null) }
    fun clearForm() { editing = null; label = ""; host = ""; port = "8729" }
    LaunchedEffect(state.network) { clearForm(); checking = null; deleting = null }
    LaunchedEffect(state.write, state.busy) { if (!state.busy && state.write == RouterWrite.SAVED) clearForm() }
    val busy = state.busy
    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(stringResource(R.string.dashboard), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.network_count, ns.networks.size))
            Text(stringResource(R.string.select_network))
        }
        items(ns.networks, key = { it.id }) { network ->
            OutlinedButton(onClick = { routers.select(network.id) }, enabled = !busy && state.network != network.id,
                modifier = Modifier.fillMaxWidth()) { Text(network.name) }
        }
        if (state.network != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.router_count, state.routers.size), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.no_live_totals))
                        Text(stringResource(R.string.router_form), style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(label, { label = it }, label = { Text(stringResource(R.string.router_label)) }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(host, { host = it }, label = { Text(stringResource(R.string.router_host)) }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(port, { port = it }, label = { Text(stringResource(R.string.router_port)) }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.tls_only))
                        if (editing != null) Text(stringResource(R.string.endpoint_change))
                        Button(onClick = { routers.save(editing, label, host, port) }, enabled = !busy) { Text(stringResource(R.string.save_router)) }
                        if (editing != null) TextButton(onClick = { clearForm() }, enabled = !busy) { Text(stringResource(R.string.cancel_action)) }
                        if (state.invalid) Text(stringResource(R.string.invalid_router), color = MaterialTheme.colorScheme.error)
                        state.write?.let { result -> Text(stringResource(when (result) {
                            RouterWrite.SAVED -> R.string.router_saved
                            RouterWrite.REMOVED -> R.string.router_removed
                            RouterWrite.DUPLICATE_OR_INVALID -> R.string.router_duplicate
                            RouterWrite.VAULT_ERROR -> R.string.vault_error
                            else -> R.string.storage_error
                        })) }
                    }
                }
            }
            if (busy || state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (state.readError) item { Text(stringResource(R.string.storage_error)); Button(onClick = { routers.select(state.network) }, enabled = !busy) { Text(stringResource(R.string.retry)) } }
            items(state.routers, key = { it.id.toString() }) { router ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(router.label, style = MaterialTheme.typography.titleMedium)
                        Text("${router.host}:${router.port}")
                        val probe = state.probe?.takeIf { it.first == router.id.toString() }?.second
                        Text(when (probe) {
                            is RouterProbe.Verified -> stringResource(R.string.probe_verified, probe.version)
                            is RouterProbe.Failed -> stringResource(when (probe.reason) {
                                ProbeFailure.TLS -> R.string.probe_tls
                                ProbeFailure.AUTH, ProbeFailure.CREDENTIALS -> R.string.probe_auth
                                ProbeFailure.TIMEOUT -> R.string.probe_timeout
                                ProbeFailure.VERSION -> R.string.probe_version
                                else -> R.string.probe_error
                            })
                            null -> stringResource(R.string.probe_unknown)
                        })
                        if (probe is RouterProbe.Verified && !probe.credentialsSaved) Text(stringResource(R.string.vault_error))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { checking = router }, enabled = !busy) { Text(stringResource(R.string.test_router)) }
                            TextButton(onClick = { editing = router.id.toString(); label = router.label; host = router.host; port = router.port.toString() }, enabled = !busy) { Text(stringResource(R.string.edit_router)) }
                            TextButton(onClick = { deleting = router }, enabled = !busy) { Text(stringResource(R.string.delete_router)) }
                        }
                        Button(onClick = { routers.monitor(router) }, enabled = !busy) { Text(stringResource(R.string.monitor_refresh)) }
                        HotspotPanel(router, state.hotspot?.takeIf { it.first == router }?.second, busy) { action ->
                            routers.hotspot(router, action)
                        }
                        CatalogPanel(router, state.catalog?.takeIf { it.first == router }?.second, state.auxiliary?.takeIf { it.first == router }?.second, busy,
                            load = { kind -> routers.catalog(router, kind) },
                            apply = { action -> routers.auxiliary(router,action) })
                        if ((state.monitoring as? MonitoringResult.Ready)?.snapshot?.router == router) {
                            MonitorSummary((state.monitoring as MonitoringResult.Ready).snapshot, state.previous)
                        }
                    }
                }
            }
            item {
                val failure = state.monitoring as? MonitoringResult.Failed
                if (failure != null) Text(stringResource(if (failure.reason == ProbeFailure.CREDENTIALS) R.string.monitor_credentials else R.string.monitor_failed), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.discover_router), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.discovery_explanation))
                Button(onClick = routers::discover, enabled = !busy) { Text(stringResource(R.string.start_discovery)) }
                when (val result = state.discovery) {
                    DiscoveryResult.Unavailable -> Text(stringResource(R.string.discovery_unavailable))
                    is DiscoveryResult.Found -> if (result.neighbors.isEmpty()) Text(stringResource(R.string.discovery_empty)) else result.neighbors.forEach { n ->
                        TextButton(onClick = { editing = null; label = n.identity; host = n.host; port = "8729" }, enabled = !busy) { Text("${n.identity} — ${n.host}") }
                    }
                    null -> Unit
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
    checking?.let { router ->
        var user by remember(router.id) { mutableStateOf("") }
        var password by remember(router.id) { mutableStateOf("") }
        var rememberCredentials by remember(router.id) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { checking = null }, title = { Text(stringResource(R.string.test_router)) },
            text = { Column {
                Text(router.label)
                Text(stringResource(R.string.use_saved_credentials))
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.router_user)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.router_password)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Row { Checkbox(rememberCredentials, { rememberCredentials = it }); Text(stringResource(R.string.remember_credentials)) }
            } },
            confirmButton = { TextButton(onClick = { routers.check(router, user, password, rememberCredentials); password = ""; checking = null }) { Text(stringResource(R.string.test_router)) } },
            dismissButton = { TextButton(onClick = { password = ""; checking = null }) { Text(stringResource(R.string.cancel_action)) } })
    }
    deleting?.let { router ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_router)) },
            text = { Text(stringResource(R.string.delete_local_confirm, router.label)) },
            confirmButton = { TextButton(onClick = { routers.remove(router); deleting = null }) { Text(stringResource(R.string.delete_router)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel_action)) } })
    }
}
