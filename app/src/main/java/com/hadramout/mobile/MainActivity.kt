package com.hadramout.mobile

import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HadramoutTheme { NetworkScreen(model) } }
    }
}
