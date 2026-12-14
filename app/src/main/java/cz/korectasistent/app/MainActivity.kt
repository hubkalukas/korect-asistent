package cz.korectasistent.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.korectasistent.app.engine.KahootBotController
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.ui.screens.PlayScreen
import cz.korectasistent.app.ui.screens.SettingsScreen
import cz.korectasistent.app.ui.screens.SimulatorScreen
import cz.korectasistent.app.ui.theme.IndigoContainer
import cz.korectasistent.app.ui.theme.IndigoLight
import cz.korectasistent.app.ui.theme.KorectAsistentTheme
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateTextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val autoTestMode = if (BuildConfig.DEBUG) intent?.getStringExtra("test_mode") else null
        val autoTestTarget = if (BuildConfig.DEBUG) (intent?.getIntExtra("target_pct", 80) ?: 80) else 80
        val rawInspectUrl = if (BuildConfig.DEBUG) intent?.getStringExtra("inspect_url") else null
        val inspectUrl = rawInspectUrl?.takeIf {
            it.startsWith("https://kahoot.it", ignoreCase = true) ||
                it.startsWith("https://create.kahoot.it", ignoreCase = true)
        }
        setContent {
            KorectAsistentTheme {
                KorectAsistentRoot(
                    initialTestMode = autoTestMode,
                    initialTestTarget = autoTestTarget,
                    initialInspectUrl = inspectUrl
                )
            }
        }
    }
}

@Composable
private fun KorectAsistentRoot(
    initialTestMode: String? = null,
    initialTestTarget: Int = 80,
    initialInspectUrl: String? = null,
    controller: KahootBotController = viewModel()
) {
    val config by controller.config.collectAsState()
    val uiState by controller.uiState.collectAsState()
    var currentTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(initialTestMode, initialInspectUrl) {
        if (!initialTestMode.isNullOrBlank()) {
            val mode = runCatching { KahootGameMode.valueOf(initialTestMode.uppercase()) }
                .getOrDefault(KahootGameMode.CLASSIC_ASSIGNMENT)
            currentTab = 0
            controller.startBuiltInKahootTest(mode, initialTestTarget, useOfflineTestAi = true)
        } else if (!initialInspectUrl.isNullOrBlank()) {
            currentTab = 0
            controller.startLiveDomInspector(initialInspectUrl)
        }
    }

    Scaffold(
        containerColor = SlateBackground,
        bottomBar = {
            // Během aktivní hry schováme spodní lištu, aby měl Kahoot WebView maximum místa
            if (!uiState.isRunning) {
                NavigationBar(containerColor = SlateSurface) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        label = { Text("Hrát") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = IndigoLight,
                            indicatorColor = IndigoContainer,
                            unselectedIconColor = SlateTextSecondary,
                            unselectedTextColor = SlateTextSecondary
                        )
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Default.Science, contentDescription = null) },
                        label = { Text("Test / Aréna") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = IndigoLight,
                            indicatorColor = IndigoContainer,
                            unselectedIconColor = SlateTextSecondary,
                            unselectedTextColor = SlateTextSecondary
                        )
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { currentTab = 2 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Nastavení") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = IndigoLight,
                            indicatorColor = IndigoContainer,
                            unselectedIconColor = SlateTextSecondary,
                            unselectedTextColor = SlateTextSecondary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> PlayScreen(
                    controller = controller,
                    config = config,
                    uiState = uiState,
                    onNavigateToSettings = { currentTab = 2 }
                )
                1 -> SimulatorScreen(
                    onLaunchBuiltInTest = { mode, targetPct ->
                        currentTab = 0
                        controller.startBuiltInKahootTest(mode, targetPct, useOfflineTestAi = true)
                    },
                    onLaunchLiveDomInspector = { url ->
                        currentTab = 0
                        controller.startLiveDomInspector(url)
                    }
                )
                else -> SettingsScreen(
                    controller = controller,
                    config = config,
                    uiState = uiState
                )
            }
        }
    }
}
