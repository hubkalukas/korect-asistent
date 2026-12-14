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
}
