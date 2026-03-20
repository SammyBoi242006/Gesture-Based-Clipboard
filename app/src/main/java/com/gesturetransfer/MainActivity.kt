package com.gesturetransfer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.gesturetransfer.service.GestureMonitorService
import com.gesturetransfer.ui.navigation.AppNavHost
import com.gesturetransfer.ui.theme.GestureTransferTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single-Activity architecture entry point.
 * All navigation is handled by Compose NavHost.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GestureTransferTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavHost()
                }
            }
        }
    }

    /**
     * Stop the background GestureMonitorService (and therefore release the camera)
     * when the user actually closes the app — but NOT on configuration changes.
     */
    override fun onDestroy() {
        if (isFinishing) {
            stopService(Intent(this, GestureMonitorService::class.java))
        }
        super.onDestroy()
    }
}
