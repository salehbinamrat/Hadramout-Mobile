package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hadramout.mobile.R
import com.hadramout.mobile.domain.AddNetworkResult

@Composable
fun NetworkScreen(viewModel: NetworkViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(state.result) {
        if (state.result == AddNetworkResult.ADDED) name = ""
    }
    Scaffold { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.foundation_message))
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.local_networks), style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it; viewModel.clearResult() },
                            label = { Text(stringResource(R.string.network_name)) },
                            singleLine = true,
                            enabled = !state.saving,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = { viewModel.add(name) }, enabled = !state.saving && name.isNotBlank()) {
                            Text(stringResource(if (state.saving) R.string.saving else R.string.add_network))
                        }
                        state.result?.let { result ->
                            Text(stringResource(when (result) {
                                AddNetworkResult.ADDED -> R.string.network_added
                                AddNetworkResult.INVALID_NAME -> R.string.invalid_network
                                AddNetworkResult.DUPLICATE -> R.string.duplicate_network
                                AddNetworkResult.STORAGE_ERROR -> R.string.storage_error
                            }), color = if (result == AddNetworkResult.ADDED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            when {
                state.loading -> item { CircularProgressIndicator() }
                state.readError -> item {
                    Column {
                        Text(stringResource(R.string.storage_error), color = MaterialTheme.colorScheme.error)
                        Button(onClick = viewModel::refresh) { Text(stringResource(R.string.retry)) }
                    }
                }
                state.networks.isEmpty() -> item { Text(stringResource(R.string.no_networks)) }
                else -> items(state.networks, key = { it.id }) { network ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(network.name, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.not_configured))
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.local_only), modifier = Modifier.padding(bottom = 24.dp)) }
        }
    }
}
