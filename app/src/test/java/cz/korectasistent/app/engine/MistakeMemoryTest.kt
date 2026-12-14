package cz.korectasistent.app.engine

import cz.korectasistent.app.data.MistakeMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MistakeMemoryTest {

    @Test
    fun remembersEliminatedWrongAnswerEvenWhenOptionsAreShuffled() {
        val memory = MistakeMemory(context = null)
        val q = "Tiny Tim teilt mit seinem Vater. Wofür ist das ein Beispiel?"
        val optsRound1 = listOf("Egoismus", "Faulheit", "Verspieltheit", "Freundlichkeit")

        // Kolo 1: AI se spletla a klikla Egoismus -> Kahoot vrátil ŠPATNĚ
        memory.recordResult(
            questionText = q,
            optionTexts = optsRound1,
            chosenOptionTexts = listOf("Egoismus"),
            chosenTypedAnswer = null,
            wasCorrect = false
        )

        // Kolo 2: Kahoot zamíchal pořadí možností (Egoismus je teď na indexu 2!)
        val optsRound2 = listOf("Freundlichkeit", "Faulheit", "Egoismus", "Verspieltheit")
        val blocked = memory.findEliminatedWrongIndices(q, optsRound2)
        assertEquals(setOf(2), blocked)
        assertTrue(memory.getEliminatedWrongLabels(q, optsRound2).contains("Egoismus"))
    }

    @Test
    fun remembersVerifiedCorrectAnswerAcrossShuffledColors() {
        val memory = MistakeMemory(context = null)
        val q = "Kolik je 7 × 8?"
        val optsRound1 = listOf("54", "56", "64", "49")

        memory.recordResult(
            questionText = q,
            optionTexts = optsRound1,
            chosenOptionTexts = listOf("56"),
            chosenTypedAnswer = null,
            wasCorrect = true
        )

        val optsRound2 = listOf("49", "64", "54", "56")
        val verified = memory.findVerifiedCorrectIndices(q, optsRound2)
        assertEquals(listOf(3), verified)
        assertEquals(1, memory.stats().verifiedCorrectCount)
    }
}
