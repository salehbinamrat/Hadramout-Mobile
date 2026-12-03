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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun AuxiliaryStatus(outcome: AuxiliaryOutcome?) {
    when(outcome) {
        AuxiliaryOutcome.Verified -> Text(stringResource(R.string.hs_verified))
        AuxiliaryOutcome.Unknown -> Text(stringResource(R.string.hs_unknown),color=MaterialTheme.colorScheme.error)
        AuxiliaryOutcome.Invalid -> Text(stringResource(R.string.hs_invalid))
        AuxiliaryOutcome.Stale -> Text(stringResource(R.string.hs_stale))
        AuxiliaryOutcome.Unavailable -> Text(stringResource(R.string.catalog_unavailable))
        AuxiliaryOutcome.JournalFailed -> Text(stringResource(R.string.portal_journal_failed),color=MaterialTheme.colorScheme.error)
        is AuxiliaryOutcome.BinaryPreflightReady -> {
            Text(stringResource(R.string.binary_preflight_ready,outcome.path))
            Text(stringResource(R.string.portal_journal_expected_size,outcome.intent.size))
            SelectionContainer { Text("SHA-256: "+outcome.intent.digest) }
            Text(stringResource(R.string.binary_preflight_notice))
        }
        is AuxiliaryOutcome.BinaryReconciled -> Unit // displayed in PortalJournalPanel
        is AuxiliaryOutcome.JournalStatus -> Unit // displayed in PortalJournalPanel
        is AuxiliaryOutcome.JournalBlocked -> Text(stringResource(R.string.portal_journal_blocked,outcome.path),color=MaterialTheme.colorScheme.error)
        AuxiliaryOutcome.BackupFailed -> Text(stringResource(R.string.aux_backup_failed),color=MaterialTheme.colorScheme.error)
        is AuxiliaryOutcome.BackedUp -> SelectionContainer { Text(stringResource(R.string.aux_backup_id,outcome.id)) }
        is AuxiliaryOutcome.FileVerified -> SelectionContainer { Text(stringResource(R.string.aux_file_verified,outcome.backupId)) }
        is AuxiliaryOutcome.Backups -> {
            Text(stringResource(R.string.aux_backup_count,outcome.ids.size))
            SelectionContainer { Text(outcome.ids.joinToString("\n")) }
        }
        is AuxiliaryOutcome.RemovedFile -> SelectionContainer { Text(stringResource(R.string.portal_removed,outcome.backupId)) }
        is AuxiliaryOutcome.RecoveryList -> {
            Text(stringResource(R.string.portal_recovery_count,outcome.path,outcome.ids.size,outcome.unreadable))
            SelectionContainer { Text(outcome.ids.joinToString("\n")) }
        }
        is AuxiliaryOutcome.Downloaded -> key(outcome) { PortalSaveDownload(outcome) }
        is AuxiliaryOutcome.Previewed -> Text(stringResource(R.string.aux_preview_ready))
        null -> Unit
    }
}
@Composable
internal fun AuxiliaryRowActions(router: RouterRecord, kind: CatalogKind, row: CatalogRow, preview: AuxiliaryOutcome.Previewed?, busy: Boolean, apply:(AuxiliaryAction)->Unit) {
    val current = preview?.takeIf { it.row == row }
    var mode by remember(row, current) { mutableIntStateOf(0) }
    var type by remember(row) { mutableStateOf(row.fields["type"].orEmpty()) }
    var text by remember(row, current) { mutableStateOf(current?.text.orEmpty()) }
    var backupId by remember(row, current) { mutableStateOf("") }
    var importing by remember(row,current) { mutableStateOf(false) }
    var importFailed by remember(row,current) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null && mode == 3 && current != null && !importing) {
            val expected = current
            importing=true
            importFailed=false
            scope.launch {
                try {
                    val loaded=withContext(Dispatchers.IO) {
                        try { context.contentResolver.openInputStream(uri)?.use { PortalText.readText(it,expected.maxBytes) } }
                        catch (_: java.io.IOException) { null }
                        catch (_: SecurityException) { null }
                    }
                    if(mode==3) {
                        if(loaded==null) importFailed=true else text=loaded
                    }
                } finally { importing=false }
            }
        }
    }
    when(kind) {
        CatalogKind.COOKIES -> TextButton(onClick={mode=1},enabled=!busy&&AuxiliaryValidation.mac(row.fields["mac-address"])) { Text(stringResource(R.string.aux_cookie_remove)) }
        CatalogKind.BINDINGS -> if(AuxiliaryValidation.binding(row)) {
            val disabled = AuxiliaryValidation.disabled(row.fields["disabled"])==true
            TextButton(onClick={mode=5},enabled=!busy){Text(stringResource(if(disabled) R.string.bind_enable else R.string.bind_disable))}
            TextButton(onClick={mode=2},enabled=!busy&&disabled){Text(stringResource(R.string.aux_binding_edit))}
            TextButton(onClick={mode=6},enabled=!busy&&disabled){Text(stringResource(R.string.bind_remove))}
            if(disabled && row.fields["type"]=="regular") BindingAddressEditor(router,row,busy,apply)
        }
        CatalogKind.PORTAL -> if(AuxiliaryValidation.file(row)) {
            TextButton(onClick={apply(AuxiliaryAction.Backup(row))},enabled=!busy){Text(stringResource(R.string.aux_backup))}
            TextButton(onClick={apply(AuxiliaryAction.ListBackups(row))},enabled=!busy){Text(stringResource(R.string.aux_list_backups))}
            TextButton(onClick={apply(AuxiliaryAction.Preview(row))},enabled=!busy){Text(stringResource(R.string.aux_preview))}
            if(current!=null) {
                Text(stringResource(R.string.aux_preview_size,current.text.toByteArray(Charsets.UTF_8).size))
                TextButton(onClick={text=current.text;mode=3},enabled=!busy){Text(stringResource(R.string.aux_replace))}
                TextButton(onClick={backupId="";mode=4},enabled=!busy&&current.backupIds.isNotEmpty()){Text(stringResource(R.string.aux_restore))}
                if(current.maxBytes==PortalText.MODERN_LIMIT && AuxiliaryValidation.customPath(row.title))
                    TextButton(onClick={mode=7},enabled=!busy){Text(stringResource(R.string.portal_remove))}
            }
        }
        else -> Unit
    }
    if(mode==0) return
    val valid=when(mode) {1->true;2->AuxiliaryValidation.type(type)&&type!=row.fields["type"];3->current!=null&&AuxiliaryValidation.text(text,current.maxBytes)&&text!=current.text&&!importing;4->current!=null&&backupId in current.backupIds;5->AuxiliaryValidation.binding(row);6->AuxiliaryValidation.binding(row)&&AuxiliaryValidation.disabled(row.fields["disabled"])==true;7->current!=null&&current.maxBytes==PortalText.MODERN_LIMIT&&AuxiliaryValidation.customPath(row.title);else->false}
    fun close(){if(!importing){mode=0;text="";backupId="";importFailed=false}}
    AlertDialog(onDismissRequest={close()},title={Text(stringResource(R.string.aux_confirm,router.label,row.title))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            when(mode){
                1->Text(stringResource(R.string.aux_cookie_warning))
                2->{
                    Text(stringResource(R.string.aux_binding_warning))
                    listOf("regular","blocked","bypassed").forEach { option ->
                        Row { RadioButton(type==option,{type=option}); Text(stringResource(when(option){"regular"->R.string.aux_regular;"blocked"->R.string.aux_blocked;else->R.string.aux_bypassed})) }
                    }
                }
                3->{
                    Text(stringResource(R.string.aux_replace_warning))
                    val limit=current?.maxBytes ?: PortalText.LEGACY_LIMIT
                    Text(stringResource(R.string.aux_text_limit,text.toByteArray(Charsets.UTF_8).size,limit))
                    OutlinedButton(onClick={picker.launch(arrayOf("text/*","application/json","application/javascript","application/octet-stream"))},enabled=!busy&&!importing){Text(stringResource(R.string.aux_import_text))}
                    if(importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(importFailed) Text(stringResource(R.string.aux_import_error),color=MaterialTheme.colorScheme.error)
                    OutlinedTextField(text,{if(it.length<=limit)text=it},label={Text(stringResource(R.string.aux_new_text))},enabled=!importing,modifier=Modifier.fillMaxWidth(),minLines=5,maxLines=12)
                }
                5->Text(stringResource(if(AuxiliaryValidation.disabled(row.fields["disabled"])==true) R.string.bind_enable_warning else R.string.bind_disable_warning))
                6->Text(stringResource(R.string.bind_remove_warning))
                7->Text(stringResource(R.string.portal_remove_warning))
                4->{
                    Text(stringResource(R.string.aux_restore_warning))
                    current?.backupIds?.forEach { id ->
                        Row { RadioButton(backupId==id,{backupId=id}); Text(id) }
                    }
                }
            }
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={
            when(mode){1->apply(AuxiliaryAction.RemoveCookie(row));2->apply(AuxiliaryAction.SetBindingType(row,type));3->current?.let { apply(AuxiliaryAction.Replace(row,text,it.digest)) };4->current?.let { apply(AuxiliaryAction.Restore(row,backupId,it.digest)) };5->apply(AuxiliaryAction.SetBindingEnabled(row,AuxiliaryValidation.disabled(row.fields["disabled"])==true));6->apply(AuxiliaryAction.RemoveBinding(row));7->current?.let { apply(AuxiliaryAction.RemoveFile(row,it.digest)) }}
            close()
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(enabled=!importing,onClick={close()}){Text(stringResource(R.string.cancel_action))}})
}
