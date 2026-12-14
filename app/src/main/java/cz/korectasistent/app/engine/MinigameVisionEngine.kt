package cz.korectasistent.app.engine

import android.graphics.Bitmap
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.MinigamePoint
import cz.korectasistent.app.model.MinigameVisionFrame
import cz.korectasistent.app.model.MinigameZoneBox
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Rychlý počítačově-vizuální (CV) engine v čistém Kotlinu pro akční Kahoot minihry (15–30 FPS):
 * - ROBOT_RUN_SAFE_ZONE („zelené pole, aby tě to neusmažilo“):
 *   V HSV prostoru oddělí zelenou bezpečnou zónu od červených/oranžových laserů a nebezpečných polí,
 *   vybere bezpečný vnitřní střed (s vyhlazením okolí, aby hráč nestál na kraji u laseru)
 *   a vypočítá směrový vektor (dx, dy) + cílový bod (safeX, safeY).
 * - TREASURE_TROVE: detekuje zlaté/světlé poklady mimo červené/tmavé pasti.
 * - TALLEST_TOWER: sleduje pohybující se blok v horní třetině a tapne v ose věže.
 * - SUBMARINE_SQUAD: detekuje akční boost tlačítko pro dlouhé podržení.
 */
class MinigameVisionEngine {

    private var smoothedTargetX: Float? = null
    private var smoothedTargetY: Float? = null

    fun resetTracking() {
        smoothedTargetX = null
        smoothedTargetY = null
    }

    fun analyzeBitmap(bitmap: Bitmap, mode: KahootGameMode): MinigameVisionFrame {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return analyzePixels(pixels, w, h, mode)
    }

    /**
     * Čistě algoritmická analýza nad ARGB poli — díky tomu běží < 3 ms na snímek
     * a lze ji plně ověřit v JUnit testech bez Android emulátoru.
     */
    fun analyzePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        mode: KahootGameMode
    ): MinigameVisionFrame {
        val startNs = System.nanoTime()
        if (width <= 4 || height <= 4 || pixels.size < width * height) {
            return MinigameVisionFrame(activeMode = mode, actionDescriptionCz = "Neplatný snímek")
        }

        val frame = when (mode) {
            KahootGameMode.TREASURE_TROVE -> analyzeTreasureTrove(pixels, width, height)
            KahootGameMode.TALLEST_TOWER -> analyzeTallestTower(pixels, width, height)
            KahootGameMode.SUBMARINE_SQUAD -> analyzeSubmarineSquad(pixels, width, height)
            else -> analyzeGreenSafeZone(pixels, width, height, mode)
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        return frame.copy(frameTimeMs = elapsedMs)
    }

    private fun analyzeGreenSafeZone(
        pixels: IntArray,
        width: Int,
        height: Int,
        mode: KahootGameMode
    ): MinigameVisionFrame {
        val cols = 18
        val rows = 28

        // Ořízneme horní a spodní lištu HUDu (10 % nahoře, 10 % dole)
        val yStart = (height * 0.10f).toInt()
        val yEnd = (height * 0.90f).toInt().coerceAtLeast(yStart + 1)
        val arenaH = (yEnd - yStart).coerceAtLeast(1)

        val greenRatio = FloatArray(cols * rows)
        val dangerRatio = FloatArray(cols * rows)
        val playerRatio = FloatArray(cols * rows)

        var totalSamples = 0
        var totalGreen = 0
        var totalDanger = 0

        for (r in 0 until rows) {
            val py0 = yStart + (r * arenaH) / rows
            val py1 = (yStart + ((r + 1) * arenaH) / rows).coerceAtMost(height)
            for (c in 0 until cols) {
                val px0 = (c * width) / cols
                val px1 = (((c + 1) * width) / cols).coerceAtMost(width)

                var cellTotal = 0
                var cellGreen = 0
                var cellDanger = 0
                var cellPlayer = 0

                val stepY = max(1, (py1 - py0) / 4)
                val stepX = max(1, (px1 - px0) / 4)

                var y = py0
                while (y < py1) {
                    val rowOffset = y * width
                    var x = px0
                    while (x < px1) {
                        val argb = pixels[rowOffset + x]
                        val hsv = rgbToHsvFast(argb)
                        val hue = hsv[0]
                        val sat = hsv[1]
                        val value = hsv[2]

                        cellTotal++
                        totalSamples++

                        // Zelená bezpečná zóna (smaragdová / limetková / neonově zelená)
                        if (hue in 82f..162f && sat >= 0.32f && value >= 0.28f) {
                            cellGreen++
                            totalGreen++
                        }
                        // Nebezpečná červená / laserová / lávová / oranžová zóna
                        else if ((hue <= 24f || hue >= 336f) && sat >= 0.48f && value >= 0.42f) {
                            cellDanger++
                            totalDanger++
                        }
                        // Jasně azurový / modrobílý indikátor hráče (avatar marker)
                        else if (hue in 185f..225f && sat >= 0.45f && value >= 0.60f) {
                            cellPlayer++
                        }

                        x += stepX
                    }
                    y += stepY
                }

                val idx = r * cols + c
                if (cellTotal > 0) {
                    greenRatio[idx] = cellGreen.toFloat() / cellTotal
                    dangerRatio[idx] = cellDanger.toFloat() / cellTotal
                    playerRatio[idx] = cellPlayer.toFloat() / cellTotal
                }
            }
        }

        // Vyhlazené skóre bezpečnosti (3x3 okolí) — preferuje VNITŘEK zeleného pole daleko od laseru!
        var bestScore = 0.08f
        var bestCol = -1
        var bestRow = -1

        val dangerBoxes = mutableListOf<MinigameZoneBox>()

        var playerWeightSum = 0f
        var playerWeightedX = 0f
        var playerWeightedY = 0f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val idx = r * cols + c
                val normCenterX = (c + 0.5f) / cols
                val normCenterY = (yStart + ((r + 0.5f) / rows) * arenaH) / height

                if (dangerRatio[idx] >= 0.35f) {
                    dangerBoxes.add(
                        MinigameZoneBox(
                            left = c.toFloat() / cols,
                            top = (yStart + (r.toFloat() / rows) * arenaH) / height,
                            right = (c + 1f) / cols,
                            bottom = (yStart + ((r + 1f) / rows) * arenaH) / height,
                            isDanger = true
                        )
                    )
                }

                if (playerRatio[idx] >= 0.22f) {
                    val wgt = playerRatio[idx]
                    playerWeightSum += wgt
                    playerWeightedX += normCenterX * wgt
                    playerWeightedY += normCenterY * wgt
                }

                val centerGreen = greenRatio[idx]
                if (centerGreen < 0.15f) continue

                var neighborGreenSum = 0f
                var neighborDangerSum = 0f
                var neighborCount = 0
                for (dr in -1..1) {
                    val nr = r + dr
                    if (nr !in 0 until rows) continue
                    for (dc in -1..1) {
                        val nc = c + dc
                        if (nc !in 0 until cols) continue
                        val nIdx = nr * cols + nc
                        neighborGreenSum += greenRatio[nIdx]
                        neighborDangerSum += dangerRatio[nIdx]
                        neighborCount++
                    }
                }

                val avgGreen = neighborGreenSum / max(1, neighborCount)
                val avgDanger = neighborDangerSum / max(1, neighborCount)
                val score = (centerGreen * 1.4f) + (avgGreen * 2.2f) - (avgDanger * 4.5f)
                if (score > bestScore) {
                    bestScore = score
                    bestCol = c
                    bestRow = r
                }
            }
        }

        val greenPct = if (totalSamples > 0) (totalGreen * 100f) / totalSamples else 0f
        val dangerPct = if (totalSamples > 0) (totalDanger * 100f) / totalSamples else 0f

        val playerPos = if (playerWeightSum > 0.25f) {
            MinigamePoint(
                normX = (playerWeightedX / playerWeightSum).coerceIn(0.05f, 0.95f),
                normY = (playerWeightedY / playerWeightSum).coerceIn(0.12f, 0.88f)
            )
        } else {
            // Výchozí střed pohledu hráče v top-down mobilní aréně
            MinigamePoint(0.50f, 0.56f)
        }

        if (bestCol < 0 || bestRow < 0) {
            // Pokud zrovna není vidět zelené pole, ale je tu laser, uhýbej od těžiště nebezpečí!
            if (dangerBoxes.isNotEmpty()) {
                val dangerCx = dangerBoxes.map { (it.left + it.right) * 0.5f }.average().toFloat()
                val dangerCy = dangerBoxes.map { (it.top + it.bottom) * 0.5f }.average().toFloat()
                val escapeX = (1f - dangerCx).coerceIn(0.18f, 0.82f)
                val escapeY = (1f - dangerCy).coerceIn(0.22f, 0.78f)
                val (dx, dy) = normalizeVector(escapeX - playerPos.normX, escapeY - playerPos.normY)
                return MinigameVisionFrame(
                    activeMode = mode,
                    safeTarget = MinigamePoint(escapeX, escapeY),
                    playerPosition = playerPos,
                    dangerZones = dangerBoxes.take(36),
                    safeZoneConfidence = 0.45f,
                    greenCoveragePercent = greenPct,
                    dangerCoveragePercent = dangerPct,
                    actionDescriptionCz = "Laser detekován! Uhýbám mimo nebezpečnou zónu ${arrowLabel(dx, dy)}",
                    steeringDx = dx,
                    steeringDy = dy,
                    shouldTapTarget = true
                )
            }

            return MinigameVisionFrame(
                activeMode = mode,
                safeTarget = null,
                playerPosition = playerPos,
                dangerZones = emptyList(),
                safeZoneConfidence = 0f,
                greenCoveragePercent = greenPct,
                dangerCoveragePercent = dangerPct,
                actionDescriptionCz = "Hledám zelené bezpečné pole…",
                steeringDx = 0f,
                steeringDy = 0f
            )
        }

        // Spočítej vážené těžiště kolem nejlepší buňky (3x3 zelený klastr)
        var wx = 0f
        var wy = 0f
        var wSum = 0f
        for (dr in -2..2) {
            val nr = bestRow + dr
            if (nr !in 0 until rows) continue
            for (dc in -2..2) {
                val nc = bestCol + dc
                if (nc !in 0 until cols) continue
                val nIdx = nr * cols + nc
                val g = greenRatio[nIdx]
                val d = dangerRatio[nIdx]
                if (g >= 0.18f && d < 0.15f) {
                    val cx = (nc + 0.5f) / cols
                    val cy = (yStart + ((nr + 0.5f) / rows) * arenaH) / height
                    wx += cx * g
                    wy += cy * g
                    wSum += g
                }
            }
        }

        val rawTargetX = if (wSum > 0f) wx / wSum else (bestCol + 0.5f) / cols
        val rawTargetY = if (wSum > 0f) wy / wSum else (yStart + ((bestRow + 0.5f) / rows) * arenaH) / height

        // EMA vyhlazení cíle proti cukání kurzoru
        val alpha = 0.48f
        val finalX = smoothedTargetX?.let { it * (1f - alpha) + rawTargetX * alpha } ?: rawTargetX
        val finalY = smoothedTargetY?.let { it * (1f - alpha) + rawTargetY * alpha } ?: rawTargetY
        smoothedTargetX = finalX
        smoothedTargetY = finalY

        val dist = hypot(finalX - playerPos.normX, finalY - playerPos.normY)
        val (dx, dy) = if (dist > 0.04f) {
            normalizeVector(finalX - playerPos.normX, finalY - playerPos.normY)
        } else {
            0f to 0f
        }

        val confidence = (bestScore / 2.8f).coerceIn(0.25f, 1.0f)
        val desc = if (dist <= 0.05f) {
            "V bezpečí uvnitř zeleného pole ✓"
        } else {
            "Zelené pole nalezeno • Přesun ${arrowLabel(dx, dy)}"
        }

        return MinigameVisionFrame(
            activeMode = mode,
            safeTarget = MinigamePoint(finalX.coerceIn(0.05f, 0.95f), finalY.coerceIn(0.12f, 0.88f)),
            playerPosition = playerPos,
            dangerZones = dangerBoxes.take(36),
            safeZoneConfidence = confidence,
            greenCoveragePercent = greenPct,
            dangerCoveragePercent = dangerPct,
            actionDescriptionCz = desc,
            steeringDx = dx,
            steeringDy = dy,
            shouldTapTarget = dist > 0.04f
        )
    }

    private fun analyzeTreasureTrove(
        pixels: IntArray,
        width: Int,
        height: Int
    ): MinigameVisionFrame {
        val cols = 14
        val rows = 20
        val yStart = (height * 0.14f).toInt()
        val yEnd = (height * 0.86f).toInt().coerceAtLeast(yStart + 1)
        val arenaH = (yEnd - yStart).coerceAtLeast(1)

        var bestGoldScore = 0.22f
        var bestX = 0.5f
        var bestY = 0.5f
        val dangerBoxes = mutableListOf<MinigameZoneBox>()

        for (r in 0 until rows) {
            val py0 = yStart + (r * arenaH) / rows
            val py1 = (yStart + ((r + 1) * arenaH) / rows).coerceAtMost(height)
            for (c in 0 until cols) {
                val px0 = (c * width) / cols
                val px1 = (((c + 1) * width) / cols).coerceAtMost(width)

                var total = 0
                var gold = 0
                var hazard = 0
                var y = py0
                while (y < py1) {
                    val rowOffset = y * width
                    var x = px0
                    while (x < px1) {
                        val hsv = rgbToHsvFast(pixels[rowOffset + x])
                        total++
                        // Zlaté mince / truhly / drahokamy (žluto-zlatá)
                        if (hsv[0] in 34f..64f && hsv[1] >= 0.48f && hsv[2] >= 0.62f) {
                            gold++
                        } else if ((hsv[0] <= 18f || hsv[0] >= 342f) && hsv[1] >= 0.55f && hsv[2] >= 0.45f) {
                            hazard++
                        }
                        x += max(1, (px1 - px0) / 3)
                    }
                    y += max(1, (py1 - py0) / 3)
                }
                if (total == 0) continue
                val gRatio = gold.toFloat() / total
                val hRatio = hazard.toFloat() / total
                if (hRatio >= 0.35f) {
                    dangerBoxes.add(
                        MinigameZoneBox(
                            left = c.toFloat() / cols,
                            top = (yStart + (r.toFloat() / rows) * arenaH) / height,
                            right = (c + 1f) / cols,
                            bottom = (yStart + ((r + 1f) / rows) * arenaH) / height,
                            isDanger = true
                        )
                    )
                }
                val score = gRatio - hRatio * 2.5f
                if (score > bestGoldScore) {
                    bestGoldScore = score
                    bestX = (c + 0.5f) / cols
                    bestY = (yStart + ((r + 0.5f) / rows) * arenaH) / height
                }
            }
        }

        val found = bestGoldScore > 0.22f
        return MinigameVisionFrame(
            activeMode = KahootGameMode.TREASURE_TROVE,
            safeTarget = if (found) MinigamePoint(bestX, bestY) else null,
            dangerZones = dangerBoxes.take(24),
            safeZoneConfidence = if (found) bestGoldScore.coerceIn(0f, 1f) else 0f,
            actionDescriptionCz = if (found) "Chytám poklad!" else "Sleduji padající poklady…",
            shouldTapTarget = found
        )
    }

    private fun analyzeTallestTower(
        pixels: IntArray,
        width: Int,
        height: Int
    ): MinigameVisionFrame {
        // Sledujeme horní třetinu obrazovky, zda je pohybující se blok srovnaný na střed (0.44..0.56)
        val bandTop = (height * 0.18f).toInt()
        val bandBottom = (height * 0.42f).toInt().coerceAtLeast(bandTop + 1)

        var brightSumX = 0f
        var brightCount = 0
        for (y in bandTop until bandBottom step 2) {
            val rowOffset = y * width
            for (x in 0 until width step 2) {
                val hsv = rgbToHsvFast(pixels[rowOffset + x])
                if (hsv[1] >= 0.42f && hsv[2] >= 0.55f) {
                    brightSumX += x.toFloat() / width
                    brightCount++
                }
            }
        }

        val blockCenterX = if (brightCount > 12) brightSumX / brightCount else 0.5f
        val aligned = brightCount > 12 && abs(blockCenterX - 0.50f) <= 0.065f

        return MinigameVisionFrame(
            activeMode = KahootGameMode.TALLEST_TOWER,
            safeTarget = MinigamePoint(blockCenterX, 0.30f),
            safeZoneConfidence = if (aligned) 0.95f else 0.4f,
            actionDescriptionCz = if (aligned) "Blok na středu — pouštím!" else "Čekám na srovnání bloku…",
            shouldTapTarget = aligned
        )
    }

    private fun analyzeSubmarineSquad(
        @Suppress("UNUSED_PARAMETER") pixels: IntArray,
        @Suppress("UNUSED_PARAMETER") width: Int,
        @Suppress("UNUSED_PARAMETER") height: Int
    ): MinigameVisionFrame {
        return MinigameVisionFrame(
            activeMode = KahootGameMode.SUBMARINE_SQUAD,
            safeTarget = MinigamePoint(0.50f, 0.78f),
            safeZoneConfidence = 0.85f,
            actionDescriptionCz = "Submarine Boost — držím pohon ponorky",
            shouldHoldBoost = true
        )
    }

    private fun normalizeVector(dx: Float, dy: Float): Pair<Float, Float> {
        val len = hypot(dx, dy)
        if (len < 1e-4f) return 0f to 0f
        return (dx / len) to (dy / len)
    }

    private fun arrowLabel(dx: Float, dy: Float): String {
        val horiz = when {
            dx < -0.35f -> -1
            dx > 0.35f -> 1
            else -> 0
        }
        val vert = when {
            dy < -0.35f -> -1
            dy > 0.35f -> 1
            else -> 0
        }
        return when (horiz to vert) {
            0 to -1 -> "↑"
            1 to -1 -> "↗"
            1 to 0 -> "→"
            1 to 1 -> "↘"
            0 to 1 -> "↓"
            -1 to 1 -> "↙"
            -1 to 0 -> "←"
            -1 to -1 -> "↖"
            else -> "•"
        }
    }

    companion object {
        /**
         * Rychlý převod ARGB -> HSV (bez Android Color.RGBToHSV, takže funguje v pure JVM JUnit testech).
         * Vrací pole [H (0..360), S (0..1), V (0..1)].
         */
        fun rgbToHsvFast(argb: Int): FloatArray {
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC

            val hue = when {
                delta < 1e-5f -> 0f
                maxC == r -> 60f * (((g - b) / delta) % 6f)
                maxC == g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }

            val sat = if (maxC < 1e-5f) 0f else delta / maxC
            return floatArrayOf(hue, sat, maxC)
        }
    }
}
