package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun BindingAddressEditor(router: RouterRecord,row: CatalogRow,busy: Boolean,apply: (AuxiliaryAction)->Unit) {
    var open by remember(row){mutableStateOf(false)}
    TextButton(onClick={open=true},enabled=!busy){Text(stringResource(R.string.bind_edit_address))}
    if(!open)return
    var address by remember(row){mutableStateOf(row.fields["address"].orEmpty().removeSuffix("/32"))}
    var mac by remember(row){mutableStateOf(row.fields["mac-address"].orEmpty())}
    var server by remember(row){mutableStateOf(row.fields["server"].orEmpty())}
    var translated by remember(row){mutableStateOf(AuxiliaryValidation.translation(row.fields["to-address"]).orEmpty())}
    val valid=AuxiliaryValidation.editBinding(row,address.trim(),mac.trim(),server.trim(),translated.trim())
    AlertDialog(onDismissRequest={open=false},title={Text(stringResource(R.string.aux_confirm,router.label,row.title))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(stringResource(R.string.bind_edit_address_warning))
            OutlinedTextField(address,{address=it},label={Text(stringResource(R.string.catalog_address))},singleLine=true)
            OutlinedTextField(mac,{mac=it},label={Text(stringResource(R.string.catalog_mac))},singleLine=true)
            OutlinedTextField(server,{server=it},label={Text(stringResource(R.string.catalog_server))},singleLine=true)
            OutlinedTextField(translated,{translated=it},label={Text(stringResource(R.string.catalog_to_address))},singleLine=true)
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={
            apply(AuxiliaryAction.EditBinding(row,address.trim(),mac.trim(),server.trim(),translated.trim()))
            open=false
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={open=false}){Text(stringResource(R.string.cancel_action))}})
}
