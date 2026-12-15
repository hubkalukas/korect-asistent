package cz.korectasistent.app.engine

import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.KahootPagePhase
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.model.QuizAiDecision
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sdílený mozek mezi autonomním AI hráčem (WebView) a plovoucím Rohovým Overlayem (cerect asstent 2):
 *
 * 1) KLASICKÝ MÓD (Klasik / Assignment — všichni hráči vidí stejnou otázku současně):
 *    - Používá se STRICTNĚ JEDEN Gemini API dotaz na otázku!
 *    - Pokud bot vyřeší otázku první, okamžitě sdílí odpověď do Rohového Overlaye (0 extra API dotazů).
 *    - Pokud uživatel klepne na Rohový Overlay během běžícího dotazu bota, počká na TEN SAMÝ dotaz (0 duplicit!).
 *    - Pokud uživatel klepne na Rohový Overlay jako první, AI bot si odpověď převezme (0 extra API dotazů).
 *
 * 2) ROBOT RUN A NEZÁVISLÉ MÓDY (každý profil má jinou otázku / jiné pořadí):
 *    - Sdílení „aktuální společné otázky“ je VYPNUTO (nikdy nepomíchá otázku z jiného profilu!).
 *    - Každá část si řeší svou otázku zvlášť NEBO ji okamžitě vezme ze společného trvalého úložiště
 *      (MistakeMemory + VisualAnswerCache) s 0 API dotazy!
 */
object SharedQuizCoordinator {

    private const val CLASSIC_SHARE_WINDOW_MS = 25_000L

    private val lock = Any()

    private val _botRunning = MutableStateFlow(false)
    val botRunning: StateFlow<Boolean> = _botRunning.asStateFlow()

    private val _activeMode = MutableStateFlow(KahootGameMode.AUTO)
    val activeMode: StateFlow<KahootGameMode> = _activeMode.asStateFlow()

    private val _botPhase = MutableStateFlow(KahootPagePhase.UNKNOWN)
    val botPhase: StateFlow<KahootPagePhase> = _botPhase.asStateFlow()

    private val _classicAutoPush = MutableSharedFlow<OverlayAnswerResult>(extraBufferCapacity = 4)
    val classicAutoPush: SharedFlow<OverlayAnswerResult> = _classicAutoPush.asSharedFlow()

    private var activeClassicFingerprint: String? = null
    private var activeClassicAnswer: OverlayAnswerResult? = null
    private var activeClassicDecision: QuizAiDecision? = null
    private var activeClassicTimestamp: Long = 0L
    private var inFlightClassicDeferred: CompletableDeferred<OverlayAnswerResult?>? = null

    fun updateBotSessionState(running: Boolean, mode: KahootGameMode, phase: KahootPagePhase) {
        _botRunning.value = running
        _activeMode.value = mode
        _botPhase.value = phase

        // Jakmile hra přejde ze staré otázky na scoreboard / novou přípravu / konec, uvolni starou Klasik cache
        if (!running || phase == KahootPagePhase.QUESTION_LOADING || phase == KahootPagePhase.SCOREBOARD || phase == KahootPagePhase.PODIUM) {
            synchronized(lock) {
                activeClassicFingerprint = null
                activeClassicAnswer = null
                activeClassicDecision = null
                inFlightClassicDeferred?.complete(null)
                inFlightClassicDeferred = null
            }
        }
    }

    /**
     * Vrací true, pokud běží klasický synchronizovaný kvíz (stejná otázka pro oba profily).
     * V Robot Runu a ostatních self-paced / nezávislých minihrách vrací VŽDY false!
     */
    fun isClassicSharedMode(sharingEnabledInSettings: Boolean): Boolean {
        if (!sharingEnabledInSettings) return false
        val mode = _activeMode.value
        return when (mode) {
            KahootGameMode.ROBOT_RUN_SAFE_ZONE,
            KahootGameMode.TREASURE_TROVE,
            KahootGameMode.TALLEST_TOWER,
            KahootGameMode.SUBMARINE_SQUAD,
            KahootGameMode.COLOR_KINGDOMS -> false
            KahootGameMode.CLASSIC_ASSIGNMENT,
            KahootGameMode.AUTO -> _botRunning.value
        }
    }

    /**
     * AI Bot v Klasik módu zkontroluje, zda Rohový Overlay už danou otázku právě vyřešil (1 dotaz!).
     */
    fun tryConsumeRecentOverlayAnswerForBot(
        sharingEnabled: Boolean,
        questionText: String,
        optionTexts: List<String>
    ): QuizAiDecision? {
        if (!isClassicSharedMode(sharingEnabled)) return null
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val cached = activeClassicAnswer ?: return null
            if (now - activeClassicTimestamp > CLASSIC_SHARE_WINDOW_MS) return null
            // Pokud máme text otázky na obou stranách a zjevně jde o jinou otázku, nepoužijeme starou cache
            if (questionText.isNotBlank() && cached.questionSummary.isNotBlank() &&
                !looksLikeSameQuestion(questionText, cached.questionSummary)
            ) {
                return null
            }
            val existingDecision = activeClassicDecision
            if (existingDecision != null) {
                return existingDecision.copy(
                    modelUsed = "Sdíleno z Overlaye (0 API)",
                    latencyMs = 2L
                )
            }
            val correctIdx = resolveCorrectIndexForBot(cached, optionTexts)
            if (correctIdx != null) {
                val wrong = (0 until optionTexts.size.coerceAtLeast(2)).filter { it != correctIdx }
                return QuizAiDecision(
                    correctIndices = listOf(correctIdx),
                    wrongIndices = wrong,
                    typedAnswer = cached.directAnswer.takeIf { it.isNotBlank() },
                    confidence = 0.95,
                    explanation = "Sdílená odpověď z Rohového Overlaye (ušetřen 1 API dotaz).",
                    modelUsed = "Sdíleno z Overlaye (0 API)",
                    latencyMs = 2L
                )
            }
            return null
        }
    }

    /**
     * AI Bot ohlásí, že právě začíná posílat 1 Gemini dotaz na Klasik otázku — Rohový Overlay
     * si na něj může rovnou počkat místo posílání druhého dotazu!
     */
    fun beginClassicBotSolve(fingerprint: String, sharingEnabled: Boolean) {
        if (!isClassicSharedMode(sharingEnabled)) return
        synchronized(lock) {
            if (activeClassicFingerprint != fingerprint) {
                activeClassicFingerprint = fingerprint
                activeClassicAnswer = null
                activeClassicDecision = null
                inFlightClassicDeferred?.complete(null)
                inFlightClassicDeferred = CompletableDeferred()
            }
        }
    }

    /**
     * AI Bot dokončil 1 Gemini dotaz -> uloží výsledek do sdílené Klasik cache a volitelně jej rovnou
     * zobrazí v Rohovém Overlayi!
     */
    fun publishClassicBotResult(
        fingerprint: String,
        decision: QuizAiDecision,
        questionText: String,
        optionTexts: List<String>,
        sharingEnabled: Boolean,
        autoPushToOverlay: Boolean
    ) {
        if (!isClassicSharedMode(sharingEnabled)) return
        val firstIdx = decision.correctIndices.firstOrNull()
        val shape = OptionShape.fromIndex(firstIdx)
        val directText = decision.typedAnswer?.takeIf { it.isNotBlank() }
            ?: decision.correctIndices.mapNotNull { optionTexts.getOrNull(it)?.takeIf { t -> t.isNotBlank() } }
                .joinToString(" + ")
                .ifBlank { if (shape != OptionShape.UNKNOWN) "${shape.symbol} ${shape.czechName}" else "Odpověď" }

        val overlayResult = OverlayAnswerResult(
            optionShape = shape,
            correctIndices = decision.correctIndices,
            directAnswer = directText,
            explanation = decision.explanation.ifBlank { "Sdíleno z AI hráče (1 API dotaz pro oba profily)." },
            questionSummary = questionText.take(140),
            modelUsed = decision.modelUsed,
            durationMs = decision.latencyMs,
            origin = AnswerOrigin.SHARED_CLASSIC
        )

        val deferredToComplete: CompletableDeferred<OverlayAnswerResult?>?
        synchronized(lock) {
            activeClassicFingerprint = fingerprint
            activeClassicAnswer = overlayResult
            activeClassicDecision = decision
            activeClassicTimestamp = System.currentTimeMillis()
            deferredToComplete = inFlightClassicDeferred
            inFlightClassicDeferred = null
        }
        deferredToComplete?.complete(overlayResult)

        if (autoPushToOverlay) {
            _classicAutoPush.tryEmit(overlayResult)
        }
    }

    fun cancelClassicBotSolve(fingerprint: String) {
        synchronized(lock) {
            if (activeClassicFingerprint == fingerprint) {
                inFlightClassicDeferred?.complete(null)
                inFlightClassicDeferred = null
            }
        }
    }

    /**
     * Rohový Overlay v Klasik módu si nejdřív zkontroluje sdílenou odpověď (nebo počká na běžící dotaz AI bota),
     * aby se na jednu otázku NIKDY neposílaly 2 dotazy!
     */
    suspend fun awaitOrGetClassicAnswerForOverlay(sharingEnabled: Boolean): OverlayAnswerResult? {
        if (!isClassicSharedMode(sharingEnabled)) return null
        val now = System.currentTimeMillis()
        val pending: CompletableDeferred<OverlayAnswerResult?>?
        synchronized(lock) {
            val cached = activeClassicAnswer
            if (cached != null && now - activeClassicTimestamp <= CLASSIC_SHARE_WINDOW_MS) {
                return cached.copy(
                    origin = AnswerOrigin.SHARED_CLASSIC,
                    durationMs = 2L
                )
            }
            pending = inFlightClassicDeferred
        }
        if (pending != null) {
            val awaited = withTimeoutOrNull(8500L) { pending.await() }
            if (awaited != null) {
                return awaited.copy(origin = AnswerOrigin.SHARED_CLASSIC)
            }
        }
        return null
    }

    /**
     * Když uživatel v Klasik módu klepne na Rohový Overlay jako první, uloží výsledek pro AI bota.
     */
    fun publishClassicOverlayResult(result: OverlayAnswerResult, sharingEnabled: Boolean) {
        if (!isClassicSharedMode(sharingEnabled)) return
        synchronized(lock) {
            activeClassicAnswer = result
            activeClassicDecision = null
            activeClassicTimestamp = System.currentTimeMillis()
        }
    }

    private fun resolveCorrectIndexForBot(
        overlay: OverlayAnswerResult,
        optionTexts: List<String>
    ): Int? {
        // 1. Pokud přesně sedí text odpovědi na některé tlačítko (funguje i při přeházených barvách)
        val normDirect = overlay.directAnswer.trim().lowercase()
        if (normDirect.isNotBlank()) {
            val textHit = optionTexts.indexOfFirst { opt ->
                val normOpt = opt.trim().lowercase()
                normOpt.isNotBlank() && (normOpt == normDirect || normDirect.contains(normOpt) || normOpt.contains(normDirect))
            }
            if (textHit >= 0) return textHit
        }
        // 2. Jinak použij barvu/symbol (v Klasiku jsou barvy shodné)
        val shapeIdx = overlay.optionShape.index
        if (shapeIdx in optionTexts.indices) return shapeIdx
        return overlay.correctIndices.firstOrNull()?.takeIf { it in optionTexts.indices }
    }

    private fun looksLikeSameQuestion(a: String, b: String): Boolean {
        val tokensA = a.lowercase().split(Regex("""\W+""")).filter { it.length >= 3 }.toSet()
        val tokensB = b.lowercase().split(Regex("""\W+""")).filter { it.length >= 3 }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return true
        val overlap = tokensA.intersect(tokensB).size
        return overlap >= 2 || (overlap.toFloat() / minOf(tokensA.size, tokensB.size).toFloat()) >= 0.35f
    }
}
