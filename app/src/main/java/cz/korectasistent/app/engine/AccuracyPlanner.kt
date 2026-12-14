package cz.korectasistent.app.engine

import cz.korectasistent.app.model.AccuracySnapshot
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Strategie cílové úspěšnosti se záměrnými chybami VÝHRADNĚ NA KONCI kvízu:
 * - Od začátku odpovídá na všechny otázky 100% správně.
 * - Počet povolených chyb je floor(N * (100 - targetPercent) / 100), takže výsledné %
 *   nikdy nespadne pod cílovou hranici.
 * - Průběžně započítává skutečné chyby (např. nečekaný timeout nebo omyl AI):
 *   errorsStillNeeded = max(0, maxAllowedErrors - actualWrong).
 * - Záměrně chybnou odpověď spustí TEPRVE ve chvíli, kdy remainingQuestions <= errorsStillNeeded.
 * - Pokud celkový počet otázek N zatím není znám (ani z DOMu, ani od uživatele),
 *   NIKDY neriskuje záměrnou chybu předčasně a odpovídá správně.
 */
class AccuracyPlanner(
    targetPercent: Int = 80,
    fallbackTotalQuestions: Int? = null
) {
    private var targetPercent: Int = targetPercent.coerceIn(50, 100)
    private var detectedTotalQuestions: Int? = null
    private var fallbackTotalQuestions: Int? = fallbackTotalQuestions?.takeIf { it > 0 }

    private var actualCorrect: Int = 0
    private var actualWrong: Int = 0
    private var answeredCount: Int = 0
    private var currentQuestionNumber: Int = 0

    fun reset(targetPercent: Int, fallbackTotalQuestions: Int? = null) {
        this.targetPercent = targetPercent.coerceIn(50, 100)
        this.detectedTotalQuestions = null
        this.fallbackTotalQuestions = fallbackTotalQuestions?.takeIf { it > 0 }
        this.actualCorrect = 0
        this.actualWrong = 0
        this.answeredCount = 0
        this.currentQuestionNumber = 0
    }

    /**
     * Okamžitě posune počitadlo zodpovězených otázek, aby horní HUD vždy ukazoval živý stav
     * i v módech (např. Robot Run), které v DOMu neukazují text „1 of 10“.
     */
    fun markQuestionAnswered() {
        answeredCount++
        currentQuestionNumber = max(currentQuestionNumber, answeredCount)
    }

    fun updateTargetPercent(percent: Int) {
        this.targetPercent = percent.coerceIn(50, 100)
    }

    fun updateFromDom(questionIndex: Int?, totalQuestions: Int?) {
        if (totalQuestions != null && totalQuestions >= 1) {
            detectedTotalQuestions = totalQuestions
        }
        if (questionIndex != null && questionIndex >= 1) {
            currentQuestionNumber = max(currentQuestionNumber, questionIndex)
        }
    }

    /**
     * Zavolej před odesláním odpovědi na novou otázku.
     * Vrací true, pokud MÁ AI na této otázce udělat záměrnou chybu (jsme už v koncovce).
     */
    fun shouldIntentionallyMissCurrentQuestion(
        questionIndexFromDom: Int? = null,
        totalQuestionsFromDom: Int? = null
    ): Boolean {
        updateFromDom(questionIndexFromDom, totalQuestionsFromDom)
        if (targetPercent >= 100) return false

        val total = effectiveTotalQuestions() ?: return false
        val completed = actualCorrect + actualWrong
        val currentIdx = when {
            questionIndexFromDom != null && questionIndexFromDom > 0 -> questionIndexFromDom
            currentQuestionNumber > completed -> currentQuestionNumber
            else -> completed + 1
        }
        val effectiveTotal = max(total, currentIdx)
        val remainingIncludingCurrent = (effectiveTotal - currentIdx + 1).coerceAtLeast(1)

        val maxAllowedErrors = computeMaxAllowedErrors(effectiveTotal, targetPercent)
        val errorsStillNeeded = (maxAllowedErrors - actualWrong).coerceAtLeast(0)

        return errorsStillNeeded > 0 && remainingIncludingCurrent <= errorsStillNeeded
    }

    /**
     * Zaznamená skutečný výsledek vyhodnocené otázky (z Feedback obrazovky Kahootu).
     */
    fun recordOutcome(wasCorrect: Boolean) {
        if (wasCorrect) {
            actualCorrect++
        } else {
            actualWrong++
        }
        currentQuestionNumber = max(currentQuestionNumber, actualCorrect + actualWrong)
    }

    fun snapshot(): AccuracySnapshot {
        val completed = actualCorrect + actualWrong
        val total = effectiveTotalQuestions()?.let { max(it, max(completed, currentQuestionNumber)) }
        val maxErrors = if (total != null) computeMaxAllowedErrors(total, targetPercent) else 0
        val errorsStillNeeded = (maxErrors - actualWrong).coerceAtLeast(0)
        val nextIdx = max(currentQuestionNumber, completed + 1)
        val remaining = if (total != null) (total - completed).coerceAtLeast(0) else null
        val shouldMissNext = if (total != null && remaining != null && remaining > 0) {
            errorsStillNeeded > 0 && remaining <= errorsStillNeeded
        } else {
            false
        }

        val currentPct = if (completed > 0) {
            ((actualCorrect * 100.0) / completed).roundToInt()
        } else {
            100
        }

        val projectedPct = if (total != null && total > 0) {
            val projectedWrong = actualWrong + errorsStillNeeded.coerceAtMost(remaining ?: 0)
            val projectedCorrect = (total - projectedWrong).coerceAtLeast(0)
            ((projectedCorrect * 100.0) / total).roundToInt()
        } else {
            targetPercent
        }

        val summary = when {
            total == null -> {
                "Odpovídám 100 % správně • Čekám na detekci počtu otázek N"
            }
            targetPercent >= 100 -> {
                "Cíl 100 % • Všechny otázky ($total) správně"
            }
            errorsStillNeeded == 0 -> {
                "Limit chyb vyčerpán ($actualWrong/$maxErrors) • Zbytek jedu 100 % správně"
            }
            shouldMissNext -> {
                "Koncovka! Záměrná chyba na zbývajících $errorsStillNeeded otázkách (cíl ≥ $targetPercent %)"
            }
            else -> {
                val firstErrorQuestion = (total - errorsStillNeeded + 1).coerceAtLeast(nextIdx)
                val rangeLabel = if (firstErrorQuestion >= total) "otázce $total" else "otázkách $firstErrorQuestion–$total"
                "Jedu 100 % správně • Plán chyb ($errorsStillNeeded) až na $rangeLabel"
            }
        }

        return AccuracySnapshot(
            targetPercent = targetPercent,
            totalQuestions = total,
            currentQuestionNumber = currentQuestionNumber,
            actualCorrect = actualCorrect,
            actualWrong = actualWrong,
            plannedTotalErrors = maxErrors,
            errorsStillNeeded = errorsStillNeeded,
            shouldMissNextQuestion = shouldMissNext,
            currentAccuracyPercent = currentPct,
            projectedFinalPercent = projectedPct,
            summaryCz = summary
        )
    }

    private fun effectiveTotalQuestions(): Int? = detectedTotalQuestions ?: fallbackTotalQuestions

    companion object {
        /**
         * Používá floor, aby výsledná úspěšnost NIKDY nespadla pod zadaný cíl (targetPercent).
         * Příklad: N=10, cíl 79 % -> floor(10 * 21 / 100) = 2 chyby -> 8/10 = 80 % (>= 79 %).
         * Příklad: N=10, cíl 80 % -> floor(10 * 20 / 100) = 2 chyby -> 8/10 = 80 %.
         */
        fun computeMaxAllowedErrors(totalQuestions: Int, targetPercent: Int): Int {
            if (totalQuestions <= 0 || targetPercent >= 100) return 0
            val clampedTarget = targetPercent.coerceIn(0, 100)
            val raw = totalQuestions * (100 - clampedTarget) / 100.0
            // Přidáme malou epsilon toleranci proti float nepřesnostem (např. 1.99999999 -> 2)
            return floor(raw + 1e-9).toInt().coerceIn(0, totalQuestions)
        }

        fun previewPlanTextCz(targetPercent: Int, sampleTotal: Int = 10): String {
            val errors = computeMaxAllowedErrors(sampleTotal, targetPercent)
            val correct = sampleTotal - errors
            val achieved = ((correct * 100.0) / sampleTotal).roundToInt()
            return if (errors == 0) {
                "Při $sampleTotal otázkách: všech $sampleTotal ✓ (100 %)"
            } else {
                val startErr = sampleTotal - errors + 1
                val tail = if (startErr == sampleTotal) "poslední ($sampleTotal.)" else "posledních $errors ($startErr.–$sampleTotal.)"
                "Při $sampleTotal otázkách: $correct ✓ ze startu, chyby až na $tail → $achieved % (rezerva proti timeoutu)"
            }
        }
    }
}
