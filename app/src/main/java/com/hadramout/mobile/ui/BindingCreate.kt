package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun BindingCreate(router: RouterRecord, busy: Boolean, apply: (AuxiliaryAction)->Unit) {
    var open by remember(router.id){mutableStateOf(false)}
    TextButton(onClick={open=true},enabled=!busy){Text(stringResource(R.string.bind_create))}
    if(!open)return
    var address by remember{mutableStateOf("")}
    var mac by remember{mutableStateOf("")}
    var server by remember{mutableStateOf("")}
    val valid=AuxiliaryValidation.addBinding(address.trim(),mac.trim(),server.trim())
    AlertDialog(onDismissRequest={open=false},title={Text(stringResource(R.string.bind_create_on,router.label))},
        text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(stringResource(R.string.bind_create_warning))
            OutlinedTextField(address,{address=it},label={Text(stringResource(R.string.catalog_address))},singleLine=true)
            OutlinedTextField(mac,{mac=it},label={Text(stringResource(R.string.catalog_mac))},singleLine=true)
            OutlinedTextField(server,{server=it},label={Text(stringResource(R.string.catalog_server))},singleLine=true)
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={apply(AuxiliaryAction.AddBinding(address.trim(),mac.trim(),server.trim()));open=false}){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={open=false}){Text(stringResource(R.string.cancel_action))}})
}
