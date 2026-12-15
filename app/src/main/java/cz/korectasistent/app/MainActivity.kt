package cz.korectasistent.app

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.res.Configuration
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import cz.korectasistent.app.service.CornerOverlayService
import cz.korectasistent.app.ui.screens.OverlayScreen
import cz.korectasistent.app.ui.screens.PlayScreen
import cz.korectasistent.app.ui.screens.SettingsScreen
import cz.korectasistent.app.ui.theme.IndigoContainer
import cz.korectasistent.app.ui.theme.IndigoLight
import cz.korectasistent.app.ui.theme.KorectAsistentTheme
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateTextSecondary

class MainActivity : ComponentActivity() {

    private val botController: KahootBotController by viewModels()
    private val inPipModeState = mutableStateOf(false)
    private var isRequestingScreenCapture = false
    private var hasAutoPromptedOverlayThisLaunch = false

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isRequestingScreenCapture = false
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            CornerOverlayService.start(this, result.resultCode, data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KorectAsistentTheme {
                KorectAsistentRoot(
                    controller = botController,
                    isInPipMode = inPipModeState.value,
                    onRequestEnterPip = { enterFloatingPip() },
                    onRequestStartOverlay = { requestScreenCaptureForOverlay() },
                    onStopOverlay = { CornerOverlayService.stop(this) },
                    onEnsureOverlayForAgentStart = { ensureOverlayStartedForAgent() }
                )
            }
        }

        // Při spuštění aplikace rovnou nabídni zapnutí čtverečku (primárně vpravo dole) + snímání celé obrazovky
        window.decorView.post {
            if (!hasAutoPromptedOverlayThisLaunch &&
                botController.vault.isAutoStartOverlayEnabled() &&
                botController.vault.hasApiKey() &&
                Settings.canDrawOverlays(this) &&
                !CornerOverlayService.isServiceRunning.value
            ) {
                hasAutoPromptedOverlayThisLaunch = true
                requestScreenCaptureForOverlay()
            }
        }
    }

    private fun ensureOverlayStartedForAgent() {
        if (botController.vault.isAutoStartOverlayEnabled() &&
            Settings.canDrawOverlays(this) &&
            !CornerOverlayService.isServiceRunning.value &&
            !isRequestingScreenCapture
        ) {
            requestScreenCaptureForOverlay()
        }
    }

    /**
     * Na Androidu 14+ (API 34+) vynutí režim „Celá obrazovka“ (createConfigForDefaultDisplay)
     * místo výchozího „Jedna aplikace“, takže uživatel nemusí nic přepínat!
     */
    private fun requestScreenCaptureForOverlay() {
        if (isRequestingScreenCapture) return
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mgr.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mgr.createScreenCaptureIntent()
        }
        isRequestingScreenCapture = true
        mediaProjectionLauncher.launch(captureIntent)
    }

    override fun onResume() {
        super.onResume()
        botController.onActivityReturnedToForeground()
    }

    /**
     * Když běží AI hra a uživatel přepne na plochu / do Chromu / do Kahootu (hrát za svůj vlastní profil):
     * 1) Pokud je zapnutý „Běh úplně na pozadí“ a aplikace má oprávnění Přes aplikace, přesune živý WebView
     *    do neviditelného plnohodnotného okna na pozadí (bez mini-okna!) — uživatel hraje na celé obrazovce.
     * 2) Jinak se přepne do plovoucího Picture-in-Picture mini-okna (nyní s opraveným dual-clickem!).
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isRequestingScreenCapture) return
        if (botController.uiState.value.isRunning) {
            if (botController.vault.isFullBackgroundModeEnabled() && Settings.canDrawOverlays(this)) {
                botController.moveToHiddenBackgroundIfPossible()
            } else {
                enterFloatingPip()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (isRequestingScreenCapture) return
        if (botController.uiState.value.isRunning && !isInPictureInPictureMode && !isChangingConfigurations) {
            if (botController.vault.isFullBackgroundModeEnabled() && Settings.canDrawOverlays(this)) {
                botController.moveToHiddenBackgroundIfPossible()
            }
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
    onRequestStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onEnsureOverlayForAgentStart: () -> Unit
) {
    val config by controller.config.collectAsState()
    val uiState by controller.uiState.collectAsState()
    var currentTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = SlateBackground,
        bottomBar = {
            if (!uiState.isRunning && !isInPipMode) {
                NavigationBar(containerColor = SlateSurface) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        label = { Text("AI Hráč") },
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
                        icon = { Icon(Icons.Default.Layers, contentDescription = null) },
                        label = { Text("Rohový Overlay") },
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
                .padding(if (isInPipMode) PaddingValues(0.dp) else innerPadding)
        ) {
            when (currentTab) {
                0 -> PlayScreen(
                    controller = controller,
                    config = config,
                    uiState = uiState,
                    isInPipMode = isInPipMode,
                    onRequestEnterPip = onRequestEnterPip,
                    onEnsureOverlayForAgentStart = onEnsureOverlayForAgentStart,
                    onNavigateToSettings = { currentTab = 2 }
                )
                1 -> OverlayScreen(
                    controller = controller,
                    uiState = uiState,
                    onRequestStartOverlay = onRequestStartOverlay,
                    onStopOverlay = onStopOverlay,
                    onNavigateToSettings = { currentTab = 2 }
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
