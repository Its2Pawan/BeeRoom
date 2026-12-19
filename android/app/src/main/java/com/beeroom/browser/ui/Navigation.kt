package com.beeroom.browser.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.beeroom.browser.engine.ChromiumEngine

/**
 * Manual navigation state (no navigation-compose dependency): a sealed
 * route type held in [AppState.screen], switched in [BeeRoomApp].
 * Back behaviour: detail screens return to their parent list.
 */
sealed interface Screen {
    val title: String

    data object Start : Screen { override val title = "BeeRoom" }
    data object Browser : Screen { override val title = "Browser" }
    data object Tabs : Screen { override val title = "Tabs" }
    data object Bookmarks : Screen { override val title = "Bookmarks" }
    data object History : Screen { override val title = "History" }
    data object Downloads : Screen { override val title = "Downloads" }
    data object Settings : Screen { override val title = "Settings" }
    data class SettingsDetail(val category: SettingsCategory) : Screen {
        override val title: String get() = category.label
    }
    data object ThemeEditor : Screen { override val title = "Theme editor" }
    data object Proxy : Screen { override val title = "Proxy manager" }
    data object Extensions : Screen { override val title = "Extensions" }
    data object DevTools : Screen { override val title = "DevTools" }
    data object Privacy : Screen { override val title = "Privacy center" }

    /** Parent route for the top-bar back arrow, null at top level. */
    val parent: Screen?
        get() = when (this) {
            is SettingsDetail -> Settings
            ThemeEditor, Proxy, Extensions, Privacy -> Settings
            DevTools, Bookmarks, History, Downloads -> Start
            else -> null
        }

    val showBottomBar: Boolean
        get() = this !is Browser
}

private data class BottomDestination(
    val screen: Screen,
    val label: String,
    val icon: ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination(Screen.Start, "Home", Icons.Filled.Home),
    BottomDestination(Screen.Tabs, "Tabs", Icons.Filled.Tab),
    BottomDestination(Screen.Bookmarks, "Saved", Icons.Filled.Bookmark),
    BottomDestination(Screen.History, "History", Icons.Filled.History),
    BottomDestination(Screen.Settings, "Settings", Icons.Filled.Settings),
)

/** Icon per settings category, shared by list + detail headers. */
fun settingsCategoryIcon(category: SettingsCategory): ImageVector = when (category) {
    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
    SettingsCategory.BROWSER -> Icons.Filled.Language
    SettingsCategory.SEARCH -> Icons.Filled.Language
    SettingsCategory.PRIVACY -> Icons.Filled.Security
    SettingsCategory.SECURITY -> Icons.Filled.Security
    SettingsCategory.EXTENSIONS -> Icons.Filled.Extension
    SettingsCategory.DEVTOOLS -> Icons.Filled.Code
    SettingsCategory.PROXY -> Icons.Filled.Language
    SettingsCategory.DOWNLOADS -> Icons.Filled.Download
    SettingsCategory.ADVANCED -> Icons.Filled.Settings
    SettingsCategory.STORAGE -> Icons.Filled.Settings
    SettingsCategory.ABOUT -> Icons.Filled.Home
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeeRoomApp(viewModel: AppViewModel, engine: ChromiumEngine?) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.clearStatus()
        }
    }

    Scaffold(
        topBar = {
            if (state.screen !is Screen.Start && state.screen !is Screen.Browser) {
                TopAppBar(
                    title = { Text(state.screen.title) },
                    navigationIcon = {
                        state.screen.parent?.let { parent ->
                            IconButton(onClick = { viewModel.navigate(parent) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = { SampleDataBadge(state.usingSampleData) },
                )
            }
        },
        bottomBar = {
            if (state.screen.showBottomBar) {
                NavigationBar {
                    bottomDestinations.forEach { dest ->
                        NavigationBarItem(
                            selected = state.screen == dest.screen ||
                                (dest.screen == Screen.Settings &&
                                    state.screen.parent == Screen.Settings),
                            onClick = { viewModel.navigate(dest.screen) },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val screen = state.screen) {
                Screen.Start -> StartPage(state = state, viewModel = viewModel)
                Screen.Browser -> BrowserScreen(
                    engine = engine,
                    state = state,
                    viewModel = viewModel,
                )
                Screen.Tabs -> TabsScreen(state = state, viewModel = viewModel)
                Screen.Bookmarks -> BookmarksScreen(state = state, viewModel = viewModel)
                Screen.History -> HistoryScreen(state = state, viewModel = viewModel)
                Screen.Downloads -> DownloadsScreen(state = state, viewModel = viewModel)
                Screen.Settings -> SettingsScreen(state = state, viewModel = viewModel)
                is Screen.SettingsDetail -> SettingsDetailScreen(
                    category = screen.category, state = state, viewModel = viewModel,
                )
                Screen.ThemeEditor -> ThemeEditorScreen(state = state, viewModel = viewModel)
                Screen.Proxy -> ProxyScreen(state = state, viewModel = viewModel)
                Screen.Extensions -> ExtensionsScreen(state = state, viewModel = viewModel)
                Screen.DevTools -> DevToolsScreen(state = state, viewModel = viewModel)
                Screen.Privacy -> PrivacyScreen(state = state, viewModel = viewModel)
            }
        }
    }
}
