package com.sautidesk.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sautidesk.auth.AuthScreen
import com.sautidesk.dashboard.DashboardScreen
import com.sautidesk.designsystem.SautiDeskTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val api = (application as SautiDeskApplication).api
        setContent {
            SautiDeskTheme {
                val signedIn by api.signedIn.collectAsStateWithLifecycle()
                if (signedIn) DashboardScreen(api) else AuthScreen(api)
            }
        }
    }
}
