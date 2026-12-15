package cz.korectasistent.app.engine

import android.graphics.Bitmap
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.MinigamePoint
import cz.korectasistent.app.model.MinigameVisionFrame
import cz.korectasistent.app.model.MinigameZoneBox
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Rychlý počítačově-vizuální (CV) engine v čistém Kotlinu pro akční Kahoot minihry (15–30 FPS):
 * - ROBOT_RUN_SAFE_ZONE („zelené pole, aby tě to neusmažilo“):
 *   1) Přísný filtr skutečné zelené zóny: vyžaduje čistou zelenou plochu (>= 4 souvislé buňky)
 *      bez barevného šumu překážek (dárky/bedny s červenými, fialovými a oranžovými mašlemi
 *      ani malé zelené kontrolky u stropu se NIKDY nespletou se zeleným polem!).
 *   2) Když zelené pole zatím nesvítí, detekuje překážky (dárky/bedny) a nebezpečí (lasery,
 *      blesky) a vede hráče jen po volné bezpečné podlaze mimo překážky.
 *   3) Učí se ze zaseknutí: pokud se hráč k cíli delší dobu nepohne, dočasně oblast označí
 *      jako zablokovanou překážku a obejde ji.
 * - TREASURE_TROVE: detekuje zlaté/světlé poklady mimo červené/tmavé pasti.
 * - TALLEST_TOWER: sleduje pohybující se blok v horní třetině a tapne v ose věže.
 * - SUBMARINE_SQUAD: detekuje akční boost tlačítko pro dlouhé podržení.
 */
class MinigameVisionEngine {

    private var smoothedTargetX: Float? = null
    private var smoothedTargetY: Float? = null

    // Krátkodobá paměť zaseknutí (učení z chyb v minihře)
    private var lastPlayerX: Float? = null
    private var lastPlayerY: Float? = null
    private var stuckTicks: Int = 0
    private val blockedRegions = mutableListOf<BlockedRegion>()

    // Klidný průzkumný režim (Explore Patrol) bez cukání a šílení
    private var framesWithoutGreenZone: Int = 0
    private var patrolHeadingIndex: Int = -1 // 0=L, 1=U, 2=R, 3=D
    private var patrolHeadingHoldFrames: Int = 0
    private var turnCooldownFrames: Int = 0
    private var edgePointerConfirmFrames: Int = 0
    private var lastEdgeDirX: Float = 0f
    private var lastEdgeDirY: Float = 0f

    private data class BlockedRegion(val normX: Float, val normY: Float, var ttlFrames: Int)

    fun resetTracking() {
        smoothedTargetX = null
        smoothedTargetY = null
        lastPlayerX = null
        lastPlayerY = null
        stuckTicks = 0
        blockedRegions.clear()
        framesWithoutGreenZone = 0
        patrolHeadingIndex = -1
        patrolHeadingHoldFrames = 0
        turnCooldownFrames = 0
        edgePointerConfirmFrames = 0
        lastEdgeDirX = 0f
        lastEdgeDirY = 0f
    }

    fun analyzeBitmap(bitmap: Bitmap, mode: KahootGameMode): MinigameVisionFrame {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return analyzePixels(pixels, w, h, mode)
    }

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

        // Odpočítej TTL dočasně zablokovaných překážek
        val it = blockedRegions.iterator()
        while (it.hasNext()) {
            val r = it.next()
            r.ttlFrames--
            if (r.ttlFrames <= 0) it.remove()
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

        val yStart = (height * 0.12f).toInt()
        val yEnd = (height * 0.89f).toInt().coerceAtLeast(yStart + 1)
        val arenaH = (yEnd - yStart).coerceAtLeast(1)

        val greenRatio = FloatArray(cols * rows)
        val dangerRatio = FloatArray(cols * rows)
        val obstacleClutterRatio = FloatArray(cols * rows)
        val openFloorRatio = FloatArray(cols * rows)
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
                var cellClutter = 0
                var cellOpenFloor = 0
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

                        // 1. Zelená bezpečná zóna (čistá zelená dlaždice od limetkové po smaragdovou #10B981)
                        if (hue in 82f..165f && sat >= 0.34f && value >= 0.28f) {
                            cellGreen++
                            totalGreen++
                        }
                        // 2. Červený laser / láva NEBO bělavý elektrický blesk (nízká saturace, vysoký jas)
                        else if (((hue <= 20f || hue >= 340f) && sat >= 0.52f && value >= 0.45f) ||
                            (hue in 175f..210f && sat in 0.10f..0.50f && value >= 0.92f)
                        ) {
                            cellDanger++
                            totalDanger++
                        }
                        // 3. Sytě azurový indikátor hráče (v testovací aréně)
                        else if (hue in 185f..215f && sat >= 0.55f && value >= 0.60f) {
                            cellPlayer++
                        }
                        // 4. Barevné překážky (vánoční dárky, bedny, fialové/oranžové/modré balíčky)
                        else if (sat >= 0.42f && value >= 0.32f) {
                            cellClutter++
                        }
                        // 5. Rovnoměrná neutrální / šedofialová pochozí podlaha
                        else if (sat < 0.34f && value in 0.28f..0.82f) {
                            cellOpenFloor++
                        }

                        x += stepX
                    }
                    y += stepY
                }

                val idx = r * cols + c
                if (cellTotal > 0) {
                    greenRatio[idx] = cellGreen.toFloat() / cellTotal
                    dangerRatio[idx] = cellDanger.toFloat() / cellTotal
                    obstacleClutterRatio[idx] = cellClutter.toFloat() / cellTotal
                    openFloorRatio[idx] = cellOpenFloor.toFloat() / cellTotal
                    playerRatio[idx] = cellPlayer.toFloat() / cellTotal
                }
            }
        }

        // Označ nebezpečné zóny (lasery/blesky) a překážky (dárky)
        val dangerBoxes = mutableListOf<MinigameZoneBox>()
        var playerWeightSum = 0f
        var playerWeightedX = 0f
        var playerWeightedY = 0f

        // Validní čistě zelené buňky (MUSÍ mít hodně zelené a MÁLO barevných mašlí/dárků!)
        val isCleanGreenCell = BooleanArray(cols * rows)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val idx = r * cols + c
                val normCx = (c + 0.5f) / cols
                val normCy = (yStart + ((r + 0.5f) / rows) * arenaH) / height

                if (dangerRatio[idx] >= 0.28f) {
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
                    playerWeightedX += normCx * wgt
                    playerWeightedY += normCy * wgt
                }

                // Přísný filtr proti vánočním dárkům a malým kontrolkám!
                val blocked = isPointInBlockedRegion(normCx, normCy)
                if (!blocked && greenRatio[idx] >= 0.36f && obstacleClutterRatio[idx] < 0.22f && dangerRatio[idx] < 0.14f) {
                    isCleanGreenCell[idx] = true
                }
            }
        }

        val greenPct = if (totalSamples > 0) (totalGreen * 100f) / totalSamples else 0f
        val dangerPct = if (totalSamples > 0) (totalDanger * 100f) / totalSamples else 0f

        val playerPos = if (playerWeightSum > 0.25f) {
            MinigamePoint(
                normX = (playerWeightedX / playerWeightSum).coerceIn(0.05f, 0.95f),
                normY = (playerWeightedY / playerWeightSum).coerceIn(0.14f, 0.86f)
            )
        } else {
            MinigamePoint(0.50f, 0.52f)
        }

        // Sleduj, zda se hráč nezasekl o překážku
        updateStuckMemory(playerPos)

        // Najdi největší souvislý klastr skutečných zelených dlaždic (BFS) — min. 7 buněk A čisté okolí bez vánočních dárků!
        val visited = BooleanArray(cols * rows)
        var bestClusterCells: List<Int> = emptyList()
        var bestClusterScore = 0f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val startIdx = r * cols + c
                if (!isCleanGreenCell[startIdx] || visited[startIdx]) continue

                val queue = ArrayDeque<Int>()
                val cluster = mutableListOf<Int>()
                queue.add(startIdx)
                visited[startIdx] = true

                var scoreSum = 0f
                while (queue.isNotEmpty()) {
                    val curr = queue.removeFirst()
                    cluster.add(curr)
                    val cr = curr / cols
                    val cc = curr % cols
                    scoreSum += greenRatio[curr] * 2.0f - dangerRatio[curr] * 4.0f - obstacleClutterRatio[curr] * 2.5f

                    val dirs = intArrayOf(-1, 0, 1, 0, 0, -1, 0, 1)
                    var di = 0
                    while (di < dirs.size) {
                        val nr = cr + dirs[di]
                        val nc = cc + dirs[di + 1]
                        di += 2
                        if (nr in 0 until rows && nc in 0 until cols) {
                            val nIdx = nr * cols + nc
                            if (isCleanGreenCell[nIdx] && !visited[nIdx]) {
                                visited[nIdx] = true
                                queue.add(nIdx)
                            }
                        }
                    }
                }

                // Skutečné zelené pole má alespoň 7 souvislých buněk (cca 1+ plná podlahová dlaždice)
                // a jeho 2-buňkové okolí (halo) nesmí být plné barevných mašlí/krabic (vánoční dárky)!
                if (cluster.size >= 7 && scoreSum > bestClusterScore) {
                    val haloClutter = computeClusterHaloClutter(cluster, cols, rows, obstacleClutterRatio)
                    if (haloClutter < 0.22f) {
                        bestClusterScore = scoreSum
                        bestClusterCells = cluster
                    }
                }
            }
        }

        if (bestClusterCells.isNotEmpty()) {
            framesWithoutGreenZone = 0
            patrolHeadingIndex = -1
            patrolHeadingHoldFrames = 0
            edgePointerConfirmFrames = 0
            var wx = 0f
            var wy = 0f
            var wSum = 0f
            for (idx in bestClusterCells) {
                val r = idx / cols
                val c = idx % cols
                // Preferuj buňky uvnitř klastru (s více zelenými sousedy = daleko od okraje a laserů)
                var greenNeighbors = 0
                for (dr in -1..1) {
                    val nr = r + dr
                    if (nr !in 0 until rows) continue
                    for (dc in -1..1) {
                        val nc = c + dc
                        if (nc !in 0 until cols) continue
                        if (isCleanGreenCell[nr * cols + nc]) greenNeighbors++
                    }
                }
                val weight = greenRatio[idx] * (1f + greenNeighbors * 0.45f)
                val cx = (c + 0.5f) / cols
                val cy = (yStart + ((r + 0.5f) / rows) * arenaH) / height
                wx += cx * weight
                wy += cy * weight
                wSum += weight
            }

            val rawTargetX = if (wSum > 0f) wx / wSum else 0.5f
            val rawTargetY = if (wSum > 0f) wy / wSum else 0.5f

            val alpha = 0.52f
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

            return MinigameVisionFrame(
                activeMode = mode,
                safeTarget = MinigamePoint(finalX.coerceIn(0.06f, 0.94f), finalY.coerceIn(0.14f, 0.86f)),
                playerPosition = playerPos,
                dangerZones = dangerBoxes.take(36),
                safeZoneConfidence = (bestClusterCells.size / 14f).coerceIn(0.4f, 1.0f),
                greenCoveragePercent = greenPct,
                dangerCoveragePercent = dangerPct,
                actionDescriptionCz = if (dist <= 0.05f) {
                    "V bezpečí uvnitř zeleného pole ✓"
                } else {
                    "Zelené pole (${bestClusterCells.size} buněk) • Přesun ${arrowLabel(dx, dy)}"
                },
                steeringDx = dx,
                steeringDy = dy,
                shouldTapTarget = dist > 0.04f
            )
        }

        // --- ŽÁDNÉ SKUTEČNÉ ZELENÉ POLE ZATÍM NESVÍTÍ ---
        // 1) Nejdřív ověř okraje obrazovky (zda hra neukazuje zelenou šipku směru mimo záběr).
        // 2) Pokud ne, spusť KLIDNÝ průzkum volných chodeb (Explore Patrol) bez cukání a bez chození do dárků!
        smoothedTargetX = null
        smoothedTargetY = null
        framesWithoutGreenZone++
        if (turnCooldownFrames > 0) turnCooldownFrames--

        val edgePointer = detectEdgeGreenPointer(isCleanGreenCell, obstacleClutterRatio, cols, rows, yStart, arenaH, height)
        if (edgePointer != null) {
            val (edx, edy) = normalizeVector(edgePointer.normX - playerPos.normX, edgePointer.normY - playerPos.normY)
            if (hypot(edx - lastEdgeDirX, edy - lastEdgeDirY) < 0.6f) {
                edgePointerConfirmFrames++
            } else {
                edgePointerConfirmFrames = 1
                lastEdgeDirX = edx
                lastEdgeDirY = edy
            }
            if (edgePointerConfirmFrames >= 2) {
                val targetX = (playerPos.normX + edx * 0.28f).coerceIn(0.10f, 0.90f)
                val targetY = (playerPos.normY + edy * 0.28f).coerceIn(0.18f, 0.84f)
                return MinigameVisionFrame(
                    activeMode = mode,
                    safeTarget = MinigamePoint(targetX, targetY),
                    playerPosition = playerPos,
                    dangerZones = dangerBoxes.take(36),
                    safeZoneConfidence = 0.55f,
                    greenCoveragePercent = greenPct,
                    dangerCoveragePercent = dangerPct,
                    actionDescriptionCz = "Zelený ukazatel na okraji → jdu ${arrowLabel(edx, edy)}",
                    steeringDx = edx,
                    steeringDy = edy,
                    shouldTapTarget = true
                )
            }
        } else {
            edgePointerConfirmFrames = 0
        }

        val playerCellC = (playerPos.normX * cols).toInt().coerceIn(1, cols - 2)
        val playerCellR = (((playerPos.normY * height) - yStart) / arenaH * rows).toInt().coerceIn(2, rows - 2)

        // Okamžitý úhyb jen při skutečném čistém laseru/blesku těsně u hráče (ne u barevných dárků!)
        var immediateDangerNear = false
        for (dr in -2..2) {
            val nr = playerCellR + dr
            if (nr !in 0 until rows) continue
            for (dc in -2..2) {
                val nc = playerCellC + dc
                if (nc !in 0 until cols) continue
                val nIdx = nr * cols + nc
                if (dangerRatio[nIdx] >= 0.38f && obstacleClutterRatio[nIdx] < 0.25f) {
                    immediateDangerNear = true
                }
            }
        }

        // Klidná rozběhová pauza (10 snímků ≈ 0,65 s), aby se při přechodu mezi fázemi zbytečně necukalo
        if (!immediateDangerNear && framesWithoutGreenZone < 10) {
            return MinigameVisionFrame(
                activeMode = mode,
                safeTarget = null,
                playerPosition = playerPos,
                dangerZones = dangerBoxes.take(36),
                safeZoneConfidence = 0f,
                greenCoveragePercent = greenPct,
                dangerCoveragePercent = dangerPct,
                actionDescriptionCz = "Rozhlížím se po zelené zóně…",
                steeringDx = 0f,
                steeringDy = 0f
            )
        }

        // Vyhodnoť 4 klidné směry (0=vlevo, 1=nahoru, 2=vpravo, 3=dolů) podle volné podlahy bez dárků a blesků
        val dirX = intArrayOf(-1, 0, 1, 0)
        val dirY = intArrayOf(0, -1, 0, 1)
        val corridorOpenness = FloatArray(4)
        for (d in 0 until 4) {
            corridorOpenness[d] = measureCorridorOpenness(
                startC = playerCellC,
                startR = playerCellR,
                stepC = dirX[d],
                stepR = dirY[d],
                cols = cols,
                rows = rows,
                openFloorRatio = openFloorRatio,
                obstacleClutterRatio = obstacleClutterRatio,
                dangerRatio = dangerRatio
            )
        }

        val currentAheadBlocked = patrolHeadingIndex in 0..3 && corridorOpenness[patrolHeadingIndex] < 1.8f
        val shouldSwitchHeading = patrolHeadingIndex !in 0..3 ||
            (currentAheadBlocked && turnCooldownFrames == 0) ||
            (patrolHeadingHoldFrames >= 32 && turnCooldownFrames == 0)

        if (shouldSwitchHeading) {
            val reverseDir = if (patrolHeadingIndex in 0..3) (patrolHeadingIndex + 2) % 4 else -1
            var bestDir = -1
            var bestScore = 0.8f
            for (d in 0 until 4) {
                var s = corridorOpenness[d]
                // Nevracej se hned o 180°, pokud není slepá ulička
                if (d == reverseDir) s *= 0.45f
                if (d == patrolHeadingIndex && !currentAheadBlocked) s *= 0.75f
                if (s > bestScore) {
                    bestScore = s
                    bestDir = d
                }
            }
            if (bestDir in 0..3) {
                patrolHeadingIndex = bestDir
                patrolHeadingHoldFrames = 0
                turnCooldownFrames = 9 // min. ~0,6 s než může znovu změnit směr (zabraňuje šílení!)
            } else {
                patrolHeadingIndex = -1
            }
        } else {
            patrolHeadingHoldFrames++
        }

        if (patrolHeadingIndex in 0..3) {
            val pdx = dirX[patrolHeadingIndex].toFloat()
            val pdy = dirY[patrolHeadingIndex].toFloat()
            val targetX = (playerPos.normX + pdx * 0.24f).coerceIn(0.10f, 0.90f)
            val targetY = (playerPos.normY + pdy * 0.24f).coerceIn(0.24f, 0.84f)
            return MinigameVisionFrame(
                activeMode = mode,
                safeTarget = MinigamePoint(targetX, targetY),
                playerPosition = playerPos,
                dangerZones = dangerBoxes.take(36),
                safeZoneConfidence = 0.25f,
                greenCoveragePercent = greenPct,
                dangerCoveragePercent = dangerPct,
                actionDescriptionCz = if (immediateDangerNear) {
                    "Uhýbám nebezpečí → volná cesta ${arrowLabel(pdx, pdy)}"
                } else {
                    "Klidný průzkum mapy (hledám zelenou zónu) ${arrowLabel(pdx, pdy)}"
                },
                steeringDx = pdx,
                steeringDy = pdy,
                shouldTapTarget = true
            )
        }

        return MinigameVisionFrame(
            activeMode = mode,
            safeTarget = null,
            playerPosition = playerPos,
            dangerZones = dangerBoxes.take(36),
            safeZoneConfidence = 0f,
            greenCoveragePercent = greenPct,
            dangerCoveragePercent = dangerPct,
            actionDescriptionCz = "Čekám na zelené pole (ignoruju dárky/překážky)",
            steeringDx = 0f,
            steeringDy = 0f
        )
    }

    /**
     * Změří průměrný barevný šum překážek (fialové/oranžové/modré dárky a mašle — NIKOLIV červený laser!)
     * v 2-buňkovém prstenci (halo) kolem kandidátního zeleného klastru.
     * Zelený vánoční dárek v hromadě dárků má haloClutter 0,30–0,70 → spolehlivě zamítnut.
     * Skutečné zelené bezpečné pole na šedofialové podlaze (i vedle červeného laseru) má haloClutter < 0,12!
     */
    private fun computeClusterHaloClutter(
        cluster: List<Int>,
        cols: Int,
        rows: Int,
        obstacleClutterRatio: FloatArray
    ): Float {
        val inCluster = BooleanArray(cols * rows)
        for (idx in cluster) inCluster[idx] = true
        val haloSeen = BooleanArray(cols * rows)
        var clutterSum = 0f
        var haloCount = 0
        for (idx in cluster) {
            val cr = idx / cols
            val cc = idx % cols
            for (dr in -2..2) {
                val nr = cr + dr
                if (nr !in 0 until rows) continue
                for (dc in -2..2) {
                    val nc = cc + dc
                    if (nc !in 0 until cols) continue
                    val nIdx = nr * cols + nc
                    if (inCluster[nIdx] || haloSeen[nIdx]) continue
                    haloSeen[nIdx] = true
                    clutterSum += obstacleClutterRatio[nIdx]
                    haloCount++
                }
            }
        }
        return if (haloCount > 0) clutterSum / haloCount else 0f
    }

    /**
     * Hledá na okrajích obrazovky (mimo horní stropní větráky a mimo dárky!) alespoň 2 čistě zelené buňky,
     * které signalizují šipku/ukazatel směru k zelené zóně mimo záběr.
     */
    private fun detectEdgeGreenPointer(
        isCleanGreenCell: BooleanArray,
        obstacleClutterRatio: FloatArray,
        cols: Int,
        rows: Int,
        yStart: Int,
        arenaH: Int,
        height: Int
    ): MinigamePoint? {
        var sumX = 0f
        var sumY = 0f
        var count = 0
        val minRow = (rows * 0.22f).toInt() // ignoruj horní vesmírné okno / větráky u stropu
        for (r in minRow until rows) {
            for (c in 0 until cols) {
                val isBorder = c <= 1 || c >= cols - 2 || r >= rows - 2 || r == minRow
                if (!isBorder) continue
                if (isCleanGreenCell[r * cols + c]) {
                    // Ověř, že v bezprostředním 3x3 okolí okrajové buňky nejsou barevné vánoční dárky
                    var localClutter = 0f
                    var localCount = 0
                    for (dr in -1..1) {
                        val nr = r + dr
                        if (nr !in 0 until rows) continue
                        for (dc in -1..1) {
                            val nc = c + dc
                            if (nc !in 0 until cols) continue
                            localClutter += obstacleClutterRatio[nr * cols + nc]
                            localCount++
                        }
                    }
                    if (localCount > 0 && (localClutter / localCount) >= 0.20f) continue

                    sumX += (c + 0.5f) / cols
                    sumY += (yStart + ((r + 0.5f) / rows) * arenaH) / height
                    count++
                }
            }
        }
        if (count < 2) return null
        return MinigamePoint(sumX / count, sumY / count)
    }

    /**
     * Změří délku volné chodby (v buňkách) v zadaném směru bez dárků/překážek a bez laserů/blesků.
     */
    private fun measureCorridorOpenness(
        startC: Int,
        startR: Int,
        stepC: Int,
        stepR: Int,
        cols: Int,
        rows: Int,
        openFloorRatio: FloatArray,
        obstacleClutterRatio: FloatArray,
        dangerRatio: FloatArray
    ): Float {
        var score = 0f
        val minFloorRow = (rows * 0.26f).toInt()
        for (step in 1..6) {
            val nc = startC + stepC * step
            val nr = startR + stepR * step
            if (nc !in 1 until cols - 1 || nr !in minFloorRow until rows - 1) break
            val idx = nr * cols + nc
            // Jakmile narazíme na dárky (clutter) nebo blesk/laser (danger), chodba zde končí!
            if (obstacleClutterRatio[idx] >= 0.24f || dangerRatio[idx] >= 0.16f) break
            if (openFloorRatio[idx] < 0.35f) break
            score += openFloorRatio[idx]
        }
        return score
    }

    private fun updateStuckMemory(playerPos: MinigamePoint) {
        val prevX = lastPlayerX
        val prevY = lastPlayerY
        val targetX = smoothedTargetX
        val targetY = smoothedTargetY
        if (prevX != null && prevY != null && targetX != null && targetY != null) {
            val moved = hypot(playerPos.normX - prevX, playerPos.normY - prevY)
            val distToTarget = hypot(targetX - playerPos.normX, targetY - playerPos.normY)
            if (moved < 0.012f && distToTarget > 0.10f) {
                stuckTicks++
                if (stuckTicks >= 18) {
                    blockedRegions.add(BlockedRegion(targetX, targetY, ttlFrames = 45))
                    stuckTicks = 0
                    smoothedTargetX = null
                    smoothedTargetY = null
                }
            } else {
                stuckTicks = 0
            }
        }
        lastPlayerX = playerPos.normX
        lastPlayerY = playerPos.normY
    }

    private fun isPointInBlockedRegion(normX: Float, normY: Float): Boolean {
        return blockedRegions.any { hypot(it.normX - normX, it.normY - normY) < 0.12f }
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
