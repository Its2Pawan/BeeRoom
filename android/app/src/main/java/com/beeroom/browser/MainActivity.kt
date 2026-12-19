package com.beeroom.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beeroom.browser.ui.AppViewModel
import com.beeroom.browser.ui.BeeRoomApp
import com.beeroom.browser.ui.BeeRoomTheme

/**
 * Entry point. Manual navigation state lives in [AppViewModel]
 * (sealed Screen routes); the whole app themes live from
 * AppState.theme so the theme editor previews instantly.
 *
 * The Chromium engine is still null until the fork build is linked
 * (Phase 2, VPS) — BrowserScreen shows its honest placeholder and
 * there is deliberately NO WebView fallback.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incomingUrl = intent?.dataString
        setContent {
            val viewModel: AppViewModel = viewModel()
            val state by viewModel.state.collectAsState()
            BeeRoomTheme(settings = state.theme) {
                BeeRoomApp(viewModel = viewModel, engine = null)
            }
            // Deep link / default-browser intent: open once on first frame.
            androidx.compose.runtime.LaunchedEffect(incomingUrl) {
                if (!incomingUrl.isNullOrBlank()) viewModel.openUrl(incomingUrl)
            }
        }
    }
}
