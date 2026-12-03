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
internal fun CatalogPanel(router: RouterRecord, result: CatalogResult?, auxiliary: AuxiliaryOutcome?, busy: Boolean, load: (CatalogKind)->Unit, apply: (AuxiliaryAction)->Unit) {
    var expanded by remember(router.id) { mutableStateOf(false) }
    var query by remember(result) { mutableStateOf("") }
    var page by remember(result) { mutableIntStateOf(0) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(if(expanded) R.string.catalog_hide else R.string.catalog_open))
    }
    if (!expanded) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.aux_scope))
        AuxiliaryStatus(auxiliary)
        PortalJournalPanel(router,auxiliary,busy,apply)
        CatalogKind.entries.forEach { kind ->
            OutlinedButton(onClick = { load(kind) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(catalogTitle(kind)))
            }
        }
        when(result) {
            CatalogResult.Unavailable -> Text(stringResource(R.string.catalog_unavailable),color=MaterialTheme.colorScheme.error)
            CatalogResult.Unsupported -> Text(stringResource(R.string.catalog_unsupported))
            is CatalogResult.Ready -> {
                Text(stringResource(catalogTitle(result.kind)),style=MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.catalog_version,result.version))
                if(result.kind==CatalogKind.PORTAL) BinaryPreflightDialog(router,busy,apply)
                if(result.kind==CatalogKind.BINDINGS) BindingCreate(router,busy,apply)
                if(result.kind==CatalogKind.PORTAL && PortalText.limit(result.version)==PortalText.MODERN_LIMIT) PortalCreate(router,busy,auxiliary as? AuxiliaryOutcome.RecoveryList,apply)
                OutlinedTextField(query,{query=it;page=0},label={Text(stringResource(R.string.user_search))},singleLine=true,modifier=Modifier.fillMaxWidth())
                val filtered = remember(result,query) { result.rows.filter { it.title.contains(query.trim(),ignoreCase=true) }.sortedBy { it.title } }
                Text(stringResource(R.string.user_count,filtered.size,result.rows.size))
                if(filtered.isEmpty()) Text(stringResource(R.string.catalog_empty))
                filtered.drop(page*50).take(50).forEach { row ->
                    key(result.kind,row.id) {
                    HorizontalDivider()
                    Text(row.title,style=MaterialTheme.typography.bodyLarge)
                    row.fields.forEach { (key,value) ->
                        Text("${stringResource(fieldTitle(key))}: ${value.ifEmpty { stringResource(R.string.catalog_blank) }}")
                    }
                    if(result.kind==CatalogKind.PORTAL && PortalDownload.eligibleForVersion(row,PortalText.limit(result.version))) {
                        TextButton(onClick={apply(AuxiliaryAction.Download(row))},enabled=!busy) { Text(stringResource(R.string.portal_download)) }
                    }
                    if(result.kind==CatalogKind.PORTAL && PortalDownload.eligible(row) && SftpPolicy.path(row.title)) {
                        SftpReadDialog(router,row,busy,apply)
                    }
                    AuxiliaryRowActions(router,result.kind,row,auxiliary as? AuxiliaryOutcome.Previewed,busy,apply)
                    }
                }
                Row {
                    TextButton(onClick={page--},enabled=page>0){Text(stringResource(R.string.page_previous))}
                    TextButton(onClick={page++},enabled=(page+1)*50<filtered.size){Text(stringResource(R.string.page_next))}
                }
            }
            null -> Unit
        }
    }
}

private fun catalogTitle(kind: CatalogKind): Int = when(kind) {
    CatalogKind.COOKIES -> R.string.catalog_cookies
    CatalogKind.BINDINGS -> R.string.catalog_bindings
    CatalogKind.PORTAL -> R.string.catalog_portal
    CatalogKind.UM_USERS -> R.string.catalog_um_users
    CatalogKind.UM_PROFILES -> R.string.catalog_um_profiles
    CatalogKind.UM_SESSIONS -> R.string.catalog_um_sessions
    CatalogKind.UM_ASSIGNMENTS -> R.string.catalog_um_assignments
}
private fun fieldTitle(key: String): Int = when(key) {
    "address" -> R.string.catalog_address
    "to-address" -> R.string.catalog_to_address
    "mac-address" -> R.string.catalog_mac
    "domain" -> R.string.catalog_domain
    "expires-in" -> R.string.catalog_expires
    "server" -> R.string.catalog_server
    "type" -> R.string.catalog_type
    "disabled" -> R.string.user_disabled
    "dynamic" -> R.string.aux_dynamic
    "size" -> R.string.catalog_size
    "customer","owner" -> R.string.catalog_owner
    "actual-profile","profile" -> R.string.catalog_profile
    "validity" -> R.string.catalog_validity
    "price" -> R.string.catalog_price
    "group" -> R.string.catalog_group
    "shared-users" -> R.string.catalog_shared
    "from-time" -> R.string.catalog_start
    "till-time","end-time" -> R.string.catalog_end
    "uptime" -> R.string.catalog_uptime
    "download" -> R.string.catalog_download
    "upload" -> R.string.catalog_upload
    "active" -> R.string.catalog_active
    "state","status" -> R.string.catalog_state
    "starts-when" -> R.string.catalog_starts
    else -> R.string.catalog_other
}
