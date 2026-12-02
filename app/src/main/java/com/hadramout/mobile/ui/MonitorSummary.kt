package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.domain.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun MonitorSummary(snapshot: MonitoringSnapshot, previous: MonitoringSnapshot?) {
    val missing = stringResource(R.string.metric_unknown)
    val context = androidx.compose.ui.platform.LocalContext.current
    fun size(value: Long?) = value?.let { android.text.format.Formatter.formatFileSize(context, it) } ?: missing
    val res = snapshot.resources
    var query by remember(snapshot.router.id) { mutableStateOf("") }
    var descending by remember(snapshot.router.id) { mutableStateOf(false) }
    var page by remember(snapshot.sampledAt) { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        Text(stringResource(R.string.monitor_snapshot, DateFormat.getDateTimeInstance().format(Date(snapshot.sampledAt))), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.metric_cpu, res.cpu?.let { "$it%" } ?: missing))
        Text(stringResource(R.string.metric_memory, size(res.memory?.used), size(res.memory?.total)))
        Text(stringResource(R.string.metric_disk, size(res.disk?.used), size(res.disk?.total)))
        Text(stringResource(R.string.metric_uptime, res.uptime ?: missing))
        val temp = (snapshot.temperatures as? Section.Data)?.value.orEmpty()
        Text(stringResource(R.string.metric_temperature))
        if (temp.isEmpty()) Text(missing) else temp.take(16).forEach { Text("${it.label}: ${it.celsius} °C") }
        Text(stringResource(R.string.metric_ports), style = MaterialTheme.typography.titleMedium)
        val ports = (snapshot.ports as? Section.Data)?.value
        val oldPorts = (previous?.ports as? Section.Data)?.value?.associateBy { it.id }.orEmpty()
        if (ports == null) Text(missing) else {
            Text(stringResource(R.string.metric_port_count, ports.size))
            ports.take(50).forEach { port ->
                Text("${port.name} — ${when(port.running) { true -> stringResource(R.string.port_running); false -> stringResource(R.string.port_stopped); null -> missing }}")
                Text(stringResource(R.string.metric_counters, size(port.rx), size(port.tx)))
                val rate = if (previous != null && previous.router == snapshot.router) oldPorts[port.id]?.let {
                    MonitorParser.rate(it, port, snapshot.countersAt - previous.countersAt)
                } else null
                fun rateText(n: Double?) = n?.let { String.format(java.util.Locale.ROOT, "%.2f Mbps", it / 1_000_000) } ?: missing
                Text(stringResource(R.string.metric_rates, rateText(rate?.rxBits), rateText(rate?.txBits)))
            }
            if (ports.size > 50) Text(stringResource(R.string.metric_port_limit))
        }
        Text(stringResource(R.string.metric_hotspot), style = MaterialTheme.typography.titleMedium)
        val active = (snapshot.active as? Section.Data)?.value
        Text(stringResource(R.string.metric_sessions, active?.toString() ?: missing))
        val users = (snapshot.users as? Section.Data)?.value
        if (users == null) Text(missing) else {
            OutlinedTextField(query, { query = it; page = 0 }, label = { Text(stringResource(R.string.user_search)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { descending = !descending; page = 0 }) { Text(stringResource(if (descending) R.string.sort_desc else R.string.sort_asc)) }
            val filtered = remember(users, query, descending) { MonitorParser.filtered(users, query, descending) }
            Text(stringResource(R.string.user_count, filtered.size, users.size))
            filtered.drop(page * 50).take(50).forEach { user ->
                Text("${user.name} — ${user.profile ?: missing}", style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.user_state, when(user.disabled) { true -> stringResource(R.string.user_disabled); false -> stringResource(R.string.user_enabled); null -> missing }))
                Text(stringResource(R.string.metric_counters, size(user.rx), size(user.tx)))
            }
            Row {
                TextButton(onClick = { page-- }, enabled = page > 0) { Text(stringResource(R.string.page_previous)) }
                TextButton(onClick = { page++ }, enabled = (page + 1) * 50 < filtered.size) { Text(stringResource(R.string.page_next)) }
            }
        }
    }
}
