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

    @Test
    fun detectsRealKahootPastelMintGreenSafeZoneAndIgnoresMauveFloorAndPresents() {
        val width = 180
        val height = 280
        // Přesné naměřené barvy z reálného Kahoot Robot Runu na Motorola Edge 50 Pro:
        val mauveFloor = 0xFFB586A8.toInt()       // H ~328°, S ~0.26, V ~0.71
        val realPastelGreen = 0xFFAEDDA5.toInt()  // H ~103°, S ~0.25, V ~0.87
        val purplePresent = 0xFF6D28D9.toInt()
        val orangeBow = 0xFFF97316.toInt()

        val pixels = IntArray(width * height) { mauveFloor }

        // Levá polovina arény = reálné pastelově zelené bezpečné pole (x = 8..72, y = 85..240)
        for (y in 85 until 240) {
            for (x in 8 until 72) {
                pixels[y * width + x] = realPastelGreen
            }
        }
        // Uprostřed sloupec vánočních dárků (x = 76..115, y = 130..230)
        for (y in 130 until 230) {
            for (x in 76 until 115) {
                pixels[y * width + x] = if (((x / 4) + (y / 4)) % 2 == 0) purplePresent else orangeBow
            }
        }

        val engine = MinigameVisionEngine()
        val frame = engine.analyzePixels(pixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)

        val target = frame.safeTarget
        assertNotNull("Musí najít reálnou pastelově zelenou zónu Kahootu", target)
        assertTrue("Musí mířit doleva do zelené zóny (targetX=${target!!.normX})", target.normX < 0.40f)
        assertTrue("Směrový vektor musí mířit doleva (dx=${frame.steeringDx})", frame.steeringDx < -0.5f)
        assertTrue("Pokrytí zelené zóny musí být > 10 % (naměřeno ${frame.greenCoveragePercent})", frame.greenCoveragePercent > 10f)
    }

    @Test
    fun staysAnchoredToOwnCenterPlayerInMultiplayerAndVerifiesFeetInsideGreenZone() {
        val width = 180
        val height = 280
        val mauveFloor = 0xFFB586A8.toInt()
        val realPastelGreen = 0xFFAEDDA5.toInt()
        val otherPlayerCyan = 0xFF22D3EE.toInt()
        val otherPlayerOrange = 0xFFF97316.toInt()

        // Scénář A: Zelená zóna je vlevo (x = 5..82), cizí hráč v azurovém tričku stojí VPRAVO (x = 135..160),
        // zatímco NÁŠ panáček (střed x=90, y=142) je jen na pravém okraji zóny -> MUSÍ jít hlouběji doleva!
        val edgePixels = IntArray(width * height) { mauveFloor }
        for (y in 80 until 230) {
            for (x in 5 until 82) {
                edgePixels[y * width + x] = realPastelGreen
            }
        }
        // Cizí hráč v azurovém tričku vpravo (nesmí unést playerPosition!)
        for (y in 120 until 165) {
            for (x in 135 until 160) {
                edgePixels[y * width + x] = otherPlayerCyan
            }
        }
        // Další hráč uvnitř zelené zóny (multiplayer dav!)
        for (y in 125 until 160) {
            for (x in 30 until 52) {
                edgePixels[y * width + x] = otherPlayerOrange
            }
        }

        val engine = MinigameVisionEngine()
        val edgeFrame = engine.analyzePixels(edgePixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
        val ownPos = edgeFrame.playerPosition
        assertNotNull(ownPos)
        assertTrue(
            "Vlastní panáček musí zůstat ukotven uprostřed (~0.50), ne u cizího hráče vpravo (${ownPos!!.normX})",
            ownPos.normX in 0.45f..0.55f
        )
        assertTrue(
            "Na okraji zóny ještě NENÍ v bezpečí — musí jít hlouběji doleva (dx=${edgeFrame.steeringDx})",
            edgeFrame.steeringDx < -0.4f && edgeFrame.shouldTapTarget
        )

        // Scénář B: Náš panáček (střed 90, 142) už je CELÝ obklopen zelenou zónou (x = 30..150, y = 80..210) -> v bezpečí ✓
        val insidePixels = IntArray(width * height) { mauveFloor }
        for (y in 80 until 210) {
            for (x in 30 until 150) {
                insidePixels[y * width + x] = realPastelGreen
            }
        }
        val insideFrame = engine.analyzePixels(insidePixels, width, height, KahootGameMode.ROBOT_RUN_SAFE_ZONE)
        assertTrue(
            "Když je pod nohama plně zelená zóna, má zastavit v bezpečí (dx=${insideFrame.steeringDx}, dy=${insideFrame.steeringDy})",
            insideFrame.steeringDx == 0f && insideFrame.steeringDy == 0f && !insideFrame.shouldTapTarget
        )
    }
}
