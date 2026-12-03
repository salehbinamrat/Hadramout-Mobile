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
internal fun SftpReadDialog(router: RouterRecord,row: CatalogRow,busy: Boolean,apply: (AuxiliaryAction)->Unit) {
    var open by remember(router.id,row.id){mutableStateOf(false)}
    TextButton(onClick={open=true},enabled=!busy){Text(stringResource(R.string.sftp_read))}
    if(!open)return
    var port by remember { mutableStateOf("22") }
    var pin by remember { mutableStateOf("") }
    val parsed=port.toIntOrNull()
    AlertDialog(onDismissRequest={open=false},title={Text(stringResource(R.string.aux_confirm,router.label,row.title))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(stringResource(R.string.sftp_warning))
            OutlinedTextField(port,{if(it.length<=5)port=it},label={Text(stringResource(R.string.sftp_port))},singleLine=true)
            OutlinedTextField(pin,{if(it.length<=80)pin=it},label={Text(stringResource(R.string.sftp_pin))},singleLine=true)
        }},
        confirmButton={TextButton(enabled=!busy && parsed!=null && SftpPolicy.eligible(row,parsed,pin.trim()),onClick={
            val value=parsed ?: return@TextButton
            apply(AuxiliaryAction.SftpDownload(row,value,pin.trim()));open=false
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={open=false}){Text(stringResource(R.string.cancel_action))}})
}
