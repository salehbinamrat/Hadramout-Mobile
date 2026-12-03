package com.hadramout.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hadramout.mobile.R
import com.hadramout.mobile.core.router.*
import com.hadramout.mobile.domain.RouterRecord

@Composable
internal fun HotspotPanel(router: RouterRecord, outcome: HotspotOutcome?, busy: Boolean, submit: (HotspotAction) -> Unit) {
    var editing by remember(router.id) { mutableStateOf<ManagedUser?>(null) }
    var add by remember(router.id) { mutableStateOf(false) }
    var rate by remember(router.id) { mutableStateOf<ManagedProfile?>(null) }
    var disconnect by remember(router.id) { mutableStateOf<ActiveSession?>(null) }
    var page by remember(outcome) { mutableIntStateOf(0) }
    var query by remember(router.id) { mutableStateOf("") }
    Button(onClick = { submit(HotspotAction.ListAll) }, enabled = !busy) { Text(stringResource(R.string.hs_load)) }
    when (outcome) {
        HotspotOutcome.Verified -> Text(stringResource(R.string.hs_verified))
        HotspotOutcome.Unknown -> Text(stringResource(R.string.hs_unknown), color=MaterialTheme.colorScheme.error)
        HotspotOutcome.Stale -> Text(stringResource(R.string.hs_stale))
        HotspotOutcome.Invalid -> Text(stringResource(R.string.hs_invalid))
        HotspotOutcome.Unavailable -> Text(stringResource(R.string.monitor_credentials))
        is HotspotOutcome.Inventory -> {
            val inventory = outcome.value
            Text(stringResource(R.string.hs_profiles, inventory.profiles.size))
            inventory.profiles.take(50).forEach { p ->
                Text("${p.name} — ${p.rate.ifEmpty { stringResource(R.string.hs_no_limit) }}")
                TextButton(onClick={rate=p},enabled=!busy && HotspotValidation.rate(p.rate)) { Text(stringResource(R.string.hs_edit_rate)) }
            }
            Button(onClick={add=true},enabled=!busy && inventory.profiles.isNotEmpty()) { Text(stringResource(R.string.hs_add)) }
            OutlinedTextField(query,{query=it;page=0},label={Text(stringResource(R.string.user_search))},singleLine=true,modifier=Modifier.fillMaxWidth())
            val rows=remember(inventory,query){inventory.users.filter{it.name.contains(query,ignoreCase=true)}.sortedBy{it.name}}
            Text(stringResource(R.string.user_count,rows.size,inventory.users.size))
            rows.drop(page*50).take(50).forEach { u ->
                Text("${u.name} — ${u.profile}")
                Text(stringResource(R.string.user_state,stringResource(if(u.disabled) R.string.user_disabled else R.string.user_enabled)))
                TextButton(onClick={editing=u},enabled=!busy) {Text(stringResource(R.string.edit_router))}
            }
            Row {
                TextButton(onClick={page--},enabled=page>0){Text(stringResource(R.string.page_previous))}
                TextButton(onClick={page++},enabled=(page+1)*50<rows.size){Text(stringResource(R.string.page_next))}
            }
            Text(stringResource(R.string.hs_sessions,inventory.sessions.size))
            inventory.sessions.take(50).forEach { s ->
                Text("${s.user} — ${s.address}")
                TextButton(onClick={disconnect=s},enabled=!busy){Text(stringResource(R.string.hs_disconnect))}
            }
            if (inventory.sessions.size>50 || inventory.profiles.size>50) Text(stringResource(R.string.hs_cap))
            if (add || editing!=null) {
                val user=editing
                var name by remember(user,add){mutableStateOf(user?.name.orEmpty())}
                var password by remember(user,add){mutableStateOf("")}
                var selected by remember(user,add){mutableStateOf(inventory.profiles.firstOrNull{it.name==user?.profile} ?: if(user==null) inventory.profiles.firstOrNull() else null)}
                var seconds by remember(user,add){mutableStateOf(if(user==null) "0" else HotspotValidation.seconds(user.uptimeLimit)?.toString().orEmpty())}
                var bytes by remember(user,add){mutableStateOf(user?.bytesLimit?.toString() ?: "0")}
                var disabled by remember(user,add){mutableStateOf(user?.disabled ?: false)}
                val s=seconds.toLongOrNull()
                val b=bytes.toLongOrNull()
                val valid=selected!=null && s!=null && b!=null && HotspotValidation.limits(s,b) && (user!=null || HotspotValidation.name(name) && password.length in 1..128 && password.none{it.isISOControl()})
                AlertDialog(onDismissRequest={add=false;editing=null;password=""},title={Text(stringResource(R.string.hs_confirm_user,router.label))},
                    text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(stringResource(R.string.hs_warning))
                        OutlinedTextField(name,{name=it},label={Text(stringResource(R.string.router_user))},enabled=user==null,singleLine=true)
                        if(user==null) OutlinedTextField(password,{password=it},label={Text(stringResource(R.string.router_password))},visualTransformation=PasswordVisualTransformation(),singleLine=true)
                        Text(stringResource(R.string.hs_choose_profile))
                        inventory.profiles.take(100).forEach { p -> Row {RadioButton(selected==p,{selected=p});Text(p.name)} }
                        OutlinedTextField(seconds,{seconds=it},label={Text(stringResource(R.string.hs_seconds))},singleLine=true)
                        OutlinedTextField(bytes,{bytes=it},label={Text(stringResource(R.string.hs_bytes))},singleLine=true)
                        if(user!=null) Row {Checkbox(disabled,{disabled=it});Text(stringResource(R.string.user_disabled))}
                    }},confirmButton={TextButton(enabled=valid&&!busy,onClick={
                        val p=selected ?: return@TextButton
                        val sec=s ?: return@TextButton
                        val max=b ?: return@TextButton
                        submit(if(user==null) HotspotAction.AddUser(name,password,p,sec,max) else HotspotAction.EditUser(user,p,disabled,sec,max))
                        password="";add=false;editing=null
                    }){Text(stringResource(R.string.hs_apply))}},dismissButton={TextButton(onClick={password="";add=false;editing=null}){Text(stringResource(R.string.cancel_action))}})
            }
            rate?.let { p ->
                var value by remember(p){mutableStateOf(p.rate)}
                AlertDialog(onDismissRequest={rate=null},title={Text(stringResource(R.string.hs_confirm_rate,p.name,router.label))},
                    text={Column{Text(stringResource(R.string.hs_rate_warning));OutlinedTextField(value,{value=it},label={Text(stringResource(R.string.hs_rate_label))},singleLine=true)}},
                    confirmButton={TextButton(enabled=!busy&&HotspotValidation.rate(value),onClick={submit(HotspotAction.EditRate(p,value));rate=null}){Text(stringResource(R.string.hs_apply))}},
                    dismissButton={TextButton(onClick={rate=null}){Text(stringResource(R.string.cancel_action))}})
            }
            disconnect?.let { s ->
                AlertDialog(onDismissRequest={disconnect=null},title={Text(stringResource(R.string.hs_disconnect))},
                    text={Text(stringResource(R.string.hs_confirm_disconnect,s.user,s.address,router.label))},
                    confirmButton={TextButton(enabled=!busy,onClick={submit(HotspotAction.Disconnect(s));disconnect=null}){Text(stringResource(R.string.hs_apply))}},
                    dismissButton={TextButton(onClick={disconnect=null}){Text(stringResource(R.string.cancel_action))}})
            }
        }
        null -> Unit
    }
}
