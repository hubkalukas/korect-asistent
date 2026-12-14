package cz.korectasistent.app

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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

    private val botController: KahootBotController by viewModels()
    private val inPipModeState = mutableStateOf(false)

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
                    controller = botController,
                    isInPipMode = inPipModeState.value,
                    onRequestEnterPip = { enterFloatingPip() },
                    initialTestMode = autoTestMode,
                    initialTestTarget = autoTestTarget,
                    initialInspectUrl = inspectUrl
                )
            }
        }
    }

    /**
     * Když běží AI hra a uživatel přepne na plochu / do Chromu (hrát za jiný profil),
     * automaticky se přepneme do plovoucího Picture-in-Picture okna!
     * Díky tomu zůstane WebView i GPU PixelCopy aktivní na 100 % a AI dál sama kliká i chodí!
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (botController.uiState.value.isRunning) {
            enterFloatingPip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipModeState.value = isInPictureInPictureMode
    }

    private fun enterFloatingPip() {
        runCatching {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(9, 16))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(botController.uiState.value.isRunning)
            }
            enterPictureInPictureMode(builder.build())
        }
    }
}

@Composable
private fun KorectAsistentRoot(
    controller: KahootBotController,
    isInPipMode: Boolean,
    onRequestEnterPip: () -> Unit,
    initialTestMode: String? = null,
    initialTestTarget: Int = 80,
    initialInspectUrl: String? = null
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
            if (!uiState.isRunning && !isInPipMode) {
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
                .padding(if (isInPipMode) androidx.compose.foundation.layout.PaddingValues(0.dp) else innerPadding)
        ) {
            when (currentTab) {
                0 -> PlayScreen(
                    controller = controller,
                    config = config,
                    uiState = uiState,
                    isInPipMode = isInPipMode,
                    onRequestEnterPip = onRequestEnterPip,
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
