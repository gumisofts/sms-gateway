package com.smsgateway.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.initializer
import com.smsgateway.app.service.KeepAlive
import com.smsgateway.app.ui.MainScreen
import com.smsgateway.app.ui.connect.ConnectViewModel
import com.smsgateway.app.ui.home.HomeViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container get() = (application as GatewayApp).container

    private val connectViewModel: ConnectViewModel by viewModels {
        viewModelFactory { initializer { ConnectViewModel(container) } }
    }
    private val homeViewModel: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel(container) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MainScreen(connectViewModel, homeViewModel) }
    }

    override fun onStart() {
        super.onStart()
        // Opening the app revives a gateway that was killed while switched on.
        lifecycleScope.launch { KeepAlive.ensureRunning(this@MainActivity) }
    }
}
