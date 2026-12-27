package cz.korectasistent.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.korectasistent.app.engine.KahootBotController
import cz.korectasistent.app.engine.SharedQuizCoordinator
import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.BotUiState
import cz.korectasistent.app.model.CornerPosition
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.service.CornerOverlayService
import cz.korectasistent.app.service.WatchNotifier
import cz.korectasistent.app.ui.theme.AmberAccent
import cz.korectasistent.app.ui.theme.CoralRed
import cz.korectasistent.app.ui.theme.EmeraldSuccess
import cz.korectasistent.app.ui.theme.IndigoLight
import cz.korectasistent.app.ui.theme.IndigoPrimary
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateBorder
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateSurfaceElevated
import cz.korectasistent.app.ui.theme.SlateTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverlayScreen(
    controller: KahootBotController,
    uiState: BotUiState,
    onRequestStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current
    val vault = controller.vault
    val isOverlayRunning by CornerOverlayService.isServiceRunning.collectAsState()
    val historyVersion by CornerOverlayService.historyVersion.collectAsState()
    val botRunning by SharedQuizCoordinator.botRunning.collectAsState()
    val activeBotMode by SharedQuizCoordinator.activeMode.collectAsState()

    var cornerPosition by remember { mutableStateOf(vault.getCornerPosition()) }
    var cornerOpacity by remember { mutableFloatStateOf(vault.getCornerOpacity()) }
    var autoDismissSec by remember { mutableIntStateOf(vault.getAutoDismissSeconds()) }
    var stealthBadge by remember { mutableStateOf(vault.isStealthBadgeMode()) }
    var popupDisabled by remember { mutableStateOf(vault.isPopupCardDisabled()) }
    var autoStartOverlay by remember { mutableStateOf(vault.isAutoStartOverlayEnabled()) }
    var classicSharing by remember { mutableStateOf(vault.isClassicSingleQuerySharingEnabled()) }
    var autoPushClassic by remember { mutableStateOf(vault.isAutoPushClassicToOverlayEnabled()) }
    var watchNotifyEnabled by remember { mutableStateOf(vault.isWatchNotificationEnabled()) }
    var hasNotifPermission by remember { mutableStateOf(WatchNotifier.hasNotificationPermission(context)) }
    var watchTestStatus by remember { mutableStateOf("") }
    var historyItems by remember { mutableStateOf(vault.getScanHistory()) }
    var usageStats by remember { mutableStateOf(vault.getApiUsageStats()) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted || WatchNotifier.hasNotificationPermission(context)
        if (hasNotifPermission) {
            watchNotifyEnabled = true
            vault.saveWatchNotificationEnabled(true)
            WatchNotifier.ensureChannel(context)
        }
    }

    LaunchedEffect(historyVersion, isOverlayRunning, uiState.accuracy.currentQuestionNumber) {
        historyItems = vault.getScanHistory()
        usageStats = vault.getApiUsageStats()
    }

    val hasOverlayPermission = Settings.canDrawOverlays(context)
    val isRobotRunActive = botRunning && (
        activeBotMode == KahootGameMode.ROBOT_RUN_SAFE_ZONE ||
            activeBotMode == KahootGameMode.TREASURE_TROVE ||
            activeBotMode == KahootGameMode.TALLEST_TOWER ||
            activeBotMode == KahootGameMode.SUBMARINE_SQUAD ||
            activeBotMode == KahootGameMode.COLOR_KINGDOMS
        )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hlavička
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Rohový Overlay",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Text(
                    text = "Plovoucí stealth asistent přes jiné aplikace",
                    color = SlateTextSecondary,
                    fontSize = 13.sp
                )
            }
            Surface(
                color = if (isOverlayRunning) EmeraldSuccess.copy(alpha = 0.16f) else SlateSurfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (isOverlayRunning) EmeraldSuccess.copy(alpha = 0.5f) else SlateBorder
                ),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = if (isOverlayRunning) "● Aktivní" else "Vypnuto",
                    color = if (isOverlayRunning) EmeraldSuccess else SlateTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Karta 1: Spuštění / oprávnění overlaye
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, SlateBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, tint = IndigoLight)
                    Text(
                        text = "Ovládání plovoucího tlačítka",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                if (!uiState.hasApiKey) {
                    Surface(
                        color = AmberAccent.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AmberAccent)
                            Text(
                                text = "Nejprve ulož svůj Gemini API klíč v záložce Nastavení.",
                                color = AmberAccent,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = onNavigateToSettings) {
                                Text("Klíč", fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (!hasOverlayPermission) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        },
                        border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Povolit vykreslování přes aplikace", color = AmberAccent)
                    }
                }

                Button(
                    onClick = {
                        if (isOverlayRunning) {
                            onStopOverlay()
                        } else if (!hasOverlayPermission) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        } else {
                            onRequestStartOverlay()
                        }
                    },
                    enabled = uiState.hasApiKey || isOverlayRunning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOverlayRunning) CoralRed else IndigoPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(
                        imageVector = if (isOverlayRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Text(
                        text = if (isOverlayRunning) " Zastavit Rohový Overlay" else " Spustit Rohový Overlay",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }

                Text(
                    text = "Klepnutím na rohové tlačítko sejmeš libovolnou obrazovku (i na šířku) a ukáže se barevný symbol ▲/◆/●/■ nebo karta odpovědi.",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }

        // Karta 1B: Odesílání znaku na hodinky (Mi Band 11 NFC přes Mi Fitness)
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Watch, contentDescription = null, tint = IndigoLight)
                    Text(
                        text = "Hodinky (Mi Band 11 NFC)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                ToggleRow(
                    title = "Odesílat znak na hodinky",
                    subtitle = "Po nalezení odpovědi ihned pošle na náramek přehledný znak a barvu (např. ▲ Červená / ◆ Modrá).",
                    checked = watchNotifyEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !WatchNotifier.hasNotificationPermission(context) &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            watchNotifyEnabled = enabled
                            vault.saveWatchNotificationEnabled(enabled)
                            if (enabled) WatchNotifier.ensureChannel(context)
                        }
                    }
                )

                if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Povolit oznámení pro hodinky", color = AmberAccent, fontSize = 13.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (!WatchNotifier.hasNotificationPermission(context) &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val sent = WatchNotifier.sendTestSymbol(context)
                            watchTestStatus = if (sent != null) {
                                "Odesláno na hodinky: ${sent.symbol} ${sent.czechName}"
                            } else {
                                "Povol nejdřív oznámení pro Korect Asistent."
                            }
                        }
                    },
                    border = BorderStroke(1.dp, IndigoLight.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Otestovat znak na hodinkách", color = IndigoLight, fontWeight = FontWeight.SemiBold)
                }

                if (watchTestStatus.isNotBlank()) {
                    Text(
                        text = watchTestStatus,
                        color = EmeraldSuccess,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    text = "Na mobilu nevyskakuje banner a po 1,5 s se samo smaže. V Mi Fitness → Zařízení → Oznámení aplikací zapni Korect Asistent (a vypni volbu „Jen při zamčeném telefonu“).",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
        }

        // Karta 2: 1 dotaz v Klasik módu & úložiště v Robot Runu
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, tint = EmeraldSuccess)
                    Text(
                        text = "Úspora API dotazů (Klasik vs. Robot Run)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                Surface(
                    color = SlateSurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        StatMetric("API dnes", "${usageStats.usedToday}", Color.White)
                        StatMetric("Ušetřeno", "${usageStats.savedBySharingToday}", EmeraldSuccess)
                        StatMetric("V úložišti", "${uiState.learnedVerifiedCount + controller.visualCacheSize()}", IndigoLight)
                    }
                }

                Surface(
                    color = if (isRobotRunActive) AmberAccent.copy(alpha = 0.12f) else EmeraldSuccess.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isRobotRunActive) {
                            "Aktivní mód: Robot Run / Minihra — každý profil má jiné otázky, takže se řeší zvlášť nebo okamžitě z úložiště (0 API)."
                        } else {
                            "Klasický režim: AI hráč i Rohový Overlay sdílí JEDINÝ Gemini dotaz na otázku (0 duplicitních dotazů)."
                        },
                        color = if (isRobotRunActive) AmberAccent else EmeraldSuccess,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                ToggleRow(
                    title = "1 sdílený dotaz v Klasickém módu",
                    subtitle = "V Klasiku se odpověď AI bota ihned sdílí s Rohovým Overlayem (a naopak).",
                    checked = classicSharing,
                    onCheckedChange = {
                        classicSharing = it
                        vault.saveClassicSingleQuerySharingEnabled(it)
                    }
                )

                ToggleRow(
                    title = "Automaticky rozsvítit roh v Klasiku",
                    subtitle = "Jakmile AI bot vyřeší otázku v Klasiku, symbol se sám ukáže v rohu bez klepání.",
                    checked = autoPushClassic,
                    onCheckedChange = {
                        autoPushClassic = it
                        vault.saveAutoPushClassicToOverlayEnabled(it)
                    }
                )
            }
        }

        // Karta 3: Vzhled a chování rohového tlačítka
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
                    text = "Nastavení rohového tlačítka",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )

                Text("Umístění v rohu", color = SlateTextSecondary, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CornerPosition.entries.forEach { pos ->
                        FilterChip(
                            selected = cornerPosition == pos,
                            onClick = {
                                cornerPosition = pos
                                vault.saveCornerPosition(pos)
                                CornerOverlayService.refreshLayoutIfRunning(context)
                            },
                            label = { Text(pos.titleCz, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndigoPrimary,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                ToggleRow(
                    title = "Automaticky zapnout čtvereček při startu",
                    subtitle = "Při otevření aplikace i při spuštění AI hráče rovnou spustí snímání celé obrazovky a rohový čtvereček.",
                    checked = autoStartOverlay,
                    onCheckedChange = {
                        autoStartOverlay = it
                        vault.saveAutoStartOverlayEnabled(it)
                    }
                )

                ToggleRow(
                    title = "Stealth režim (jen barevný symbol)",
                    subtitle = "U Kahoot otázek ukáže pouze diskrétní barevný symbol ▲ / ◆ / ● / ■ v rohu.",
                    checked = stealthBadge,
                    onCheckedChange = {
                        stealthBadge = it
                        vault.saveStealthBadgeMode(it)
                    }
                )

                ToggleRow(
                    title = "Skrýt vyskakovací textovou kartu",
                    subtitle = "Nikdy nerozbaluje textovou kartu s vysvětlením (při chybě ukáže jen červené !).",
                    checked = popupDisabled,
                    onCheckedChange = {
                        popupDisabled = it
                        vault.savePopupCardDisabled(it)
                    }
                )

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Průhlednost tlačítka v klidu", color = Color.White, fontSize = 13.sp)
                        Text("${(cornerOpacity * 100).roundToInt()} %", color = IndigoLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = cornerOpacity,
                        onValueChange = { cornerOpacity = it },
                        onValueChangeFinished = {
                            vault.saveCornerOpacity(cornerOpacity)
                            CornerOverlayService.refreshLayoutIfRunning(context)
                        },
                        valueRange = 0.05f..1.0f
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Automatické skrytí odpovědi", color = Color.White, fontSize = 13.sp)
                        Text(
                            text = if (autoDismissSec == 0) "Ručně (klepnutím)" else "$autoDismissSec s",
                            color = IndigoLight,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Slider(
                        value = autoDismissSec.toFloat(),
                        onValueChange = { autoDismissSec = it.roundToInt() },
                        onValueChangeFinished = { vault.saveAutoDismissSeconds(autoDismissSec) },
                        valueRange = 0f..15f,
                        steps = 14
                    )
                }
            }
        }

        // Karta 4: Historie skenů overlaye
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
                        text = "Historie skenů (${historyItems.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    if (historyItems.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                vault.clearScanHistory()
                                historyItems = emptyList()
                            }
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Smazat", fontSize = 12.sp)
                        }
                    }
                }

                if (historyItems.isEmpty()) {
                    Text(
                        text = "Zatím žádné skeny z rohového overlaye.",
                        color = SlateTextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                    historyItems.take(15).forEach { item ->
                        val shapeColor = runCatching { Color(android.graphics.Color.parseColor(item.optionShape.colorHex)) }
                            .getOrDefault(IndigoPrimary)
                        Surface(
                            color = SlateSurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .background(shapeColor, RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = item.optionShape.symbol,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.directAnswer,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                    if (item.explanation.isNotBlank()) {
                                        Text(
                                            text = item.explanation,
                                            color = SlateTextSecondary,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        )
                                    }
                                    val originTag = when (item.origin) {
                                        AnswerOrigin.SHARED_CLASSIC -> "Sdíleno • 0 API"
                                        AnswerOrigin.STORAGE_MEMORY -> "Z úložiště • 0 API"
                                        AnswerOrigin.GEMINI_API -> item.modelUsed.ifBlank { "Gemini" }
                                    }
                                    Text(
                                        text = "${fmt.format(Date(item.timestamp))} • $originTag",
                                        color = if (item.origin != AnswerOrigin.GEMINI_API) EmeraldSuccess else IndigoLight,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun StatMetric(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(text = label, color = SlateTextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = SlateTextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
