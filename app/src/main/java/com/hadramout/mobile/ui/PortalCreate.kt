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
internal fun PortalCreate(router: RouterRecord,busy: Boolean,apply: (AuxiliaryAction)->Unit) {
    var mode by remember(router.id){mutableIntStateOf(0)}
    TextButton(onClick={mode=1},enabled=!busy){Text(stringResource(R.string.portal_create))}
    TextButton(onClick={mode=2},enabled=!busy){Text(stringResource(R.string.portal_recreate))}
    if(mode==0)return
    var path by remember(mode){mutableStateOf("")}
    var text by remember(mode){mutableStateOf("")}
    var id by remember(mode){mutableStateOf("")}
    val valid=AuxiliaryValidation.customPath(path.trim()) &&
        if(mode==1) AuxiliaryValidation.text(text,PortalText.MODERN_LIMIT) else AuxiliaryValidation.backupId(id.trim())
    fun close(){mode=0;text="";id=""}
    AlertDialog(onDismissRequest={close()},title={Text(stringResource(R.string.portal_create_on,router.label))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(stringResource(R.string.portal_create_warning))
            OutlinedTextField(path,{if(it.length<=512)path=it},label={Text(stringResource(R.string.portal_path))},singleLine=true,modifier=Modifier.fillMaxWidth())
            if(mode==1){
                Text(stringResource(R.string.aux_text_limit,text.toByteArray(Charsets.UTF_8).size,PortalText.MODERN_LIMIT))
                OutlinedTextField(text,{if(it.length<=PortalText.MODERN_LIMIT)text=it},label={Text(stringResource(R.string.aux_new_text))},minLines=4,maxLines=10,modifier=Modifier.fillMaxWidth())
            } else OutlinedTextField(id,{id=it},label={Text(stringResource(R.string.aux_backup_key))},singleLine=true)
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={
            apply(if(mode==1) AuxiliaryAction.CreateFile(path.trim(),text) else AuxiliaryAction.RecreateFile(path.trim(),id.trim()))
            close()
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={close()}){Text(stringResource(R.string.cancel_action))}})
}
