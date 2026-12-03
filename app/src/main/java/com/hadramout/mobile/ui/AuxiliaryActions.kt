package com.hadramout.mobile.ui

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
        AuxiliaryOutcome.BackupFailed -> Text(stringResource(R.string.aux_backup_failed),color=MaterialTheme.colorScheme.error)
        is AuxiliaryOutcome.BackedUp -> SelectionContainer { Text(stringResource(R.string.aux_backup_id,outcome.id)) }
        is AuxiliaryOutcome.FileVerified -> SelectionContainer { Text(stringResource(R.string.aux_file_verified,outcome.backupId)) }
        is AuxiliaryOutcome.Backups -> {
            Text(stringResource(R.string.aux_backup_count,outcome.ids.size))
            SelectionContainer { Text(outcome.ids.joinToString("\n")) }
        }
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
            }
        }
        else -> Unit
    }
    if(mode==0) return
    val valid=when(mode) {1->true;2->AuxiliaryValidation.type(type)&&type!=row.fields["type"];3->current!=null&&AuxiliaryValidation.text(text)&&text!=current.text;4->current!=null&&backupId in current.backupIds;5->AuxiliaryValidation.binding(row);6->AuxiliaryValidation.binding(row)&&AuxiliaryValidation.disabled(row.fields["disabled"])==true;else->false}
    fun close(){mode=0;text="";backupId=""}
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
                    OutlinedTextField(text,{if(it.length<=4096)text=it},label={Text(stringResource(R.string.aux_new_text))},modifier=Modifier.fillMaxWidth(),minLines=5)
                }
                5->Text(stringResource(if(AuxiliaryValidation.disabled(row.fields["disabled"])==true) R.string.bind_enable_warning else R.string.bind_disable_warning))
                6->Text(stringResource(R.string.bind_remove_warning))
                4->{
                    Text(stringResource(R.string.aux_restore_warning))
                    current?.backupIds?.forEach { id ->
                        Row { RadioButton(backupId==id,{backupId=id}); Text(id) }
                    }
                }
            }
        }},
        confirmButton={TextButton(enabled=valid&&!busy,onClick={
            when(mode){1->apply(AuxiliaryAction.RemoveCookie(row));2->apply(AuxiliaryAction.SetBindingType(row,type));3->current?.let { apply(AuxiliaryAction.Replace(row,text,it.digest)) };4->current?.let { apply(AuxiliaryAction.Restore(row,backupId,it.digest)) };5->apply(AuxiliaryAction.SetBindingEnabled(row,AuxiliaryValidation.disabled(row.fields["disabled"])==true));6->apply(AuxiliaryAction.RemoveBinding(row))}
            close()
        }){Text(stringResource(R.string.hs_apply))}},
        dismissButton={TextButton(onClick={close()}){Text(stringResource(R.string.cancel_action))}})
}
