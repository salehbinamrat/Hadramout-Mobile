package com.hadramout.mobile

import android.os.Bundle
import android.view.WindowManager
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hadramout.mobile.data.RouterRepository
import com.hadramout.mobile.core.router.CredentialVault
import com.hadramout.mobile.core.router.EncryptedPortalBackups
import com.hadramout.mobile.core.router.PortalMutationJournal
import com.hadramout.mobile.core.router.PrivatePortalJournalStore
import com.hadramout.mobile.core.router.LocalDiscovery
import com.hadramout.mobile.ui.RouterViewModel
import com.hadramout.mobile.ui.RouterScreen
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.hadramout.mobile.data.RoomNetworkRepository
import com.hadramout.mobile.data.local.HadramoutDatabase
import com.hadramout.mobile.ui.NetworkScreen
import com.hadramout.mobile.ui.NetworkViewModel
import com.hadramout.mobile.ui.theme.HadramoutTheme

class MainActivity : ComponentActivity() {
    private val model: NetworkViewModel by viewModels {
        NetworkViewModel.factory(RoomNetworkRepository(HadramoutDatabase.get(applicationContext).networks()))
    }

    private val routerModel: RouterViewModel by viewModels {
        RouterViewModel.factory(RouterRepository(HadramoutDatabase.get(applicationContext).routers(), CredentialVault(applicationContext), EncryptedPortalBackups(applicationContext), PortalMutationJournal(PrivatePortalJournalStore(applicationContext))), LocalDiscovery(applicationContext))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { HadramoutTheme {
            var routerPage by rememberSaveable { mutableStateOf(false) }
            Scaffold(bottomBar = {
                NavigationBar {
                    NavigationBarItem(!routerPage, { routerPage = false }, icon = { Text("▤") }, label = { Text(stringResource(R.string.local_networks)) })
                    NavigationBarItem(routerPage, { routerPage = true }, icon = { Text("◉") }, label = { Text(stringResource(R.string.dashboard)) })
                }
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    if (routerPage) RouterScreen(model, routerModel) else NetworkScreen(model)
                }
            }
        } }
    }
}
