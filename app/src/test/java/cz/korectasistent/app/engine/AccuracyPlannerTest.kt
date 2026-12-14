package cz.korectasistent.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccuracyPlannerTest {

    @Test
    fun intentionalErrorsHappenOnlyAtTheVeryEnd_10Questions80Percent() {
        val planner = AccuracyPlanner(targetPercent = 80)

        // Otázky 1..8 musí být VŽDY správně (0 záměrných chyb ze začátku)
        for (q in 1..8) {
            assertFalse("Otázka $q nesmí být záměrně špatně", planner.shouldIntentionallyMissCurrentQuestion(q, 10))
            planner.recordOutcome(true)
        }
        // Teprve otázky 9 a 10 jsou záměrně špatně (2 chyby na konci = 80 %)
        assertTrue("Otázka 9 má být záměrná chyba", planner.shouldIntentionallyMissCurrentQuestion(9, 10))
        planner.recordOutcome(false)
        assertTrue("Otázka 10 má být záměrná chyba", planner.shouldIntentionallyMissCurrentQuestion(10, 10))
        planner.recordOutcome(false)

        val snap = planner.snapshot()
        assertEquals(8, snap.actualCorrect)
        assertEquals(2, snap.actualWrong)
        assertEquals(80, snap.currentAccuracyPercent)
    }

    @Test
    fun accidentalTimeoutMidQuizPreventsDroppingBelowTarget() {
        val planner = AccuracyPlanner(targetPercent = 79)
        // U 10 otázek a cíle 79 % je maxAllowedErrors = floor(2.1) = 2 -> 80 % (>= 79 %)

        // Otázka 1-2 správně
        for (q in 1..2) {
            assertFalse(planner.shouldIntentionallyMissCurrentQuestion(q, 10))
            planner.recordOutcome(true)
        }
        // Otázka 3: nečekaný timeout / chyba!
        assertFalse(planner.shouldIntentionallyMissCurrentQuestion(3, 10))
        planner.recordOutcome(false)

        // Teď zbývá už jen 1 povolená chyba -> otázky 4..9 musí být SPRÁVNĚ!
        for (q in 4..9) {
            assertFalse("Po nehodě musí otázka $q zůstat správně", planner.shouldIntentionallyMissCurrentQuestion(q, 10))
            planner.recordOutcome(true)
        }

        // Až poslední otázka 10 udělá zbývající 1 chybu -> výsledek 8/10 = 80 % (nespadlo pod 79 %!)
        assertTrue(planner.shouldIntentionallyMissCurrentQuestion(10, 10))
        planner.recordOutcome(false)

        val snap = planner.snapshot()
        assertEquals(8, snap.actualCorrect)
        assertEquals(2, snap.actualWrong)
        assertTrue("Úspěšnost nesmí spadnout pod 79 %", snap.currentAccuracyPercent >= 79)
    }

    @Test
    fun ifAccidentsAlreadyExhaustedBudget_zeroIntentionalErrorsAtEnd() {
        val planner = AccuracyPlanner(targetPercent = 80)

        // Dvě nechtěné chyby hned na začátku
        planner.shouldIntentionallyMissCurrentQuestion(1, 10)
        planner.recordOutcome(false)
        planner.shouldIntentionallyMissCurrentQuestion(2, 10)
        planner.recordOutcome(false)

        // Zbývajících 8 otázek musí AI odpovídat VŠECHNY správně
        for (q in 3..10) {
            assertFalse("Budget chyb je vyčerpán, otázka $q musí být správně", planner.shouldIntentionallyMissCurrentQuestion(q, 10))
            planner.recordOutcome(true)
        }

        assertEquals(80, planner.snapshot().currentAccuracyPercent)
    }

    @Test
    fun unknownTotalQuestionsNeverMakesPrematureIntentionalError() {
        val planner = AccuracyPlanner(targetPercent = 70, fallbackTotalQuestions = null)
        for (q in 1..15) {
            assertFalse(
                "Bez známého N nesmí nikdy riskovat předčasnou chybu",
                planner.shouldIntentionallyMissCurrentQuestion(q, null)
            )
            planner.recordOutcome(true)
        }
    }

    @Test
    fun target100PercentNeverMisses() {
        val planner = AccuracyPlanner(targetPercent = 100)
        for (q in 1..12) {
            assertFalse(planner.shouldIntentionallyMissCurrentQuestion(q, 12))
            planner.recordOutcome(true)
        }
        assertEquals(100, planner.snapshot().currentAccuracyPercent)
    }
}
