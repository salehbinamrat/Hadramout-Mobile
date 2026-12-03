package com.hadramout.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
internal fun PortalCreate(router: RouterRecord,busy: Boolean,recovery: AuxiliaryOutcome.RecoveryList?,apply: (AuxiliaryAction)->Unit) {
    var mode by remember(router.id){mutableIntStateOf(0)}
    TextButton(onClick={mode=1},enabled=!busy){Text(stringResource(R.string.portal_create))}
    TextButton(onClick={mode=2},enabled=!busy){Text(stringResource(R.string.portal_recreate))}
    if(mode==0)return
    var path by remember(mode){mutableStateOf("")}
    var text by remember(mode){mutableStateOf("")}
    var id by remember(mode){mutableStateOf("")}
    var importing by remember(mode){mutableStateOf(false)}
    var importFailed by remember(mode){mutableStateOf(false)}
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null && mode==1 && !importing) {
            importing=true
            importFailed=false
            scope.launch {
                try {
                    val loaded=withContext(Dispatchers.IO) {
                        try { context.contentResolver.openInputStream(uri)?.use { PortalText.readText(it,PortalText.MODERN_LIMIT) } }
                        catch (_: java.io.IOException) { null }
                        catch (_: SecurityException) { null }
                        catch (_: IllegalArgumentException) { null }
                    }
                    if(mode==1) {
                        if(loaded==null) importFailed=true else text=loaded
                    }
                } finally { importing=false }
            }
        }
    }
    val matching=recovery?.takeIf{it.path==path.trim()}
    val valid=AuxiliaryValidation.customPath(path.trim()) &&
        if(mode==1) !importing && AuxiliaryValidation.text(text,PortalText.MODERN_LIMIT) else AuxiliaryValidation.backupId(id.trim()) && (matching==null || id.trim() in matching.ids)
    fun close(){if(!importing){mode=0;text="";id="";importFailed=false}}
    AlertDialog(onDismissRequest={close()},title={Text(stringResource(R.string.portal_create_on,router.label))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(stringResource(R.string.portal_create_warning))
            OutlinedTextField(path,{if(it.length<=512){path=it;id=""}},enabled=!busy&&!importing,label={Text(stringResource(R.string.portal_path))},singleLine=true,modifier=Modifier.fillMaxWidth())
            if(mode==1){
                Text(stringResource(R.string.aux_text_limit,text.toByteArray(Charsets.UTF_8).size,PortalText.MODERN_LIMIT))
                OutlinedButton(onClick={picker.launch(arrayOf("text/*","application/json","application/javascript","application/octet-stream"))},enabled=!busy&&!importing){Text(stringResource(R.string.aux_import_text))}
                if(importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(importFailed) Text(stringResource(R.string.aux_import_error),color=MaterialTheme.colorScheme.error)
                OutlinedTextField(text,{if(it.length<=PortalText.MODERN_LIMIT)text=it},enabled=!importing,label={Text(stringResource(R.string.aux_new_text))},minLines=4,maxLines=10,modifier=Modifier.fillMaxWidth())
            } else {
                OutlinedButton(onClick={apply(AuxiliaryAction.FindBackups(path.trim()))},enabled=!busy&&AuxiliaryValidation.customPath(path.trim())){Text(stringResource(R.string.portal_find_backups))}
                if(matching!=null) {
                    Text(stringResource(R.string.portal_recovery_count,matching.path,matching.ids.size,matching.unreadable))
                    matching.ids.forEach { backup -> Row { RadioButton(id==backup,{id=backup},enabled=!busy); Text(backup) } }
                }
                OutlinedTextField(id,{id=it},label={Text(stringResource(R.string.aux_backup_key))},enabled=!busy,singleLine=true)
            }
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={
            apply(if(mode==1) AuxiliaryAction.CreateFile(path.trim(),text) else AuxiliaryAction.RecreateFile(path.trim(),id.trim()))
            close()
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(enabled=!importing,onClick={close()}){Text(stringResource(R.string.cancel_action))}})
}
