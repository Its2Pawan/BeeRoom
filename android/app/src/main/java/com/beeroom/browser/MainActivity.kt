package com.beeroom.browser

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beeroom.browser.core.EngineMode
import com.beeroom.browser.engine.LightEngine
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
 *
 * Intents: ACTION_VIEW (default-browser links) and ACTION_SEND
 * text/plain (shared links/text) open in the active tab, both on
 * cold start and via onNewIntent while BeeRoom is already running.
 * NOTE: AndroidManifest needs an ACTION_SEND intent-filter for the
 * share target to appear system-wide (manifest is outside this
 * change set); the handling below is ready for it.
 */
class MainActivity : ComponentActivity() {

    /** URL/text from the latest VIEW/SEND intent, consumed by Compose. */
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incoming = extractIncoming(intent)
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
            // Deep link / shared text: open once, then clear so a
            // recomposition or rotation does not reopen it.
            LaunchedEffect(incoming) {
                val target = incoming
                if (!target.isNullOrBlank()) {
                    viewModel.openUrl(target)
                    incoming = null
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncoming(intent)?.let { incoming = it }
    }

    private fun extractIncoming(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.isNotBlank() }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") != true) return null
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                    ?: return null
                // Prefer the first real URL in shared text; otherwise
                // treat the whole text as a search query (openUrl's
                // omnibox handling decides).
                URL_REGEX.find(text)?.value ?: text.takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }

    private companion object {
        val URL_REGEX = Regex("""https?://[^\s]+""")
    }
}
