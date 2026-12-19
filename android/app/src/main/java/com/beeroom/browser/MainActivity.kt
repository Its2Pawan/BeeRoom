package com.beeroom.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.beeroom.browser.core.EngineMode
import com.beeroom.browser.engine.LightEngine
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beeroom.browser.ui.AppViewModel
import com.beeroom.browser.ui.BeeRoomApp
import com.beeroom.browser.ui.BeeRoomTheme

/**
 * Entry point. Manual navigation state lives in [AppViewModel]
 * (sealed Screen routes); the whole app themes live from
 * AppState.theme so the theme editor previews instantly.
 *
 * Engine: Light mode (default) = WebView, browsing works now.
 * Chromium (full) = fork build on VPS; until linked, BrowserScreen
 * shows its honest not-linked message in that mode only.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incomingUrl = intent?.dataString
        setContent {
            val viewModel: AppViewModel = viewModel()
            val state by viewModel.state.collectAsState()
            BeeRoomTheme(settings = state.theme) {
                val context = LocalContext.current
                val engine = remember(state.settings.engineMode) {
                    if (state.settings.engineMode == EngineMode.LIGHT) {
                        LightEngine(context.applicationContext)
                    } else {
                        null // Chromium fork not linked yet (VPS build)
                    }
                }
                BeeRoomApp(viewModel = viewModel, engine = engine)
            }
            // Deep link / default-browser intent: open once on first frame.
            androidx.compose.runtime.LaunchedEffect(incomingUrl) {
                if (!incomingUrl.isNullOrBlank()) viewModel.openUrl(incomingUrl)
            }
        }
    }
}
