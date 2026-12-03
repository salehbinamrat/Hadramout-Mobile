package com.hadramout.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.AuxiliaryOutcome
import com.hadramout.mobile.core.router.PortalDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PortalSaveDownload(file: AuxiliaryOutcome.Downloaded) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var writing by remember(file){mutableStateOf(false)}
    var confirm by remember(file){mutableStateOf(false)}
    var status by remember(file){mutableIntStateOf(0)}
    var comparing by remember(file){mutableStateOf(false)}
    var comparison by remember(file){mutableStateOf<PortalDownload.Comparison?>(null)}
    val comparePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null && !writing && !comparing) {
            comparing=true
            comparison=null
            scope.launch {
                try {
                    comparison=withContext(Dispatchers.IO) {
                        try {
                            context.contentResolver.openInputStream(uri)?.use { file.compare(it) }
                                ?: PortalDownload.Comparison.Unavailable
                        } catch(_: java.io.IOException) { PortalDownload.Comparison.Unavailable }
                        catch(_: SecurityException) { PortalDownload.Comparison.Unavailable }
                        catch(_: IllegalArgumentException) { PortalDownload.Comparison.Unavailable }
                    }
                } finally { comparing=false }
            }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if(uri!=null && !writing && !comparing) {
            writing=true
            status=0
            scope.launch {
                try {
                    status=withContext(Dispatchers.IO) {
                        try {
                            val out=context.contentResolver.openOutputStream(uri,"wt") ?: return@withContext 2
                            out.use { file.write(it) }
                            val verified=context.contentResolver.openInputStream(uri)?.use { file.matches(it) }==true
                            if(verified) 1 else 2
                        } catch(_: java.io.IOException) { 2 }
                        catch(_: SecurityException) { 2 }
                        catch(_: IllegalArgumentException) { 2 }
                    }
                } finally { writing=false }
            }
        }
    }
    Text(stringResource(R.string.portal_download_ready,file.path,file.size))
    SelectionContainer { Text("SHA-256: "+file.digest) }
    Button(onClick={confirm=true},enabled=!writing&&!comparing){Text(stringResource(R.string.portal_save_download))}
    OutlinedButton(onClick={comparePicker.launch(arrayOf("*/*"))},enabled=!writing&&!comparing) {
        Text(stringResource(R.string.portal_compare_local))
    }
    if(writing || comparing) CircularProgressIndicator()
    comparison?.let { result ->
        val message=when(result) {
            PortalDownload.Comparison.Exact -> R.string.portal_compare_exact
            PortalDownload.Comparison.LocalShorter -> R.string.portal_compare_local_shorter
            PortalDownload.Comparison.LocalLonger -> R.string.portal_compare_local_longer
            PortalDownload.Comparison.Different -> R.string.portal_compare_different
            PortalDownload.Comparison.Unavailable -> R.string.portal_compare_unavailable
        }
        Text(stringResource(message))
        Text(stringResource(R.string.portal_compare_notice))
    }
    if(status==1) Text(stringResource(R.string.portal_saved_verified))
    if(status==2) Text(stringResource(R.string.portal_save_unverified),color=MaterialTheme.colorScheme.error)
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(stringResource(R.string.portal_save_download))},
        text={Text(stringResource(R.string.portal_save_warning))},
        confirmButton={TextButton(onClick={confirm=false;picker.launch(file.path.substringAfterLast('/'))}){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={confirm=false}){Text(stringResource(R.string.cancel_action))}})
}
