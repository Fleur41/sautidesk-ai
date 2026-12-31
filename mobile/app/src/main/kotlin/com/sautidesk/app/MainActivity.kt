package com.sautidesk.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sautidesk.auth.AuthScreen
import com.sautidesk.designsystem.SautiDeskTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** The screen a tapped notification is about, until it is shown. */
    private val asked = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Not when the screen is only rebuilt, or the app is reopened from the recent ones.
        val again = savedInstanceState != null ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!again) asked.value = intent.askedScreen()
        val api = (application as SautiDeskApplication).api
        setContent {
            SautiDeskTheme {
                val signedIn by api.signedIn.collectAsStateWithLifecycle()
                val screen by asked.collectAsStateWithLifecycle()
                if (signedIn) MainScreen(api, screen) { asked.value = null } else AuthScreen(api)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.askedScreen()?.let { asked.value = it }
    }
}
