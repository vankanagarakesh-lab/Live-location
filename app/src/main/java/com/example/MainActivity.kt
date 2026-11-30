package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.data.LiveLocateRepository
import com.example.location.LiveLocationService
import com.example.ui.screens.LiveLocateApp
import com.example.ui.theme.LiveLocateTheme

class MainActivity : ComponentActivity() {

    private var pendingDeepLinkToken by mutableStateOf<String?>(null)
    private var openShareTabRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        setContent {
            LiveLocateTheme {
                LiveLocateApp(
                    pendingDeepLinkToken = pendingDeepLinkToken,
                    openShareTabRequested = openShareTabRequested,
                    onDeepLinkConsumed = { pendingDeepLinkToken = null },
                    onShareTabHandled = { openShareTabRequested = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(LiveLocationService.EXTRA_OPEN_SHARE_TAB, false)) {
            openShareTabRequested = true
        }
        val data = intent.data ?: return
        val raw = data.toString()
        val token = LiveLocateRepository.extractTokenFromInput(raw)
        if (token.length >= 12) {
            pendingDeepLinkToken = token
        }
    }
}
