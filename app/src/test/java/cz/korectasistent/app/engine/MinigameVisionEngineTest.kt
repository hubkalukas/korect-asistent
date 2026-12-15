package cz.korectasistent.app.engine

import cz.korectasistent.app.model.KahootGameMode
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinigameVisionEngineTest {

    @Test
    fun detectsGreenSafeZoneAndSteersAwayFromRedLaser() {
        val width = 180
        val height = 280
        val darkBg = 0xFF111827.toInt()
        val emeraldSafe = 0xFF10B981.toInt()
        val redLaser = 0xFFEF4444.toInt()
        val cyanPlayer = 0xFF22D3EE.toInt()

        val pixels = IntArray(width * height) { darkBg }

        // Červený laser v pravém dolním pruhu (y = 200..235)
        for (y in 200 until 235) {
            for (x in 15 until 165) {
                pixels[y * width + x] = redLaser
            }
        }

        // Zelená bezpečná zóna v levém horním kvadrantu (střed ~ x=45/180=0.25, y=84/280=0.30)
        for (y in 62 until 106) {
            for (x in 22 until 68) {
                pixels[y * width + x] = emeraldSafe
            }
        }

        // Hráč uprostřed dole (x=120, y=170)
        for (y in 162 until 178) {
            for (x in 112 until 128) {
                pixels[y * width + x] = cyanPlayer
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)

        assertNotNull("Musí najít cíl zeleného pole", frame.safeTarget)
        val target = frame.safeTarget!!
        assertTrue("Cíl X má být v levé části (nalezeno ${target.normX})", target.normX in 0.15f..0.38f)
        assertTrue("Cíl Y má být v horní části (nalezeno ${target.normY})", target.normY in 0.20f..0.42f)
        assertTrue("Směrový vektor musí mířit doleva (dx=${frame.steeringDx})", frame.steeringDx < -0.3f)
        assertTrue("Směrový vektor musí mířit nahoru (dy=${frame.steeringDy})", frame.steeringDy < -0.3f)
        assertTrue("Musí detekovat červenou nebezpečnou zónu", frame.dangerZones.isNotEmpty())
    }

    @Test
    fun detectsGoldTreasureInTreasureTroveAndIgnoresRedHazard() {
        val width = 140
        val height = 200
        val bg = 0xFF1E1B4B.toInt()
        val gold = 0xFFFACC15.toInt()
        val redBomb = 0xFFEF4444.toInt()

        val pixels = IntArray(width * height) { bg }

        // Červená bomba vlevo
        for (y in 90 until 120) {
            for (x in 15 until 45) {
                pixels[y * width + x] = redBomb
            }
        }
        // Zlatý poklad vpravo (střed x ~ 0.78)
        for (y in 70 until 100) {
            for (x in 95 until 125) {
                pixels[y * width + x] = gold
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.TREASURE_TROVE)

        assertTrue("Má tapnout na zlatý poklad", frame.shouldTapTarget)
        val target = frame.safeTarget
        assertNotNull(target)
        assertTrue("Cíl X má být na zlatém pokladu vpravo (${target!!.normX})", target.normX > 0.65f)
    }

    @Test
    fun detectsAlignedTowerBlockInTallestTower() {
        val width = 140
        val height = 200
        val bg = 0xFF0F172A.toInt()
        val block = 0xFF6366F1.toInt()

        val pixels = IntArray(width * height) { bg }
        // Blok přesně na středu v horní třetině (x = 55..85, y = 45..70)
        for (y in 45 until 70) {
            for (x in 55 until 85) {
                pixels[y * width + x] = block
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.TALLEST_TOWER)

        assertTrue("Vycentrovaný blok má spustit položení (tap)", frame.shouldTapTarget)
    }

    @Test
    fun ignoresMulticolorChristmasPresentsWithSmallGreenRibbon() {
        val width = 180
        val height = 280
        val lavenderFloor = 0xFFA286A5.toInt() // rovnoměrná šedofialová podlaha z Robot Runu
        val presentRed = 0xFFD92638.toInt()
        val presentPurple = 0xFF7C3AED.toInt()
        val presentOrange = 0xFFF97316.toInt()
        val tinyGreenRibbon = 0xFF22C55E.toInt()

        val pixels = IntArray(width * height) { lavenderFloor }

        // Vpravo dárky (multicolor clutter: červená, fialová, oranžová + malý zelený proužek)
        for (y in 120 until 240) {
            for (x in 115 until 170) {
                pixels[y * width + x] = when ((x + y) % 5) {
                    0 -> presentRed
                    1 -> presentPurple
                    2 -> presentOrange
                    3 -> presentRed
                    else -> tinyGreenRibbon
                }
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)

        // Nesmí se nechat napálit zelenou stuhou na dárcích a poslat hráče doprava do překážek (x > 0.65)!
        val target = frame.safeTarget
        if (target != null) {
            assertTrue("Nesmí mířit do dárků vpravo (target.normX=${target.normX})", target.normX < 0.62f)
        }
        assertTrue("Musí vědět, že skutečné zelené pole nesvítí", frame.safeZoneConfidence < 0.4f)
    }

    @Test
    fun calmExplorePatrolHoldsSteadyDirectionAndNeverWalksIntoPresents() {
        val width = 180
        val height = 280
        val lavenderFloor = 0xFFA286A5.toInt()
        val presentRed = 0xFFD92638.toInt()
        val presentPurple = 0xFF7C3AED.toInt()

        val pixels = IntArray(width * height) { lavenderFloor }
        // Dárky blokují pravou stranu (x >= 115) — realistický vícebarevný vzor dárků a mašlí
        for (y in 80 until 250) {
            for (x in 115 until 175) {
                pixels[y * width + x] = if (((x / 3) + (y / 3)) % 2 == 0) presentRed else presentPurple
            }
        }

        val engine = MinigameVisionEngine()
        // První snímky musí zůstat klidné (rozhlížení bez cukání)
        val first = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
        assertTrue("Na prvním snímku nesmí cukat", first.steeringDx == 0f && first.steeringDy == 0f)

        // Po ~0,65 s (10 snímků) se spustí klidný průzkum
        var patrolStart = first
        for (i in 1..11) {
            patrolStart = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
        }
        assertNotNull("Po pauze má spustit klidný průzkum volné chodby", patrolStart.safeTarget)
        assertTrue("Nesmí mířit doprava do dárků (dx=${patrolStart.steeringDx})", patrolStart.steeringDx <= 0f)

        // Následujících 6 snímků musí držet STEJNÝ klidný směr (žádné šílení/přepínání sem-tam)
        for (i in 1..6) {
            val next = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
            assertTrue(
                "Průzkum musí držet klidný směr bez cukání",
                next.steeringDx == patrolStart.steeringDx && next.steeringDy == patrolStart.steeringDy
            )
        }
    }

    @Test
    fun ignoresLargeGreenGiftBoxSurroundedByPurpleAndOrangePresents() {
        val width = 180
        val height = 280
        val lavenderFloor = 0xFFA286A5.toInt()
        val brightGreenGift = 0xFF55E655.toInt()
        val purpleRibbon = 0xFF7C3AED.toInt()
        val orangeBow = 0xFFF97316.toInt()
        val blueBox = 0xFF2563EB.toInt()

        val pixels = IntArray(width * height) { lavenderFloor }

        // Hromada fialovo-oranžovo-modrých vánočních dárků vpravo (x = 100..170, y = 120..240)
        for (y in 120 until 240) {
            for (x in 100 until 170) {
                pixels[y * width + x] = when (((x / 6) + (y / 6)) % 3) {
                    0 -> purpleRibbon
                    1 -> orangeBow
                    else -> blueBox
                }
            }
        }
        // Uprostřed hromady dárků je větší jasně zelená krabička dárku (30x30 px ~ 9 buněk!)
        for (y in 165 until 195) {
            for (x in 118 until 148) {
                pixels[y * width + x] = brightGreenGift
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)

        assertTrue(
            "Halo clutter filtr musí zamítnout zelený dárek obklopený fialovo-oranžovými krabicemi (conf=${frame.safeZoneConfidence})",
            frame.safeZoneConfidence < 0.35f
        )
        assertTrue(
            "Nesmí hlásit nalezení zeleného pole u vánočního dárku (desc=${frame.actionDescriptionCz})",
            !frame.actionDescriptionCz.contains("Zelené pole")
        )
    }
}
