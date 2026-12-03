package com.hadramout.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BinaryPreflightDialog(router:RouterRecord,busy:Boolean,apply:(AuxiliaryAction)->Unit) {
    var open by remember(router){mutableStateOf(false)}
    TextButton(enabled=!busy,onClick={open=true}){Text(stringResource(R.string.binary_preflight_open))}
    if(!open)return
    var path by remember{mutableStateOf("")}
    var payload by remember{mutableStateOf<PreparedPortalBinary?>(null)}
    var importing by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri ->
        if(uri!=null && !importing) {
            importing=true;failed=false;payload=null
            scope.launch {
                try {
                    payload=withContext(Dispatchers.IO) {
                        try {context.contentResolver.openInputStream(uri)?.use(PreparedPortalBinary::read)}
                        catch(_:java.io.IOException){null}
                        catch(_:SecurityException){null}
                        catch(_:IllegalArgumentException){null}
                    }
                    failed=payload==null
                } finally {importing=false}
            }
        }
    }
    val target=path.trim()
    val selected=payload
    AlertDialog(onDismissRequest={if(!importing)open=false},title={Text(stringResource(R.string.binary_preflight_open))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(router.label)
            Text(stringResource(R.string.binary_preflight_notice))
            Text(stringResource(R.string.binary_preflight_path_hint))
            OutlinedTextField(path,{if(it.length<=512)path=it},label={Text(stringResource(R.string.portal_path))},enabled=!busy&&!importing,singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedButton(onClick={picker.launch(arrayOf("*/*"))},enabled=!busy&&!importing){Text(stringResource(R.string.binary_preflight_pick))}
            if(importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failed) Text(stringResource(R.string.binary_preflight_import_failed),color=MaterialTheme.colorScheme.error)
            selected?.let {
                Text(stringResource(R.string.portal_journal_expected_size,it.intent.size))
                SelectionContainer {Text("SHA-256: "+it.intent.digest)}
            }
        }},
        confirmButton={TextButton(enabled=!busy&&!importing&&selected!=null&&PortalBinaryPolicy.path(target),onClick={
            val file=selected ?: return@TextButton
            apply(AuxiliaryAction.BinaryPreflight(target,file))
            payload=null;open=false
        }){Text(stringResource(R.string.binary_preflight_check))}},
        dismissButton={TextButton(enabled=!importing,onClick={payload=null;open=false}){Text(stringResource(R.string.cancel_action))}})
}
