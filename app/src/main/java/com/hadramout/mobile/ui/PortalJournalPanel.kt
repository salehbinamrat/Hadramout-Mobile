package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun PortalJournalPanel(router:RouterRecord,outcome:AuxiliaryOutcome?,busy:Boolean,apply:(AuxiliaryAction)->Unit) {
    var expanded by remember(router.id){mutableStateOf(false)}
    var path by remember(router.id){mutableStateOf("")}
    val status=when(outcome) {
        is AuxiliaryOutcome.JournalStatus -> outcome
        is AuxiliaryOutcome.JournalBlocked -> AuxiliaryOutcome.JournalStatus(outcome.path,outcome.entry)
        is AuxiliaryOutcome.BinaryReconciled -> AuxiliaryOutcome.JournalStatus(outcome.path,outcome.entry)
        else -> null
    }
    var confirm by remember(router.id,status?.entry?.id){mutableStateOf(false)}
    var reconcile by remember(router.id,status?.entry?.id){mutableStateOf(false)}
    TextButton(onClick={expanded=!expanded},enabled=!busy){Text(stringResource(R.string.portal_journal_open))}
    if(!expanded && status==null)return
    val target=path.trim()
    OutlinedTextField(path,{if(it.length<=512)path=it},label={Text(stringResource(R.string.portal_path))},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)
    OutlinedButton(onClick={apply(AuxiliaryAction.InspectJournal(target))},enabled=!busy&&PortalMutationJournal.pathValid(target)){
        Text(stringResource(R.string.portal_journal_inspect))
    }
    if(status!=null) {
        Text(status.path)
        val entry=status.entry
        if(entry==null) Text(stringResource(R.string.portal_journal_empty))
        else {
            val state=when(entry.state) {
                PortalMutationState.Pending -> R.string.portal_journal_pending
                PortalMutationState.Uncertain -> R.string.portal_journal_uncertain
                PortalMutationState.Verified -> R.string.portal_journal_verified
                PortalMutationState.Refused -> R.string.portal_journal_refused
                PortalMutationState.Reviewed -> R.string.portal_journal_reviewed
            }
            val operation=when(entry.operation) {
                PortalOperation.Create -> R.string.portal_create
                PortalOperation.Recreate -> R.string.portal_recreate
                PortalOperation.Replace -> R.string.portal_journal_replace
                PortalOperation.Restore -> R.string.portal_journal_restore
                PortalOperation.Remove -> R.string.portal_journal_remove
                PortalOperation.BinaryCreate -> R.string.portal_journal_binary_create
            }
            Text(stringResource(operation))
            Text(stringResource(state))
            Text(entry.id)
            entry.intent?.let {
                Text(stringResource(R.string.portal_journal_expected_size,it.size))
                androidx.compose.foundation.text.selection.SelectionContainer { Text("SHA-256: "+it.digest) }
            }
            if(entry.operation==PortalOperation.BinaryCreate && entry.intent==null)
                Text(stringResource(R.string.portal_journal_legacy_intent))
            Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.startedAt)))
            if(outcome is AuxiliaryOutcome.BinaryReconciled && outcome.entry==entry) {
                val result=when(outcome.comparison) {
                    PortalBinaryIntent.Comparison.Exact -> R.string.binary_reconcile_exact
                    PortalBinaryIntent.Comparison.Shorter -> R.string.binary_reconcile_shorter
                    PortalBinaryIntent.Comparison.Longer -> R.string.binary_reconcile_longer
                    PortalBinaryIntent.Comparison.Different -> R.string.binary_reconcile_different
                    PortalBinaryIntent.Comparison.Unavailable -> R.string.binary_reconcile_unavailable
                }
                Text(stringResource(result))
                Text(stringResource(R.string.binary_reconcile_observed,outcome.observed.size))
                androidx.compose.foundation.text.selection.SelectionContainer {Text("SHA-256: "+outcome.observed.digest)}
                Text(stringResource(R.string.binary_reconcile_notice))
            }
            if(PortalMutationJournal.blocked(entry)) {
                if(entry.operation==PortalOperation.BinaryCreate && entry.intent?.valid()==true && PortalBinaryPolicy.path(status.path)) {
                    OutlinedButton(onClick={reconcile=true},enabled=!busy){Text(stringResource(R.string.binary_reconcile_open))}
                    if(reconcile) {
                        var port by remember{mutableStateOf("22")}
                        var pin by remember{mutableStateOf("")}
                        val parsed=port.toIntOrNull()
                        AlertDialog(onDismissRequest={reconcile=false},title={Text(stringResource(R.string.binary_reconcile_open))},
                            text={Column {
                                Text(stringResource(R.string.binary_reconcile_notice))
                                Text(stringResource(R.string.sftp_warning))
                                OutlinedTextField(port,{if(it.length<=5)port=it},label={Text(stringResource(R.string.sftp_port))},singleLine=true)
                                OutlinedTextField(pin,{if(it.length<=80)pin=it},label={Text(stringResource(R.string.sftp_pin))},singleLine=true)
                            }},
                            confirmButton={TextButton(enabled=!busy && parsed!=null && parsed in 1..65535 && SftpPolicy.validPin(pin.trim()),onClick={
                                val value=parsed ?: return@TextButton
                                reconcile=false
                                apply(AuxiliaryAction.ReconcileBinary(status.path,entry.id,value,pin.trim()))
                            }){Text(stringResource(R.string.hs_apply))}},
                            dismissButton={TextButton(onClick={reconcile=false}){Text(stringResource(R.string.cancel_action))}})
                    }
                }
                OutlinedButton(onClick={confirm=true},enabled=!busy){Text(stringResource(R.string.portal_journal_review))}
                if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(stringResource(R.string.portal_journal_review))},
                    text={Text(stringResource(R.string.portal_journal_review_warning,status.path))},
                    confirmButton={TextButton(onClick={confirm=false;apply(AuxiliaryAction.ReviewJournal(status.path,entry.id))}){Text(stringResource(R.string.hs_apply))}},
                    dismissButton={TextButton(onClick={confirm=false}){Text(stringResource(R.string.cancel_action))}})
            }
        }
    }
}
