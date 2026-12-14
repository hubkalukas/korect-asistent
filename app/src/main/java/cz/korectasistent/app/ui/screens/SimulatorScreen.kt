package cz.korectasistent.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.korectasistent.app.engine.AccuracyPlanner
import cz.korectasistent.app.engine.MinigameVisionEngine
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.MinigameVisionFrame
import cz.korectasistent.app.ui.theme.AmberAccent
import cz.korectasistent.app.ui.theme.CoralRed
import cz.korectasistent.app.ui.theme.CyanAvatar
import cz.korectasistent.app.ui.theme.EmeraldSuccess
import cz.korectasistent.app.ui.theme.IndigoPrimary
import cz.korectasistent.app.ui.theme.SlateBackground
import cz.korectasistent.app.ui.theme.SlateBorder
import cz.korectasistent.app.ui.theme.SlateSurface
import cz.korectasistent.app.ui.theme.SlateSurfaceElevated
import cz.korectasistent.app.ui.theme.SlateTextSecondary
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Offline testovací laboratoř:
 * 1) Živá aréna „Zelené pole & Laser“ — ověřuje reálný MinigameVisionEngine při 15 FPS.
 * 2) Simulátor strategie „špatné otázky až na konci“ — ověřuje reálný AccuracyPlanner
 *    i při nečekané chybě / timeoutu uprostřed kvízu.
 */
@Composable
fun SimulatorScreen(
    onLaunchBuiltInTest: (KahootGameMode, Int) -> Unit = { _, _ -> },
    onLaunchLiveDomInspector: (String) -> Unit = {}
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Testovací laboratoř",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White
        )
        Text(
            text = "Plný WebView test 5 herních módů Kahootu, živá CV aréna i simulátor procent",
            style = MaterialTheme.typography.bodyMedium,
            color = SlateTextSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text("5× Kahoot Test", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IndigoPrimary,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("Zelené pole", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = EmeraldSuccess.copy(alpha = 0.25f),
                    selectedLabelColor = EmeraldSuccess
                )
            )
            FilterChip(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                label = { Text("Procenta", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = IndigoPrimary,
                    selectedLabelColor = Color.White
                )
            )
        }

        when (selectedTab) {
            0 -> MultiModeWebViewTestLauncherCard(
                onLaunchBuiltInTest = onLaunchBuiltInTest,
                onLaunchLiveDomInspector = onLaunchLiveDomInspector
            )
            1 -> GreenZoneArenaSimulatorCard()
            else -> AccuracyStrategySimulatorCard()
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun MultiModeWebViewTestLauncherCard(
    onLaunchBuiltInTest: (KahootGameMode, Int) -> Unit,
    onLaunchLiveDomInspector: (String) -> Unit
) {
    var testTargetPct by remember { mutableIntStateOf(80) }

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
                text = "End-to-End WebView testy Kahoot módů",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Text(
                text = "Otevře realistický testovací Kahoot přímo ve WebView (cookies → PIN → přezdívka → 10 otázek všech typů → Scoreboard → minihra → Podium). Funguje i bez API klíče.",
                color = SlateTextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            Text(
                text = "Cílová úspěšnost pro test: $testTargetPct %",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            Slider(
                value = testTargetPct.toFloat(),
                onValueChange = { testTargetPct = it.roundToInt() },
                valueRange = 60f..100f
            )

            val testModes = listOf(
                KahootGameMode.CLASSIC_ASSIGNMENT to "10 otázek (Quiz, T/F, Multi-Select, Type Answer, obrázek) + chyby až na konci",
                KahootGameMode.ROBOT_RUN_SAFE_ZONE to "Otázky + HTML5 Canvas aréna se zeleným polem a červenými lasery",
                KahootGameMode.TREASURE_TROVE to "Otázky + chytání zlatých pokladů a vyhýbání se červeným bombám",
                KahootGameMode.TALLEST_TOWER to "Otázky + stavění věže ze středovaného bloku + DOM vylepšení",
                KahootGameMode.SUBMARINE_SQUAD to "Otázky + držení tlačítka Hold to Boost ponorky"
            )

            testModes.forEach { (mode, desc) ->
                Surface(
                    color = SlateSurfaceElevated,
                    border = BorderStroke(1.dp, SlateBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(mode.titleCz, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(desc, color = SlateTextSecondary, fontSize = 12.sp)
                        Button(
                            onClick = { onLaunchBuiltInTest(mode, testTargetPct) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Spustit test (${testTargetPct} %)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Surface(
                color = EmeraldSuccess.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Živý DOM Inspektor na skutečném kahoot.it",
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Otevře reálnou stránku kahoot.it v aplikaci. V logu pak klepni na „Export DOM“ pro výpis selektorů jakéhokoliv nového režimu.",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { onLaunchLiveDomInspector("https://kahoot.it/") },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Otevřít živý kahoot.it", color = Color(0xFF022C22), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GreenZoneArenaSimulatorCard() {
    val visionEngine = remember { MinigameVisionEngine() }
    var aiEnabled by remember { mutableStateOf(true) }
    var playerX by remember { mutableFloatStateOf(0.50f) }
    var playerY by remember { mutableFloatStateOf(0.55f) }
    var zoneX by remember { mutableFloatStateOf(0.26f) }
    var zoneY by remember { mutableFloatStateOf(0.32f) }
    var laserSweepY by remember { mutableFloatStateOf(0.76f) }
    var survivedRounds by remember { mutableIntStateOf(0) }
    var lastFrame by remember { mutableStateOf<MinigameVisionFrame?>(null) }

    LaunchedEffect(aiEnabled) {
        var tick = 0
        val bmp = Bitmap.createBitmap(160, 220, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val canvas = AndroidCanvas(bmp)

        try {
            while (true) {
                tick++
                // Každých ~3.5 s přesune zelenou bezpečnou zónu na jiné místo
                if (tick % 50 == 0) {
                    val safeNow = hypot(playerX - zoneX, playerY - zoneY) <= 0.14f
                    if (safeNow) survivedRounds++
                    zoneX = Random.nextFloat() * 0.62f + 0.19f
                    zoneY = Random.nextFloat() * 0.56f + 0.22f
                }
                // Laserová zóna se pohybuje mimo bezpečnou zónu
                laserSweepY = if (zoneY < 0.5f) 0.78f else 0.24f

                // Vykresli syntetický snímek arény a pošli ho reálnému MinigameVisionEngine!
                canvas.drawColor(AndroidColor.parseColor("#111827"))
                // Červený smažící laserový pruh
                paint.color = AndroidColor.parseColor("#EF4444")
                canvas.drawRect(
                    10f,
                    (laserSweepY - 0.06f) * bmp.height,
                    bmp.width - 10f,
                    (laserSweepY + 0.06f) * bmp.height,
                    paint
                )
                // Zelené bezpečné pole
                paint.color = AndroidColor.parseColor("#10B981")
                canvas.drawCircle(zoneX * bmp.width, zoneY * bmp.height, 26f, paint)

                // Azurový panáček (avatar)
                paint.color = AndroidColor.parseColor("#22D3EE")
                canvas.drawCircle(playerX * bmp.width, playerY * bmp.height, 10f, paint)

                val frame = visionEngine.analyzeBitmap(bmp, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
                lastFrame = frame

                if (aiEnabled) {
                    val speed = 0.036f
                    playerX = (playerX + frame.steeringDx * speed).coerceIn(0.08f, 0.92f)
                    playerY = (playerY + frame.steeringDy * speed).coerceIn(0.14f, 0.86f)
                }

                delay(65L)
            }
        } finally {
            bmp.recycle()
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, SlateBorder),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Simulace Robot Run (Zelené pole)",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Klepni kamkoliv do arény a přesuň zelenou zónu!",
                        color = SlateTextSecondary,
                        fontSize = 12.sp
                    )
                }
                Surface(
                    color = EmeraldSuccess.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "Přežito: $survivedRounds",
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.82f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0B1120))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            zoneX = (offset.x / size.width).coerceIn(0.15f, 0.85f)
                            zoneY = (offset.y / size.height).coerceIn(0.18f, 0.82f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // Červená laserová zóna
                    drawRect(
                        color = CoralRed.copy(alpha = 0.55f),
                        topLeft = Offset(w * 0.05f, (laserSweepY - 0.06f) * h),
                        size = Size(w * 0.90f, h * 0.12f)
                    )

                    // Zelené bezpečné pole
                    drawCircle(
                        color = EmeraldSuccess.copy(alpha = 0.25f),
                        radius = w * 0.21f,
                        center = Offset(zoneX * w, zoneY * h)
                    )
                    drawCircle(
                        color = EmeraldSuccess,
                        radius = w * 0.15f,
                        center = Offset(zoneX * w, zoneY * h)
                    )

                    // Vektor z CV enginu
                    val target = lastFrame?.safeTarget
                    if (target != null) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.7f),
                            start = Offset(playerX * w, playerY * h),
                            end = Offset(target.normX * w, target.normY * h),
                            strokeWidth = 5f,
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = AmberAccent,
                            radius = 18f,
                            center = Offset(target.normX * w, target.normY * h),
                            style = Stroke(width = 4f)
                        )
                    }

                    // Hráč
                    drawCircle(
                        color = CyanAvatar,
                        radius = 16f,
                        center = Offset(playerX * w, playerY * h)
                    )
                }

                lastFrame?.let { frame ->
                    Text(
                        text = "${frame.actionDescriptionCz} (${frame.frameTimeMs} ms)",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp)
                            .background(Color(0xCC0F172A), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            Button(
                onClick = { aiEnabled = !aiEnabled },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (aiEnabled) AmberAccent else EmeraldSuccess
                )
            ) {
                Text(
                    text = if (aiEnabled) "Pozastavit AI pohyb" else "Zapnout AI pohyb do zeleného pole",
                    color = Color(0xFF0F172A),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private data class SimulatedStep(
    val qNumber: Int,
    val label: String,
    val color: Color
)

@Composable
private fun AccuracyStrategySimulatorCard() {
    var totalQ by remember { mutableIntStateOf(10) }
    var targetPct by remember { mutableIntStateOf(80) }
    var accidentalErrors by remember { mutableIntStateOf(1) }

    val simulation = remember(totalQ, targetPct, accidentalErrors) {
        val planner = AccuracyPlanner(targetPercent = targetPct, fallbackTotalQuestions = totalQ)
        val steps = mutableListOf<SimulatedStep>()
        var remainingAccidents = accidentalErrors

        for (q in 1..totalQ) {
            val shouldMiss = planner.shouldIntentionallyMissCurrentQuestion(q, totalQ)
            when {
                shouldMiss -> {
                    planner.recordOutcome(false)
                    steps.add(SimulatedStep(q, "✗ Záměr", AmberAccent))
                }
                remainingAccidents > 0 && q == 3 || (remainingAccidents > 1 && q == 5) -> {
                    remainingAccidents--
                    planner.recordOutcome(false)
                    steps.add(SimulatedStep(q, "✗ Nehoda", CoralRed))
                }
                else -> {
                    planner.recordOutcome(true)
                    steps.add(SimulatedStep(q, "✓ Správně", EmeraldSuccess))
                }
            }
        }
        steps to planner.snapshot()
    }

    val (steps, finalSnap) = simulation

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
                text = "Ověření strategie „chyby až na konci“",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )

            Text("Počet otázek N: $totalQ", color = SlateTextSecondary, fontSize = 13.sp)
            Slider(
                value = totalQ.toFloat(),
                onValueChange = { totalQ = it.roundToInt() },
                valueRange = 5f..25f
            )

            Text("Cílová úspěšnost: $targetPct %", color = SlateTextSecondary, fontSize = 13.sp)
            Slider(
                value = targetPct.toFloat(),
                onValueChange = { targetPct = it.roundToInt() },
                valueRange = 50f..100f
            )

            Text("Nečekané chyby / timeouty během hry: $accidentalErrors", color = SlateTextSecondary, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 1, 2).forEach { acc ->
                    FilterChip(
                        selected = accidentalErrors == acc,
                        onClick = { accidentalErrors = acc },
                        label = { Text("$acc nehody") }
                    )
                }
            }

            Surface(
                color = SlateSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Výsledek: ${finalSnap.actualCorrect}/$totalQ = ${finalSnap.currentAccuracyPercent} % (cíl $targetPct %)",
                        color = if (finalSnap.currentAccuracyPercent >= targetPct) EmeraldSuccess else CoralRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    steps.chunked(5).forEach { rowSteps ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowSteps.forEach { st ->
                                Surface(
                                    color = st.color.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, st.color.copy(alpha = 0.55f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text("#${st.qNumber}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text(st.label.take(7), color = st.color, fontSize = 10.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
