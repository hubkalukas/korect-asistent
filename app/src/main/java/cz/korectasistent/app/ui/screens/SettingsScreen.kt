package cz.korectasistent.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.korectasistent.app.data.GeminiQuizClient
import cz.korectasistent.app.engine.KahootBotController
import cz.korectasistent.app.model.BotUiState
import cz.korectasistent.app.model.SessionConfig
import cz.korectasistent.app.ui.theme.CoralRed
import cz.korectasistent.app.ui.theme.EmeraldSuccess
import cz.korectasistent.app.ui.theme.IndigoLight
import cz.korectasistent.app.ui.theme.IndigoPrimary
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateBorder
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateSurfaceElevated
import cz.korectasistent.app.ui.theme.SlateTextSecondary
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    controller: KahootBotController,
    config: SessionConfig,
    uiState: BotUiState
) {
    val scope = rememberCoroutineScope()
    var keyInput by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf(false) }

    var botKeyInput by remember { mutableStateOf("") }
    var testingBotKey by remember { mutableStateOf(false) }
    var botTestMessage by remember { mutableStateOf<String?>(null) }
    var botTestSuccess by remember { mutableStateOf(false) }
    var fullBgMode by remember { mutableStateOf(controller.vault.isFullBackgroundModeEnabled()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Nastavení",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White
        )

        // Karta 1: Šifrovaný Gemini API klíč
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
                    Icon(Icons.Default.Shield, contentDescription = null, tint = EmeraldSuccess)
                    Text(
                        text = "1. Hlavní Gemini API klíč (Tvůj Overlay + Klasik)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                if (uiState.hasApiKey) {
                    Surface(
                        color = EmeraldSuccess.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Klíč je bezpečně uložen (${uiState.maskedApiKey})",
                                color = EmeraldSuccess,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Zadej svůj Google AI Studio klíč (AIza…). Uloží se zašifrovaně lokálně v telefonu a nikdy se nikam neodesílá kromě oficiálního Gemini API.",
                        color = SlateTextSecondary,
                        fontSize = 13.sp
                    )
                }

                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text(if (uiState.hasApiKey) "Nahradit novým API klíčem" else "Vlož Gemini API klíč") },
                    placeholder = { Text("AIzaSy…") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (keyInput.isNotBlank()) {
                                controller.saveApiKey(keyInput)
                                keyInput = ""
                                testMessage = "API klíč zašifrován a uložen."
                                testSuccess = true
                            }
                        },
                        enabled = keyInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                    ) {
                        Text("Uložit klíč")
                    }

                    OutlinedButton(
                        onClick = {
                            testing = true
                            testMessage = null
                            scope.launch {
                                val res = controller.testApiKey(keyInput.takeIf { it.isNotBlank() })
                                testing = false
                                res.onSuccess { msg ->
                                    testSuccess = true
                                    testMessage = msg
                                }.onFailure { err ->
                                    testSuccess = false
                                    testMessage = err.message ?: "Test klíče selhal"
                                }
                            }
                        },
                        enabled = !testing && (keyInput.isNotBlank() || uiState.hasApiKey),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Otestovat")
                        }
                    }
                }

                if (uiState.hasApiKey) {
                    OutlinedButton(
                        onClick = {
                            controller.clearApiKey()
                            testMessage = null
                        },
                        border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = CoralRed, modifier = Modifier.size(18.dp))
                        Text(" Odstranit uložený klíč", color = CoralRed)
                    }
                }

                if (!testMessage.isNullOrBlank()) {
                    Text(
                        text = testMessage!!,
                        color = if (testSuccess) EmeraldSuccess else CoralRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Karta 1B: Volitelný 2. Gemini API klíč pro AI Hráče v Robot Runu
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
                    Icon(Icons.Default.Key, contentDescription = null, tint = IndigoLight)
                    Text(
                        text = "2. API klíč pro AI bota v Robot Runu (volitelný)",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                Text(
                    text = "V Robot Runu dostává každý hráč jiné otázky současně. Když sem zadáš druhý vlastní Gemini klíč, AI bot pojede na něj a tvůj Rohový Overlay na klíč č. 1 — bez čekání a bez kolize limitů! (V Klasiku se vždy používá jen 1 společný dotaz.)",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                if (uiState.hasBotApiKey) {
                    Surface(
                        color = EmeraldSuccess.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                            Text(
                                text = "2. klíč pro Robot Run uložen (${uiState.maskedBotApiKey})",
                                color = EmeraldSuccess,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = botKeyInput,
                    onValueChange = { botKeyInput = it },
                    label = { Text(if (uiState.hasBotApiKey) "Nahradit 2. API klíč" else "Vlož volitelný 2. API klíč pro bota") },
                    placeholder = { Text("AIzaSy… (volitelné)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (botKeyInput.isNotBlank()) {
                                controller.saveBotApiKey(botKeyInput)
                                botKeyInput = ""
                                botTestMessage = "2. API klíč zašifrován a uložen pro AI bota v Robot Runu."
                                botTestSuccess = true
                            }
                        },
                        enabled = botKeyInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                    ) {
                        Text("Uložit 2. klíč")
                    }

                    OutlinedButton(
                        onClick = {
                            testingBotKey = true
                            botTestMessage = null
                            scope.launch {
                                val keyToTest = botKeyInput.takeIf { it.isNotBlank() } ?: controller.vault.getBotApiKey()
                                val res = controller.testApiKey(keyToTest)
                                testingBotKey = false
                                res.onSuccess { msg ->
                                    botTestSuccess = true
                                    botTestMessage = msg
                                }.onFailure { err ->
                                    botTestSuccess = false
                                    botTestMessage = err.message ?: "Test 2. klíče selhal"
                                }
                            }
                        },
                        enabled = !testingBotKey && (botKeyInput.isNotBlank() || uiState.hasBotApiKey),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (testingBotKey) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Otestovat")
                        }
                    }
                }

                if (uiState.hasBotApiKey) {
                    OutlinedButton(
                        onClick = {
                            controller.clearBotApiKey()
                            botTestMessage = null
                        },
                        border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = CoralRed, modifier = Modifier.size(18.dp))
                        Text(" Odstranit 2. klíč (použít jen hlavní)", color = CoralRed)
                    }
                }

                if (!botTestMessage.isNullOrBlank()) {
                    Text(
                        text = botTestMessage!!,
                        color = if (botTestSuccess) EmeraldSuccess else CoralRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Karta 2: Modelový failover pool (stejný jako cerect asstent 2)
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            border = BorderStroke(1.dp, SlateBorder),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Rychlý modelový pool (bez umělých limitů)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                GeminiQuizClient.CANDIDATE_MODELS.forEachIndexed { idx, spec ->
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${idx + 1}. ${spec.displayName}",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(spec.id, color = SlateTextSecondary, fontSize = 11.sp)
                            }
                            Text(spec.tierNote, color = IndigoLight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Karta 3: Paměť chyb (učení z předchozích otázek)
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
                    text = "Úložiště odpovědí a učení z chyb",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Text(
                    text = "Ověřených odpovědí (AI hráč): ${uiState.learnedVerifiedCount} • Vyloučených chyb: ${uiState.learnedEliminatedMistakesCount} • Vizuální cache (Overlay): ${controller.visualCacheSize()}",
                    color = EmeraldSuccess,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Společné trvalé úložiště pro AI hráče i Rohový Overlay: naučené odpovědi se v Robot Runu i Klasiku načítají okamžitě s 0 API dotazy.",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                OutlinedButton(
                    onClick = { controller.clearMistakeMemory() },
                    enabled = uiState.learnedVerifiedCount > 0 || uiState.learnedEliminatedMistakesCount > 0 || controller.visualCacheSize() > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Vymazat celé úložiště odpovědí")
                }
            }
        }

        // Karta 4: Chování aplikace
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
                    text = "Odezva a tipy",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Běh úplně na pozadí (bez mini-okna)", color = Color.White, fontSize = 14.sp)
                        Text(
                            "Při přepnutí na jiný profil (Chrome / Kahoot) poběží AI bot plně na pozadí v neviditelné plné velikosti místo malého PiP okénka. Vyžaduje oprávnění ‚Přes aplikace‘.",
                            color = SlateTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = fullBgMode,
                        onCheckedChange = { enabled ->
                            fullBgMode = enabled
                            controller.vault.saveFullBackgroundModeEnabled(enabled)
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vibrační odezva", color = Color.White, fontSize = 14.sp)
                        Text("Krátké zavibrování po každé vyhodnocené otázce", color = SlateTextSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = config.hapticFeedback,
                        onCheckedChange = { enabled ->
                            controller.updateConfig { it.copy(hapticFeedback = enabled) }
                        }
                    )
                }
                Text(
                    text = "Poznámka: Jeden sdílený Gemini API klíč pohání jak autonomního AI hráče, tak plovoucí Rohový Overlay. Kdykoliv můžeš kliknout na Pauza v horní liště a převzít ovládání ručně. Používej zodpovědně v souladu s pravidly dané platformy.",
                    color = SlateTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
