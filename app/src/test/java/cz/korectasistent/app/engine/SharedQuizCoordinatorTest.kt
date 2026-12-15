package cz.korectasistent.app.engine

import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.KahootPagePhase
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.model.QuizAiDecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SharedQuizCoordinatorTest {

    @Before
    fun resetCoordinator() {
        SharedQuizCoordinator.updateBotSessionState(
            running = false,
            mode = KahootGameMode.AUTO,
            phase = KahootPagePhase.UNKNOWN
        )
    }

    @Test
    fun classicModeSharesSingleQueryFromBotToOverlay() = runBlocking {
        SharedQuizCoordinator.updateBotSessionState(
            running = true,
            mode = KahootGameMode.CLASSIC_ASSIGNMENT,
            phase = KahootPagePhase.QUESTION_ACTIVE
        )
        assertTrue(SharedQuizCoordinator.isClassicSharedMode(true))

        val fp = "1#Hlavní město ČR#Brno|Praha|Ostrava|Plzeň"
        SharedQuizCoordinator.beginClassicBotSolve(fp, sharingEnabled = true)
        SharedQuizCoordinator.publishClassicBotResult(
            fingerprint = fp,
            decision = QuizAiDecision(
                correctIndices = listOf(1),
                wrongIndices = listOf(0, 2, 3),
                explanation = "Praha je hlavní město ČR.",
                modelUsed = "Gemini 3.6 Flash",
                latencyMs = 700L
            ),
            questionText = "Hlavní město ČR",
            optionTexts = listOf("Brno", "Praha", "Ostrava", "Plzeň"),
            sharingEnabled = true,
            autoPushToOverlay = false
        )

        val overlayHit = SharedQuizCoordinator.awaitOrGetClassicAnswerForOverlay(sharingEnabled = true)
        assertNotNull("Overlay musí v Klasiku okamžitě získat odpověď bez 2. API dotazu", overlayHit)
        assertEquals(OptionShape.BLUE_DIAMOND, overlayHit!!.optionShape)
        assertEquals("Praha", overlayHit.directAnswer)
        assertEquals(AnswerOrigin.SHARED_CLASSIC, overlayHit.origin)
    }

    @Test
    fun classicModeSharesSingleQueryFromOverlayToBot() {
        SharedQuizCoordinator.updateBotSessionState(
            running = true,
            mode = KahootGameMode.CLASSIC_ASSIGNMENT,
            phase = KahootPagePhase.QUESTION_ACTIVE
        )

        SharedQuizCoordinator.publishClassicOverlayResult(
            result = OverlayAnswerResult(
                optionShape = OptionShape.GREEN_SQUARE,
                correctIndices = listOf(3),
                directAnswer = "Freundlichkeit",
                explanation = "Sdílení je příklad laskavosti.",
                questionSummary = "Tiny Tim teilt mit seinem Vater. Wofür ist das ein Beispiel?",
                modelUsed = "Gemini 3.6 Flash",
                durationMs = 820L
            ),
            sharingEnabled = true
        )

        val botDecision = SharedQuizCoordinator.tryConsumeRecentOverlayAnswerForBot(
            sharingEnabled = true,
            questionText = "Tiny Tim teilt mit seinem Vater. Wofür ist das ein Beispiel?",
            optionTexts = listOf("Egoismus", "Faulheit", "Verspieltheit", "Freundlichkeit")
        )
        assertNotNull("AI bot musí převzít odpověď z Overlaye bez 2. API dotazu", botDecision)
        assertEquals(listOf(3), botDecision!!.correctIndices)
    }

    @Test
    fun robotRunModeNeverCrossSharesQuestionsBetweenBotAndOverlay() = runBlocking {
        SharedQuizCoordinator.updateBotSessionState(
            running = true,
            mode = KahootGameMode.ROBOT_RUN_SAFE_ZONE,
            phase = KahootPagePhase.QUESTION_ACTIVE
        )
        assertFalse("Robot Run nesmí používat Klasik sdílení mezi různými profily", SharedQuizCoordinator.isClassicSharedMode(true))

        val fp = "1#Otázka bota#A|B|C|D"
        SharedQuizCoordinator.publishClassicBotResult(
            fingerprint = fp,
            decision = QuizAiDecision(correctIndices = listOf(0), wrongIndices = listOf(1, 2, 3)),
            questionText = "Otázka bota",
            optionTexts = listOf("A", "B", "C", "D"),
            sharingEnabled = true,
            autoPushToOverlay = true
        )

        val overlayHit = SharedQuizCoordinator.awaitOrGetClassicAnswerForOverlay(sharingEnabled = true)
        assertNull("Overlay v Robot Runu nesmí dostat cizí otázku z jiného profilu", overlayHit)
    }
}
