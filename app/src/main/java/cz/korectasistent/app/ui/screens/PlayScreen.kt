package cz.korectasistent.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.korectasistent.app.engine.AccuracyPlanner
import cz.korectasistent.app.engine.KahootBotController
import cz.korectasistent.app.model.BotLogEntry
import cz.korectasistent.app.model.BotUiState
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.LogSeverity
import cz.korectasistent.app.model.MinigameControlMode
import cz.korectasistent.app.model.ResponseSpeed
import cz.korectasistent.app.model.SessionConfig
import cz.korectasistent.app.ui.components.KahootWebViewPane
import cz.korectasistent.app.ui.theme.AmberAccent
import cz.korectasistent.app.ui.theme.CoralRed
import cz.korectasistent.app.ui.theme.EmeraldSuccess
import cz.korectasistent.app.ui.theme.IndigoContainer
import cz.korectasistent.app.ui.theme.IndigoLight
import cz.korectasistent.app.ui.theme.IndigoPrimary
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateBorder
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateSurfaceElevated
import cz.korectasistent.app.ui.theme.SlateTextSecondary
import kotlin.math.roundToInt

@Composable
fun PlayScreen(
    controller: KahootBotController,
    config: SessionConfig,
    uiState: BotUiState,
    isInPipMode: Boolean = false,
    onRequestEnterPip: () -> Unit = {},
    onEnsureOverlayForAgentStart: () -> Unit = {},
    onNavigateToSettings: () -> Unit
) {
    if (uiState.isRunning) {
        LiveKahootRunnerView(
            controller = controller,
            config = config,
            uiState = uiState,
            isInPipMode = isInPipMode,
            onRequestEnterPip = onRequestEnterPip
        )
    } else {
        SetupGameView(
            controller = controller,
            config = config,
            uiState = uiState,
            onEnsureOverlayForAgentStart = onEnsureOverlayForAgentStart,
            onNavigateToSettings = onNavigateToSettings
        )
    }
}

@Composable
private fun SetupGameView(
    controller: KahootBotController,
    config: SessionConfig,
    uiState: BotUiState,
    onEnsureOverlayForAgentStart: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current
    var fallbackQuestionsText by remember(config.fallbackQuestionCount) {
        mutableStateOf(config.fallbackQuestionCount?.toString() ?: "")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Korect Asistent",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Text(
                    text = "Autonomní Kahoot AI hráč + akční minihry",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateTextSecondary
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (uiState.hasApiKey) EmeraldSuccess.copy(alpha = 0.16f) else CoralRed.copy(alpha = 0.18f),
                border = BorderStroke(
                    1.dp,
                    if (uiState.hasApiKey) EmeraldSuccess.copy(alpha = 0.5f) else CoralRed.copy(alpha = 0.6f)
                ),
                modifier = Modifier.clickable { onNavigateToSettings() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = if (uiState.hasApiKey) EmeraldSuccess else CoralRed,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (uiState.hasApiKey) "Gemini OK" else "Nastavit klíč",
                        color = if (uiState.hasApiKey) EmeraldSuccess else CoralRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Chybová hláška
        if (!uiState.lastError.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CoralRed.copy(alpha = 0.16f)),
                border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = CoralRed)
                    Text(
                        text = uiState.lastError,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { controller.clearError() }) {
                        Text("OK", color = CoralRed)
                    }
                }
            }
        }

        // Karta 1: PIN a přezdívka
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, SlateBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "1. Připojení do Kahootu",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )

                OutlinedTextField(
                    value = config.pinOrUrl,
                    onValueChange = { value -> controller.updateConfig { it.copy(pinOrUrl = value) } },
                    label = { Text("Kahoot Game PIN nebo odkaz (Assignment)") },
                    placeholder = { Text("např. 4829105 nebo https://kahoot.it/challenge/…") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                            if (!pasted.isNullOrBlank()) {
                                controller.updateConfig { it.copy(pinOrUrl = pasted) }
                            }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Vložit ze schránky")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = config.nickname,
                    onValueChange = { value -> controller.updateConfig { it.copy(nickname = value) } },
                    label = { Text("Přezdívka (Nickname)") },
                    placeholder = { Text("Pod jakým jménem bude AI hrát") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Karta 2: Cílová úspěšnost (chyby až na konci!)
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, SlateBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "2. Cílová úspěšnost",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Surface(
                        color = IndigoContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "${config.targetAccuracyPercent} %",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                Slider(
                    value = config.targetAccuracyPercent.toFloat(),
                    onValueChange = { v ->
                        controller.updateConfig { it.copy(targetAccuracyPercent = v.roundToInt()) }
                    },
                    valueRange = 50f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = IndigoLight,
                        activeTrackColor = IndigoLight
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(75, 80, 85, 90, 100).forEach { preset ->
                        FilterChip(
                            selected = config.targetAccuracyPercent == preset,
                            onClick = { controller.updateConfig { it.copy(targetAccuracyPercent = preset) } },
                            label = { Text("$preset%", fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndigoPrimary,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                // Vysvětlení strategie „špatné otázky až na konci“
                Surface(
                    color = EmeraldSuccess.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Ochrana procent: chyby až na úplný konec",
                            color = EmeraldSuccess,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = AccuracyPlanner.previewPlanTextCz(
                                targetPercent = config.targetAccuracyPercent,
                                sampleTotal = config.fallbackQuestionCount ?: 10
                            ),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }

        // Karta 3: Herní mód & akční minihry
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, SlateBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "3. Herní mód & minihry",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    KahootGameMode.entries.forEach { mode ->
                        FilterChip(
                            selected = config.gameMode == mode,
                            onClick = { controller.updateConfig { it.copy(gameMode = mode) } },
                            label = { Text(mode.titleCz) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndigoPrimary,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                Text(
                    text = config.gameMode.subtitleCz,
                    color = SlateTextSecondary,
                    fontSize = 13.sp
                )

                HorizontalDivider(color = SlateBorder)

                // Rychlost odpovědí
                Text(
                    text = "Tempo odpovídání",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ResponseSpeed.entries.forEach { speed ->
                        FilterChip(
                            selected = config.responseSpeed == speed,
                            onClick = { controller.updateConfig { it.copy(responseSpeed = speed) } },
                            label = {
                                Text(
                                    text = speed.titleCz.substringBefore(" "),
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndigoPrimary,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                // Ovládání minihry (Robot Run / Zelené pole)
                Text(
                    text = "Ovládání postavy v minihře (zelené pole)",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MinigameControlMode.entries.forEach { ctrl ->
                        FilterChip(
                            selected = config.controlMode == ctrl,
                            onClick = { controller.updateConfig { it.copy(controlMode = ctrl) } },
                            label = { Text(ctrl.titleCz, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldSuccess.copy(alpha = 0.25f),
                                selectedLabelColor = EmeraldSuccess
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = fallbackQuestionsText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        fallbackQuestionsText = digits
                        controller.updateConfig {
                            it.copy(fallbackQuestionCount = digits.toIntOrNull()?.takeIf { n -> n > 0 })
                        }
                    },
                    label = { Text("Záložní počet otázek N (nepovinné)") },
                    placeholder = { Text("Auto z Kahootu — vyplň jen pokud mód N neukazuje") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("CV zaměřovač zelené zóny", color = Color.White, fontSize = 14.sp)
                        Text(
                            "Kreslí cíl bezpečného pole a lasery přes minihru",
                            color = SlateTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = config.showCvOverlay,
                        onCheckedChange = { enabled ->
                            controller.updateConfig { it.copy(showCvOverlay = enabled) }
                        }
                    )
                }
            }
        }

        // Hlavní tlačítko START (spustí AI hráče a rovnou zapne i Rohový Overlay + snímání celé obrazovky)
        Button(
            onClick = {
                controller.startSession()
                onEnsureOverlayForAgentStart()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
        ) {
            Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Spustit AI hráče",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun LiveKahootRunnerView(
    controller: KahootBotController,
    config: SessionConfig,
    uiState: BotUiState,
    isInPipMode: Boolean,
    onRequestEnterPip: () -> Unit
) {
    var showLogDrawer by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val acc = uiState.accuracy

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
    ) {
        // V Picture-in-Picture režimu (když uživatel hraje v jiné appce za jiný profil)
        // skryjeme velký HUD a necháme jen super-kompaktní 1-řádkový pruh + plný WebView!
        if (isInPipMode) {
            Surface(color = SlateSurface, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "AI ✓${acc.actualCorrect} ✗${acc.actualWrong} • ${uiState.phase.labelCz}",
                    color = EmeraldSuccess,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        } else {
        // Kompaktní horní HUD lišta
        Surface(
            color = SlateSurface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        uiState.isPaused -> AmberAccent
                                        acc.shouldMissNextQuestion -> AmberAccent
                                        else -> EmeraldSuccess
                                    }
                                )
                        )
                        Column {
                            Text(
                                text = "${uiState.phase.labelCz} • ${uiState.activeMode.titleCz}",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = uiState.statusBannerCz,
                                color = SlateTextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = onRequestEnterPip,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Plovoucí okno (PiP)",
                                tint = IndigoLight
                            )
                        }
                        IconButton(
                            onClick = { controller.togglePause() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (uiState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (uiState.isPaused) "Pokračovat" else "Pauza",
                                tint = if (uiState.isPaused) EmeraldSuccess else AmberAccent
                            )
                        }
                        IconButton(
                            onClick = {
                                controller.updateConfig { it.copy(showCvOverlay = !it.showCvOverlay) }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GpsFixed,
                                contentDescription = "CV Overlay",
                                tint = if (config.showCvOverlay) EmeraldSuccess else SlateTextSecondary
                            )
                        }
                        IconButton(
                            onClick = { showLogDrawer = !showLogDrawer },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ListAlt,
                                contentDescription = "Log AI",
                                tint = if (showLogDrawer) IndigoLight else SlateTextSecondary
                            )
                        }
                        IconButton(
                            onClick = { controller.stopSession() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Zastavit",
                                tint = CoralRed
                            )
                        }
                    }
                }

                // Řádek živé telemetrie úspěšnosti
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HudStatChip("✓ ${acc.actualCorrect}", EmeraldSuccess, Modifier.weight(1f))
                    HudStatChip("✗ ${acc.actualWrong}", CoralRed, Modifier.weight(1f))
                    HudStatChip(
                        text = if (acc.totalQuestions != null) "Ot. ${acc.currentQuestionNumber}/${acc.totalQuestions}" else "Ot. ${acc.currentQuestionNumber}/?",
                        accent = IndigoLight,
                        modifier = Modifier.weight(1.2f)
                    )
                    HudStatChip(
                        text = "Cíl ${acc.targetPercent}% (chyb: ${acc.errorsStillNeeded})",
                        accent = if (acc.shouldMissNextQuestion) AmberAccent else SlateTextSecondary,
                        modifier = Modifier.weight(1.7f)
                    )
                }
            }
        }

        // Volitelný vysouvací AI Log
        if (showLogDrawer) {
            Surface(
                color = SlateSurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Živý log rozhodnutí AI (${uiState.logs.size})",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        TextButton(
                            onClick = {
                                scope.launch {
                                    val json = controller.exportDomDiagnostic()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("KorectAsistent DOM", json))
                                }
                            }
                        ) {
                            Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(15.dp), tint = IndigoLight)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export DOM", color = IndigoLight, fontSize = 11.sp)
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(uiState.logs, key = { it.id }) { entry ->
                            LogEntryRow(entry)
                        }
                    }
                }
            }
            HorizontalDivider(color = SlateBorder)
        }
        } // end !isInPipMode

        // Samotný Kahoot WebView + živý CV zaměřovač zelené zóny
        KahootWebViewPane(
            initialUrl = config.normalizedStartUrl(),
            visionFrame = uiState.latestVisionFrame,
            showCvOverlay = config.showCvOverlay,
            onWebViewAttached = { controller.attachWebView(it) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun HudStatChip(text: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = SlateSurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LogEntryRow(entry: BotLogEntry) {
    val badgeColor = when (entry.severity) {
        LogSeverity.SUCCESS -> EmeraldSuccess
        LogSeverity.INTENTIONAL_MISS -> AmberAccent
        LogSeverity.WARNING -> AmberAccent
        LogSeverity.ERROR -> CoralRed
        LogSeverity.INFO -> IndigoLight
    }
    Surface(
        color = SlateSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(entry.title, color = badgeColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(entry.timestampLabel, color = SlateTextSecondary, fontSize = 10.sp)
            }
            if (entry.detail.isNotBlank()) {
                Text(entry.detail, color = Color.White.copy(alpha = 0.88f), fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}
