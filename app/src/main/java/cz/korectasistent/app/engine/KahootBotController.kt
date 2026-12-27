package cz.korectasistent.app.engine

import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Base64
import android.util.Log
import android.view.PixelCopy
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.korectasistent.app.data.GeminiQuizClient
import cz.korectasistent.app.data.MistakeMemory
import cz.korectasistent.app.data.SecureKeyVault
import cz.korectasistent.app.data.VisualAnswerCache
import cz.korectasistent.app.service.CornerOverlayService
import cz.korectasistent.app.service.KahootKeepAliveService
import cz.korectasistent.app.service.WatchNotifier
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.model.BotLogEntry
import cz.korectasistent.app.model.BotUiState
import cz.korectasistent.app.model.FeedbackOutcome
import cz.korectasistent.app.model.KahootDomSnapshot
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.KahootOptionDom
import cz.korectasistent.app.model.KahootPagePhase
import cz.korectasistent.app.model.LogSeverity
import cz.korectasistent.app.model.MinigameControlMode
import cz.korectasistent.app.model.QuestionType
import cz.korectasistent.app.model.ResponseSpeed
import cz.korectasistent.app.model.SessionConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Hlavní orchestrátor AI hráče Korect Asistent:
 * - Řídí životní cyklus Kahoot WebView (připojení přes PIN/URL, přezdívka, otázky, Scoreboard, Podium)
 * - Aplikuje strategii „špatné otázky až na úplný konec“ (AccuracyPlanner)
 * - Během akčních miniher (Robot Run / Zelené pole, Treasure Trove, Tallest Tower, Submarine, Color Kingdoms)
 *   přepíná na rychlou 15 FPS CV smyčku + nativní dotykové gesta a směrové klávesy
 */
class KahootBotController(application: Application) : AndroidViewModel(application) {

    val vault = SecureKeyVault(application)
    private val mistakeMemory = MistakeMemory(application)
    private val visualCache = VisualAnswerCache(application)
    private val geminiClient = GeminiQuizClient()
    private val accuracyPlanner = AccuracyPlanner()
    private val visionEngine = MinigameVisionEngine()
    private val touchInjector = TouchInjector()

    private var webViewRef: WeakReference<WebView>? = null
    private var domLoopJob: Job? = null
    private var minigameLoopJob: Job? = null
    private var logIdCounter = 1L

    private val _config = MutableStateFlow(
        SessionConfig(
            nickname = vault.getLastNickname(),
            targetAccuracyPercent = vault.getDefaultTargetPercent(),
            gameMode = vault.getDefaultMode(),
            responseSpeed = vault.getDefaultSpeed(),
            controlMode = vault.getDefaultControlMode(),
            showCvOverlay = vault.isShowCvOverlay(),
            hapticFeedback = vault.isHapticEnabled()
        )
    )
    val config: StateFlow<SessionConfig> = _config.asStateFlow()

    private val _uiState = MutableStateFlow(
        BotUiState(
            hasApiKey = vault.hasApiKey(),
            maskedApiKey = vault.getMaskedApiKey(),
            hasBotApiKey = vault.hasBotApiKey(),
            maskedBotApiKey = vault.getMaskedBotApiKey(),
            accuracy = accuracyPlanner.snapshot(),
            learnedVerifiedCount = mistakeMemory.stats().verifiedCorrectCount,
            learnedEliminatedMistakesCount = mistakeMemory.stats().eliminatedMistakesCount
        )
    )
    val uiState: StateFlow<BotUiState> = _uiState.asStateFlow()

    // Stav deduplikace pro otázky a zpětnou vazbu
    private var lastSubmittedPinAt = 0L
    private var lastSubmittedNickAt = 0L
    private var lastSolvedFingerprint: String? = null
    private var lastSolvedAt: Long = 0L
    private var lastChosenIndices: List<Int> = emptyList()
    private var lastAnsweredQuestionText: String = ""
    private var lastAnsweredOptionTexts: List<String> = emptyList()
    private var lastAnsweredChosenTexts: List<String> = emptyList()
    private var lastAnsweredTypedText: String? = null
    private var retryCountForCurrentQuestion: Int = 0
    private var solvingInProgress = false
    private var awaitingFeedbackForQuestion = false
    private var lastNextClickAt = 0L
    private var lastMinigameDomClickAt = 0L
    private var autoDetectedMode: KahootGameMode = KahootGameMode.AUTO
    private var podiumLoggedForSession: Boolean = false
    private var latestBoostX: Float = 0.50f
    private var latestBoostY: Float = 0.78f
    private var latestHasBoostButton: Boolean = false
    private var lastCorrectInventoryCount: Int = 0

    fun attachWebView(webView: WebView?) {
        webViewRef = webView?.let { WeakReference(it) }
    }

    fun updateConfig(transform: (SessionConfig) -> SessionConfig) {
        _config.update(transform)
        val current = _config.value
        vault.saveLastNickname(current.nickname)
        vault.saveDefaultTargetPercent(current.targetAccuracyPercent)
        vault.saveDefaultMode(current.gameMode)
        vault.saveDefaultSpeed(current.responseSpeed)
        vault.saveDefaultControlMode(current.controlMode)
        vault.saveShowCvOverlay(current.showCvOverlay)
        vault.saveHapticEnabled(current.hapticFeedback)
        accuracyPlanner.updateTargetPercent(current.targetAccuracyPercent)
        _uiState.update { it.copy(accuracy = accuracyPlanner.snapshot()) }
    }

    fun saveApiKey(rawKey: String) {
        vault.saveApiKey(rawKey)
        refreshApiKeyState()
        addLog("Hlavní API klíč uložen", "Zašifrováno v Android Keystore.", LogSeverity.SUCCESS)
    }

    fun clearApiKey() {
        vault.clearApiKey()
        refreshApiKeyState()
        addLog("Hlavní API klíč odstraněn", "Zadej nový klíč před spuštěním hry.", LogSeverity.WARNING)
    }

    fun saveBotApiKey(rawKey: String) {
        vault.saveBotApiKey(rawKey)
        refreshApiKeyState()
        addLog("2. API klíč uložen (Robot Run)", "AI bot v Robot Runu pojede na vlastní klíč bez čekání na tvůj Overlay.", LogSeverity.SUCCESS)
    }

    fun clearBotApiKey() {
        vault.clearBotApiKey()
        refreshApiKeyState()
        addLog("2. API klíč odstraněn", "AI bot i Overlay budou používat hlavní klíč č. 1.", LogSeverity.INFO)
    }

    suspend fun testApiKey(candidateKey: String? = null): Result<String> {
        val key = candidateKey?.takeIf { it.isNotBlank() } ?: vault.getApiKey().orEmpty()
        return geminiClient.testApiKey(key)
    }

    fun clearMistakeMemory() {
        mistakeMemory.clearAll()
        visualCache.clearAll()
        refreshMemoryStats()
        addLog("Úložiště odpovědí vymazáno", "Paměť otázek i vizuální cache overlaye byly vyčištěny.", LogSeverity.INFO)
    }

    fun visualCacheSize(): Int = visualCache.size()

    private fun refreshMemoryStats() {
        val s = mistakeMemory.stats()
        _uiState.update {
            it.copy(
                learnedVerifiedCount = s.verifiedCorrectCount,
                learnedEliminatedMistakesCount = s.eliminatedMistakesCount
            )
        }
    }

    private fun refreshApiKeyState() {
        _uiState.update {
            it.copy(
                hasApiKey = vault.hasApiKey(),
                maskedApiKey = vault.getMaskedApiKey(),
                hasBotApiKey = vault.hasBotApiKey(),
                maskedBotApiKey = vault.getMaskedBotApiKey()
            )
        }
    }

    /**
     * Přesune běžícího AI bota do neviditelného plnohodnotného okna na pozadí (bez mini-okna),
     * takže uživatel může v klidu hrát vlastní Kahoot na celé obrazovce.
     */
    fun moveToHiddenBackgroundIfPossible(): Boolean {
        if (!_uiState.value.isRunning || !vault.isFullBackgroundModeEnabled()) return false
        val moved = BackgroundWebViewHost.moveToHiddenBackgroundWindow(getApplication())
        if (moved) {
            BackgroundWebViewHost.currentWebView()?.let { attachWebView(it) }
            _uiState.update { it.copy(isRunningInHiddenBackground = true) }
            addLog(
                "Běh úplně na pozadí aktivní",
                "AI bot pokračuje v plném rozlišení na pozadí bez mini-okna — můžeš hrát svůj profil.",
                LogSeverity.INFO
            )
        }
        return moved
    }

    fun onActivityReturnedToForeground() {
        if (BackgroundWebViewHost.isAttachedToHiddenBackground) {
            _uiState.update { it.copy(isRunningInHiddenBackground = false) }
        }
    }

    fun startSession() {
        val cfg = _config.value
        val apiKey = vault.getApiKey()
        if (apiKey.isNullOrBlank()) {
            _uiState.update { it.copy(lastError = "Nejprve ulož svůj Gemini API klíč v záložce Nastavení.") }
            return
        }
        if (cfg.pinOrUrl.isBlank()) {
            _uiState.update { it.copy(lastError = "Zadej Kahoot Game PIN nebo odkaz na Kahoot.") }
            return
        }
        if (cfg.nickname.isBlank()) {
            _uiState.update { it.copy(lastError = "Zadej přezdívku, pod kterou má AI hrát.") }
            return
        }

        launchSessionInternal(cfg)
    }

    suspend fun exportDomDiagnostic(): String {
        val wv = webViewRef?.get() ?: return "{\"error\":\"WebView není připojen\"}"
        val raw = evalJs(wv, KahootDomScripts.EXPORT_DOM_DIAGNOSTIC_JS) ?: return "{\"error\":\"Prázdná odpověď\"}"
        val decoded = decodeJsStringResult(raw) ?: raw
        Log.i("KorectAsistentDOM", decoded)
        addLog("Dev DOM Export uložen", "Výpis DOMu byl zkopírován do schránky i Logcatu.", LogSeverity.INFO)
        return decoded
    }

    private fun launchSessionInternal(cfg: SessionConfig) {
        resetRuntimeCounters(cfg)
        _uiState.update {
            it.copy(
                isRunning = true,
                isPaused = false,
                phase = KahootPagePhase.UNKNOWN,
                activeMode = cfg.gameMode,
                statusBannerCz = "Připojuji se ke hře Kahoot…",
                accuracy = accuracyPlanner.snapshot(),
                latestVisionFrame = null,
                lastError = null
            )
        }

        addLog(
            "AI hráč spuštěn",
            "PIN/URL: ${cfg.pinOrUrl.trim()} • Přezdívka: ${cfg.nickname.trim()} • Cíl: ${cfg.targetAccuracyPercent} % (chyby až na konci)",
            LogSeverity.INFO
        )
        SharedQuizCoordinator.updateBotSessionState(running = true, mode = cfg.gameMode, phase = KahootPagePhase.UNKNOWN)

        val startUrl = cfg.normalizedStartUrl()
        KahootKeepAliveService.startOrUpdate(
            getApplication(),
            "Korect Asistent běží (${cfg.nickname.trim()})",
            "Připojuji se ke hře • Cíl ${cfg.targetAccuracyPercent} %"
        )
        viewModelScope.launch(Dispatchers.Main) {
            delay(150)
            val wv = webViewRef?.get() ?: BackgroundWebViewHost.getOrCreateWebView(getApplication())
            attachWebView(wv)
            BackgroundWebViewHost.forceLoadUrl(getApplication(), startUrl)
        }

        startDomMonitorLoop()
    }

    fun togglePause() {
        val nowPaused = !_uiState.value.isPaused
        if (nowPaused) {
            stopMinigameLoop()
            touchInjector.releaseAll(webViewRef?.get())
        }
        _uiState.update {
            it.copy(
                isPaused = nowPaused,
                statusBannerCz = if (nowPaused) "Pozastaveno — můžeš hrát ručně" else "AI převzalo řízení"
            )
        }
        addLog(
            if (nowPaused) "Ruční režim (Pauza)" else "AI obnoveno",
            if (nowPaused) "Můžeš přímo klikat v Kahootu." else "AI pokračuje ve hře.",
            LogSeverity.INFO
        )
    }

    fun stopSession() {
        domLoopJob?.cancel()
        domLoopJob = null
        stopMinigameLoop()
        touchInjector.releaseAll(webViewRef?.get() ?: BackgroundWebViewHost.currentWebView())
        BackgroundWebViewHost.clearSession()
        KahootKeepAliveService.stop(getApplication())
        SharedQuizCoordinator.updateBotSessionState(running = false, mode = KahootGameMode.AUTO, phase = KahootPagePhase.UNKNOWN)
        _uiState.update {
            it.copy(
                isRunning = false,
                isPaused = false,
                isRunningInHiddenBackground = false,
                statusBannerCz = "Relace ukončena",
                latestVisionFrame = null
            )
        }
        addLog("Relace zastavena", "AI hráč byl vypnut.", LogSeverity.WARNING)
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null) }
    }

    private fun resetRuntimeCounters(cfg: SessionConfig) {
        accuracyPlanner.reset(cfg.targetAccuracyPercent, cfg.fallbackQuestionCount)
        visionEngine.resetTracking()
        lastSubmittedPinAt = 0L
        lastSubmittedNickAt = 0L
        lastSolvedFingerprint = null
        lastSolvedAt = 0L
        lastChosenIndices = emptyList()
        retryCountForCurrentQuestion = 0
        solvingInProgress = false
        awaitingFeedbackForQuestion = false
        lastNextClickAt = 0L
        lastMinigameDomClickAt = 0L
        autoDetectedMode = cfg.gameMode
        podiumLoggedForSession = false
        latestHasBoostButton = false
        lastCorrectInventoryCount = 0
    }

    private fun startDomMonitorLoop() {
        domLoopJob?.cancel()
        domLoopJob = viewModelScope.launch {
            while (isActive && _uiState.value.isRunning) {
                if (!_uiState.value.isPaused) {
                    val webView = webViewRef?.get() ?: BackgroundWebViewHost.currentWebView()
                    if (webView != null) {
                        val snapshot = inspectDom(webView)
                        if (snapshot != null) {
                            handleDomSnapshot(webView, snapshot)
                        }
                    }
                }
                // Rychlejší polling (240 ms) hned po odpovědi, aby nikdy neunikla krátká obrazovka výsledku v Robot Runu!
                delay(if (awaitingFeedbackForQuestion) 240L else 380L)
            }
        }
    }

    private suspend fun handleDomSnapshot(webView: WebView, snap: KahootDomSnapshot) {
        val cfg = _config.value
        val now = System.currentTimeMillis()

        // Aktualizuj detekovaný herní mód
        if (cfg.gameMode == KahootGameMode.AUTO && snap.detectedModeHint != KahootGameMode.AUTO) {
            autoDetectedMode = snap.detectedModeHint
        }
        val effectiveMode = if (cfg.gameMode != KahootGameMode.AUTO) cfg.gameMode else autoDetectedMode
        SharedQuizCoordinator.updateBotSessionState(running = true, mode = effectiveMode, phase = snap.phase)

        // Aktualizuj N / index otázky a případnou pozici boost tlačítka z DOMu
        accuracyPlanner.updateFromDom(snap.questionIndex, snap.totalQuestions)
        latestHasBoostButton = snap.hasBoostHoldButton
        if (snap.boostButtonX != null && snap.boostButtonY != null) {
            latestBoostX = snap.boostButtonX.coerceIn(0.08f, 0.92f)
            latestBoostY = snap.boostButtonY.coerceIn(0.12f, 0.92f)
        }

        // Robot Run: pokud přibyl zelený bod v check-mark-inventory, okamžitě víme, že minulá odpověď byla SPRÁVNĚ!
        val invCount = snap.correctInventoryCount
        if (invCount != null) {
            if (awaitingFeedbackForQuestion && invCount > lastCorrectInventoryCount) {
                recordQuestionFeedback(
                    wasCorrect = true,
                    hapticEnabled = cfg.hapticFeedback,
                    revealedCorrectTexts = snap.revealedCorrectTexts
                )
            }
            lastCorrectInventoryCount = invCount
        }

        _uiState.update {
            it.copy(
                phase = snap.phase,
                activeMode = effectiveMode,
                accuracy = accuracyPlanner.snapshot()
            )
        }

        // Uvolni miniherní smyčku, pokud už nejsme v aréně
        if (snap.phase != KahootPagePhase.MINIGAME_ARENA) {
            stopMinigameLoop()
        }

        when (snap.phase) {
            KahootPagePhase.COOKIE_CONSENT -> {
                updateBanner("Zavírám cookies banner…")
                evalJs(webView, KahootDomScripts.DISMISS_COOKIES_JS)
            }

            KahootPagePhase.ENTER_PIN -> {
                val pin = cfg.extractedPin()
                if (pin.isNotEmpty() && now - lastSubmittedPinAt > 3000L) {
                    lastSubmittedPinAt = now
                    updateBanner("Zadávám Game PIN $pin…")
                    evalJs(webView, KahootDomScripts.fillPinJs(pin))
                    addLog("Zadán Game PIN", "PIN: $pin", LogSeverity.INFO)
                }
            }

            KahootPagePhase.ENTER_NICKNAME -> {
                if (now - lastSubmittedNickAt > 3000L) {
                    lastSubmittedNickAt = now
                    updateBanner("Přihlašuji přezdívku ${cfg.nickname}…")
                    evalJs(webView, KahootDomScripts.fillNicknameJs(cfg.nickname))
                    addLog("Zadána přezdívka", "Hraju za: ${cfg.nickname}", LogSeverity.INFO)
                }
            }

            KahootPagePhase.SPIN_NICKNAME -> {
                if (now - lastSubmittedNickAt > 2500L) {
                    lastSubmittedNickAt = now
                    updateBanner("Host vyžaduje generátor přezdívky — spouštím Spin…")
                    evalJs(webView, KahootDomScripts.CLICK_SPIN_NICKNAME_JS)
                }
            }

            KahootPagePhase.LOBBY -> {
                updateBanner("Jsem v lobby jako „${cfg.nickname}“ • Čekám na start hry")
            }

            KahootPagePhase.QUESTION_LOADING -> {
                updateBanner("Připravuji se na další otázku…")
            }

            KahootPagePhase.QUESTION_ACTIVE -> {
                val fingerprint = snap.questionFingerprint()
                if (!solvingInProgress && fingerprint != lastSolvedFingerprint) {
                    retryCountForCurrentQuestion = 0
                    solveActiveQuestion(webView, snap, fingerprint)
                } else if (
                    !solvingInProgress &&
                    fingerprint == lastSolvedFingerprint &&
                    retryCountForCurrentQuestion < 3 &&
                    lastChosenIndices.isNotEmpty() &&
                    now - lastSolvedAt >= 950L
                ) {
                    // Pokud otázka zůstala nekliknutá na obrazovce (PiP / pozadí / animace), zopakuj nativní dotyk + JS React click!
                    retryCountForCurrentQuestion++
                    lastSolvedAt = now
                    val isMulti = snap.questionType == QuestionType.MULTI_SELECT && snap.hasSubmitButton
                    performReliableOptionClick(webView, snap, lastChosenIndices, isMulti, forceJsFallback = true)
                    addLog(
                        "Opakuji kliknutí (#$retryCountForCurrentQuestion)",
                        "Nativní dotyk + JS React click na volbu ${lastChosenIndices.map { it + 1 }}",
                        LogSeverity.WARNING
                    )
                }
            }

            KahootPagePhase.FEEDBACK -> {
                if (awaitingFeedbackForQuestion && snap.feedbackResult != FeedbackOutcome.UNKNOWN) {
                    val correct = snap.feedbackResult == FeedbackOutcome.CORRECT
                    recordQuestionFeedback(
                        wasCorrect = correct,
                        hapticEnabled = cfg.hapticFeedback,
                        revealedCorrectTexts = snap.revealedCorrectTexts
                    )
                } else if (!awaitingFeedbackForQuestion && snap.revealedCorrectTexts.isNotEmpty() && lastAnsweredQuestionText.isNotBlank()) {
                    // Pokud Kahoot zvýraznil správnou odpověď až o zlomek sekundy později, douč se ji dodatečně!
                    mistakeMemory.recordResult(
                        questionText = lastAnsweredQuestionText,
                        optionTexts = lastAnsweredOptionTexts,
                        chosenOptionTexts = snap.revealedCorrectTexts,
                        chosenTypedAnswer = null,
                        wasCorrect = true
                    )
                    refreshMemoryStats()
                }
                // V Kahoot Assignment může být na Feedback obrazovce rovnou tlačítko Next,
                // klikáme na něj až po potvrzení výsledku a s bezpečnostní pauzou.
                if (snap.hasNextButton && !awaitingFeedbackForQuestion && now - lastNextClickAt > 1800L) {
                    lastNextClickAt = now
                    updateBanner("Přecházím na Scoreboard / další obrazovku…")
                    evalJs(webView, KahootDomScripts.CLICK_NEXT_SAFE_JS)
                } else {
                    updateBanner("Čekám na Scoreboard…")
                }
            }

            KahootPagePhase.SCOREBOARD -> {
                // Na Next klikáme bezpečně až tehdy, když je potvrzen Scoreboard
                if (snap.hasNextButton && now - lastNextClickAt > 1500L) {
                    lastNextClickAt = now
                    updateBanner("Scoreboard potvrzen → Klikám Next question")
                    evalJs(webView, KahootDomScripts.CLICK_NEXT_SAFE_JS)
                } else {
                    updateBanner("Scoreboard • Čekám na další otázku")
                }
            }

            KahootPagePhase.CONFIDENCE_PROMPT -> {
                if (now - lastMinigameDomClickAt > 1400L) {
                    lastMinigameDomClickAt = now
                    updateBanner("Volba jistoty (Confidence) → Potvrzuji")
                    evalJs(webView, KahootDomScripts.CLICK_MINIGAME_DOM_ACTION_JS)
                }
            }

            KahootPagePhase.MINIGAME_ARENA -> {
                // Pokud jsme v režimu Color Kingdoms / Chill Art / Upgrade karty s tlačítky
                if (!snap.hasCanvas && snap.actionButtonTexts.isNotEmpty() && now - lastMinigameDomClickAt > 1200L) {
                    lastMinigameDomClickAt = now
                    evalJs(webView, KahootDomScripts.CLICK_MINIGAME_DOM_ACTION_JS)
                }
                // Pokud je aktivní canvas aréna (Robot Run / Zelené pole, Treasure Trove, Tallest Tower, Submarine)
                ensureMinigameLoopRunning(webView, effectiveMode, snap)
            }

            KahootPagePhase.PODIUM -> {
                stopMinigameLoop()
                val acc = accuracyPlanner.snapshot()
                updateBanner("Hotovo! Výsledek: ${acc.actualCorrect} ✓ / ${acc.actualWrong} ✗ (${acc.currentAccuracyPercent} %)")
                if (!podiumLoggedForSession) {
                    podiumLoggedForSession = true
                    Log.i(
                        "KorectAsistentTest",
                        "PODIUM mode=${effectiveMode.name} correct=${acc.actualCorrect} wrong=${acc.actualWrong} pct=${acc.currentAccuracyPercent} target=${acc.targetPercent}"
                    )
                    addLog(
                        "Kvíz dokončen (Podium)",
                        "Finální skóre: ${acc.actualCorrect} správně, ${acc.actualWrong} špatně (${acc.currentAccuracyPercent} % vs cíl ${acc.targetPercent} %).",
                        LogSeverity.SUCCESS
                    )
                }
            }

            KahootPagePhase.UNKNOWN -> {
                // Pokusíme se tiše zavřít případný cookie dialog
                evalJs(webView, KahootDomScripts.DISMISS_COOKIES_JS)
            }
        }
    }

    private suspend fun solveActiveQuestion(
        webView: WebView,
        snap: KahootDomSnapshot,
        fingerprint: String
    ) {
        solvingInProgress = true
        lastSolvedFingerprint = fingerprint
        val cfg = _config.value

        try {
            val shouldMiss = accuracyPlanner.shouldIntentionallyMissCurrentQuestion(
                questionIndexFromDom = snap.questionIndex,
                totalQuestionsFromDom = snap.totalQuestions
            )

            val qLabel = snap.questionIndex?.let { idx ->
                val tot = snap.totalQuestions?.let { "/$it" } ?: ""
                "Otázka $idx$tot"
            } ?: "Otázka"

            updateBanner(
                if (shouldMiss) "$qLabel • Koncovka: připravuji záměrnou chybu…"
                else "$qLabel • Gemini analyzuje správnou odpověď…"
            )

            val optionTexts = snap.options.map { it.text }
            val verifiedFromMemory = mistakeMemory.findVerifiedCorrectIndices(snap.questionText, optionTexts)
            val eliminatedFromMemory = mistakeMemory.findEliminatedWrongIndices(snap.questionText, optionTexts)
            val eliminatedLabels = mistakeMemory.getEliminatedWrongLabels(snap.questionText, optionTexts)
            val sharingEnabled = vault.isClassicSingleQuerySharingEnabled()
            val autoPushOverlay = vault.isAutoPushClassicToOverlayEnabled()
            val isIndependentMode = !SharedQuizCoordinator.isClassicSharedMode(sharingEnabled)
            val apiKey = vault.resolveApiKeyForBot(isIndependentMode)
            val fallbackApiKey = vault.resolveFallbackApiKeyForBot(isIndependentMode)

            // 1) Nejprve ověř trvalé úložiště (Robot Run i Klasik -> 0 API dotazů!)
            // 2) V Klasickém módu ověř, zda Rohový Overlay tuto otázku právě vyřešil (1 dotaz celkem!)
            val sharedFromOverlay = SharedQuizCoordinator.tryConsumeRecentOverlayAnswerForBot(
                sharingEnabled = sharingEnabled,
                questionText = snap.questionText,
                optionTexts = optionTexts
            )

            var didCallGeminiApi = false
            val rawDecision = if (verifiedFromMemory.isNotEmpty() && snap.questionType != QuestionType.TYPE_ANSWER) {
                vault.recordSavedApiCall()
                val wrongPool = (0 until snap.options.size).filter { it !in verifiedFromMemory }
                cz.korectasistent.app.model.QuizAiDecision(
                    correctIndices = verifiedFromMemory,
                    wrongIndices = wrongPool,
                    confidence = 1.0,
                    explanation = "Okamžitě zvoleno z úložiště (již ověřeno jako správné ✓ • 0 API).",
                    modelUsed = "Úložiště (0 API)",
                    latencyMs = 5L
                )
            } else if (sharedFromOverlay != null) {
                vault.recordSavedApiCall()
                sharedFromOverlay
            } else {
                // V Klasik módu zaregistruj probíhající 1 dotaz, aby na něj Rohový Overlay počkal a neposílal druhý!
                SharedQuizCoordinator.beginClassicBotSolve(fingerprint, sharingEnabled)
                vault.recordApiCall()
                didCallGeminiApi = true

                // V malém PiP okně (< 300 px) nepřikládej rozmazaný mini-snímek, pokud máme čistý text otázky i možností z DOMu!
                val hasFullDomText = snap.questionText.isNotBlank() &&
                    snap.options.isNotEmpty() &&
                    snap.options.all { it.text.isNotBlank() }
                val shouldAttachScreenshot = snap.hasMedia || !hasFullDomText || webView.width >= 300
                val screenshot = if (shouldAttachScreenshot) captureWebViewBitmap(webView, maxWidth = 760) else null

                var result = geminiClient.solveQuestion(apiKey, snap, screenshot, eliminatedLabels)
                if (result.isFailure && !fallbackApiKey.isNullOrBlank()) {
                    // Pokud 2. klíč pro Robot Run selže (např. vyčerpaná kvóta), automaticky zkus hlavní klíč!
                    result = geminiClient.solveQuestion(fallbackApiKey, snap, screenshot, eliminatedLabels)
                }
                screenshot?.recycle()

                result.getOrElse { err ->
                    SharedQuizCoordinator.cancelClassicBotSolve(fingerprint)
                    addLog("$qLabel • Chyba AI", err.message ?: "Neznámá chyba", LogSeverity.ERROR)
                    _uiState.update { it.copy(lastError = err.message) }
                    return
                }
            }

            // Tvrdý filtr proti opakování stejné chyby (pokud nechceme záměrně udělat chybu!)
            val filteredCorrect = rawDecision.correctIndices.filter { it !in eliminatedFromMemory }
            val decision = if (filteredCorrect.isNotEmpty() || snap.questionType == QuestionType.TYPE_ANSWER) {
                rawDecision.copy(correctIndices = filteredCorrect.ifEmpty { rawDecision.correctIndices })
            } else {
                val safeFallback = (0 until snap.options.size).firstOrNull { it !in eliminatedFromMemory }
                if (safeFallback != null) {
                    rawDecision.copy(
                        correctIndices = listOf(safeFallback),
                        explanation = "Učení z chyb: původní volba byla dříve špatně, volím jinou možnost."
                    )
                } else {
                    rawDecision
                }
            }

            // V Klasickém módu sdílej jediný výsledek rovnou s Rohovým Overlayem (případně auto-zobraz v rohu)!
            if (didCallGeminiApi || verifiedFromMemory.isNotEmpty()) {
                SharedQuizCoordinator.publishClassicBotResult(
                    fingerprint = fingerprint,
                    decision = decision,
                    questionText = snap.questionText,
                    optionTexts = optionTexts,
                    sharingEnabled = sharingEnabled,
                    autoPushToOverlay = autoPushOverlay
                )

                // Pokud Rohový Overlay neběží (nebo neodesílá auto-push), pošli znak na hodinky rovnou odsud
                val overlayWillSend = CornerOverlayService.isServiceRunning.value && sharingEnabled && autoPushOverlay
                if (vault.isWatchNotificationEnabled() && !overlayWillSend) {
                    val primaryIdx = decision.correctIndices.firstOrNull()
                    val shape = OptionShape.fromIndex(primaryIdx)
                    val textAnswer = decision.typedAnswer
                        ?: primaryIdx?.let { optionTexts.getOrNull(it) }
                        ?: shape.czechName
                    WatchNotifier.sendSymbolToWatch(
                        getApplication(),
                        OverlayAnswerResult(
                            optionShape = shape,
                            correctIndices = decision.correctIndices,
                            directAnswer = textAnswer
                        )
                    )
                }
            }

            // Nastavitelné přirozené tempo odpovědi
            val delayRange = cfg.responseSpeed
            val waitMs = Random.nextLong(delayRange.minDelayMs, delayRange.maxDelayMs + 1)
            val remainingDelay = (waitMs - decision.latencyMs).coerceAtLeast(120L)
            delay(remainingDelay)

            if (!_uiState.value.isRunning || _uiState.value.isPaused) return

            if (snap.questionType == QuestionType.TYPE_ANSWER) {
                val answerToType = if (shouldMiss) {
                    decision.typedWrongAnswer ?: "nevim"
                } else {
                    decision.typedAnswer ?: ""
                }
                lastAnsweredQuestionText = snap.questionText
                lastAnsweredOptionTexts = emptyList()
                lastAnsweredChosenTexts = emptyList()
                lastAnsweredTypedText = answerToType
                accuracyPlanner.markQuestionAnswered()
                _uiState.update { it.copy(accuracy = accuracyPlanner.snapshot()) }
                evalJs(webView, KahootDomScripts.typeAnswerJs(answerToType))
                awaitingFeedbackForQuestion = true
                addLog(
                    if (shouldMiss) "$qLabel • Záměrná chyba (text)" else "$qLabel • Odpověď zapsána",
                    "„$answerToType“ • ${decision.modelUsed} (${decision.latencyMs} ms)",
                    if (shouldMiss) LogSeverity.INTENTIONAL_MISS else LogSeverity.SUCCESS
                )
            } else {
                val chosenIndices = if (shouldMiss) {
                    val wrong = eliminatedFromMemory.firstOrNull()
                        ?: decision.wrongIndices.firstOrNull()
                        ?: (0 until snap.options.size).firstOrNull { it !in decision.correctIndices }
                        ?: 0
                    listOf(wrong)
                } else {
                    decision.correctIndices.ifEmpty { listOf(0) }
                }

                val isMulti = snap.questionType == QuestionType.MULTI_SELECT && snap.hasSubmitButton
                lastChosenIndices = chosenIndices
                lastSolvedAt = System.currentTimeMillis()
                lastAnsweredQuestionText = snap.questionText
                lastAnsweredOptionTexts = snap.options.map { it.text }
                lastAnsweredChosenTexts = chosenIndices.mapNotNull { snap.options.getOrNull(it)?.text }
                lastAnsweredTypedText = null
                accuracyPlanner.markQuestionAnswered()
                _uiState.update { it.copy(accuracy = accuracyPlanner.snapshot()) }
                performReliableOptionClick(webView, snap, chosenIndices, isMulti)
                awaitingFeedbackForQuestion = true

                val chosenText = chosenIndices.joinToString(", ") { idx ->
                    val opt = snap.options.getOrNull(idx)
                    if (opt != null && opt.text.isNotBlank()) "#${idx + 1} ${opt.text.take(36)}" else "Možnost #${idx + 1}"
                }

                addLog(
                    if (shouldMiss) "$qLabel • ZÁMĚRNÁ CHYBA (koncovka)" else "$qLabel • Odpověď kliknuta",
                    "$chosenText • ${decision.modelUsed} (${decision.latencyMs} ms)\n${decision.explanation}".trim(),
                    if (shouldMiss) LogSeverity.INTENTIONAL_MISS else LogSeverity.SUCCESS
                )
                updateBanner(
                    if (shouldMiss) "$qLabel • Odeslána záměrná chyba → čekám na výsledek"
                    else "$qLabel • Odesláno ($chosenText) → čekám na výsledek"
                )
            }
        } finally {
            solvingInProgress = false
        }
    }

    /**
     * Spolehlivé kliknutí na zvolené tlačítko odpovědi:
     * 1) Primárně vyšle NATIVNÍ Android MotionEvent dotyk přesně na střed souřadnic tlačítka
     *    (prochází isTrusted=true v Reactu / Kahoot.it!).
     * 2) Jako pojistku pro Multi-Select Submit nebo pozadí doplní i JS Pointer/Mouse/Click event.
     */
    private fun recordQuestionFeedback(
        wasCorrect: Boolean,
        hapticEnabled: Boolean,
        revealedCorrectTexts: List<String> = emptyList()
    ) {
        if (!awaitingFeedbackForQuestion) return
        awaitingFeedbackForQuestion = false
        accuracyPlanner.recordOutcome(wasCorrect)
        mistakeMemory.recordResult(
            questionText = lastAnsweredQuestionText,
            optionTexts = lastAnsweredOptionTexts,
            chosenOptionTexts = lastAnsweredChosenTexts,
            chosenTypedAnswer = lastAnsweredTypedText,
            wasCorrect = wasCorrect
        )
        var learnedRevealedLabel: String? = null
        if (!wasCorrect && revealedCorrectTexts.isNotEmpty()) {
            mistakeMemory.recordResult(
                questionText = lastAnsweredQuestionText,
                optionTexts = lastAnsweredOptionTexts,
                chosenOptionTexts = revealedCorrectTexts,
                chosenTypedAnswer = null,
                wasCorrect = true
            )
            learnedRevealedLabel = revealedCorrectTexts.joinToString(", ") { it.take(36) }
        }
        refreshMemoryStats()
        val acc = accuracyPlanner.snapshot()
        _uiState.update { it.copy(accuracy = acc) }
        val logTitle = when {
            wasCorrect -> "Vyhodnoceno: Správně ✓ (zapamatováno)"
            learnedRevealedLabel != null -> "Vyhodnoceno: Špatně ✗ • Naučeno správně: $learnedRevealedLabel"
            else -> "Vyhodnoceno: Špatně ✗ (vyloučeno z příště)"
        }
        addLog(
            logTitle,
            "Stav: ${acc.actualCorrect} ✓ / ${acc.actualWrong} ✗ (${acc.currentAccuracyPercent} %) • ${acc.summaryCz}",
            if (wasCorrect) LogSeverity.SUCCESS else LogSeverity.WARNING
        )
        if (hapticEnabled) pulseHaptic(wasCorrect)
    }

    private suspend fun performReliableOptionClick(
        webView: WebView,
        snap: KahootDomSnapshot,
        chosenIndices: List<Int>,
        isMultiSubmit: Boolean,
        forceJsFallback: Boolean = false
    ) {
        var tappedNatively = false
        val isCompactOrBg = webView.width < 320 || BackgroundWebViewHost.isAttachedToHiddenBackground
        withContext(Dispatchers.Main) {
            webView.onResume()
            webView.resumeTimers()
            for (idx in chosenIndices) {
                val opt = snap.options.getOrNull(idx)
                if (opt != null && opt.width > 0.01f && opt.height > 0.005f) {
                    val cx = (opt.left + opt.width * 0.5f).coerceIn(0.04f, 0.96f)
                    val cy = (opt.top + opt.height * 0.5f).coerceIn(0.05f, 0.96f)
                    touchInjector.tapNormalized(webView, cx, cy)
                    tappedNatively = true
                    if (chosenIndices.size > 1) {
                        delay(120L)
                    }
                }
            }
        }
        if (isMultiSubmit) {
            delay(200L)
            val sx = snap.submitButtonX
            val sy = snap.submitButtonY
            if (sx != null && sy != null && !isCompactOrBg) {
                withContext(Dispatchers.Main) {
                    touchInjector.tapNormalized(webView, sx.coerceIn(0.06f, 0.94f), sy.coerceIn(0.08f, 0.96f))
                }
            } else {
                evalJs(webView, KahootDomScripts.clickAnswersJs(emptyList(), clickSubmit = true))
            }
        }
        // V malém PiP okně, v neviditelném pozadí nebo při opakování kliku pošli i JS React + Pointer click!
        if (!tappedNatively || forceJsFallback || isCompactOrBg) {
            delay(80L)
            evalJs(webView, KahootDomScripts.clickAnswersJs(chosenIndices, clickSubmit = isMultiSubmit))
        }
    }

    private fun ensureMinigameLoopRunning(
        webView: WebView,
        effectiveMode: KahootGameMode,
        snap: KahootDomSnapshot
    ) {
        if (minigameLoopJob?.isActive == true) return
        val activeArenaMode = when {
            effectiveMode != KahootGameMode.AUTO && effectiveMode != KahootGameMode.CLASSIC_ASSIGNMENT -> effectiveMode
            snap.hasBoostHoldButton -> KahootGameMode.SUBMARINE_SQUAD
            else -> KahootGameMode.ROBOT_RUN_SAFE_ZONE
        }

        addLog(
            "Akční minihra aktivní",
            "Zapínám CV ovládání pro mód: ${activeArenaMode.titleCz} (0 API dotazů)",
            LogSeverity.INFO
        )

        minigameLoopJob = viewModelScope.launch {
            val currentArenaMode = activeArenaMode
            while (isActive && _uiState.value.isRunning && !_uiState.value.isPaused) {
                val wv = webViewRef?.get() ?: BackgroundWebViewHost.currentWebView() ?: break
                val frameBmp = captureWebViewBitmap(wv, maxWidth = 180)
                if (frameBmp != null) {
                    val visionFrame = withContext(Dispatchers.Default) {
                        visionEngine.analyzeBitmap(frameBmp, currentArenaMode)
                    }
                    frameBmp.recycle()

                    _uiState.update {
                        it.copy(
                            activeMode = currentArenaMode,
                            latestVisionFrame = visionFrame,
                            statusBannerCz = "Minihra (${currentArenaMode.titleCz}): ${visionFrame.actionDescriptionCz}"
                        )
                    }

                    withContext(Dispatchers.Main) {
                        when {
                            // Pokud je na obrazovce velké tlačítko Boost (Robot Run Level 1 "Zum Boosten halten" / Submarine Squad),
                            // VŽDY jej nativně drž přesně uprostřed!
                            latestHasBoostButton || currentArenaMode == KahootGameMode.SUBMARINE_SQUAD -> {
                                touchInjector.setHoldBoost(wv, true, latestBoostX, latestBoostY)
                            }
                            currentArenaMode == KahootGameMode.TREASURE_TROVE || currentArenaMode == KahootGameMode.TALLEST_TOWER -> {
                                touchInjector.setHoldBoost(wv, false)
                                val target = visionFrame.safeTarget
                                if (visionFrame.shouldTapTarget && target != null) {
                                    touchInjector.tapNormalized(wv, target.normX, target.normY)
                                }
                            }
                            else -> {
                                touchInjector.setHoldBoost(wv, false)
                                // ROBOT_RUN_SAFE_ZONE („zelené pole, aby tě to neusmažilo“) + obecné arény
                                val target = visionFrame.safeTarget
                                val moving = target != null && (visionFrame.steeringDx != 0f || visionFrame.steeringDy != 0f)
                                if (target != null) {
                                    val player = visionFrame.playerPosition
                                    touchInjector.steerArena(
                                        webView = wv,
                                        controlMode = _config.value.controlMode,
                                        targetNormX = target.normX,
                                        targetNormY = target.normY,
                                        dx = visionFrame.steeringDx,
                                        dy = visionFrame.steeringDy,
                                        moving = moving,
                                        playerNormX = player?.normX ?: 0.50f,
                                        playerNormY = player?.normY ?: 0.56f
                                    )
                                    wv.evaluateJavascript(
                                        KahootDomScripts.dispatchMovementKeysJs(visionFrame.steeringDx, visionFrame.steeringDy),
                                        null
                                    )
                                } else {
                                    touchInjector.releaseAll(wv)
                                }
                            }
                        }
                    }
                }
                delay(65L) // ~15 FPS pro plynulé uhýbání laserům a okamžitý přesun do zelené zóny
            }
        }
    }

    private fun stopMinigameLoop() {
        minigameLoopJob?.cancel()
        minigameLoopJob = null
        visionEngine.resetTracking()
        viewModelScope.launch(Dispatchers.Main) {
            touchInjector.releaseAll(webViewRef?.get())
        }
        _uiState.update { it.copy(latestVisionFrame = null) }
    }

    private suspend fun inspectDom(webView: WebView): KahootDomSnapshot? {
        val raw = evalJs(webView, KahootDomScripts.INSPECT_DOM_JS) ?: return null
        val unquoted = decodeJsStringResult(raw) ?: return null
        return runCatching { parseDomSnapshot(unquoted) }.getOrNull()
    }

    private fun parseDomSnapshot(jsonStr: String): KahootDomSnapshot {
        val obj = JSONObject(jsonStr)
        val phase = runCatching { KahootPagePhase.valueOf(obj.optString("phase", "UNKNOWN")) }
            .getOrDefault(KahootPagePhase.UNKNOWN)
        val modeHint = runCatching { KahootGameMode.valueOf(obj.optString("detectedModeHint", "AUTO")) }
            .getOrDefault(KahootGameMode.AUTO)
        val qType = runCatching { QuestionType.valueOf(obj.optString("questionType", "QUIZ")) }
            .getOrDefault(QuestionType.QUIZ)
        val fb = runCatching { FeedbackOutcome.valueOf(obj.optString("feedbackResult", "UNKNOWN")) }
            .getOrDefault(FeedbackOutcome.UNKNOWN)

        val optionsList = mutableListOf<KahootOptionDom>()
        obj.optJSONArray("options")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                optionsList.add(
                    KahootOptionDom(
                        index = o.optInt("index", i),
                        text = o.optString("text", ""),
                        shape = o.optString("shape", "OPTION_$i"),
                        left = o.optDouble("left", 0.0).toFloat(),
                        top = o.optDouble("top", 0.0).toFloat(),
                        width = o.optDouble("width", 0.0).toFloat(),
                        height = o.optDouble("height", 0.0).toFloat()
                    )
                )
            }
        }

        val revealedCorrect = mutableListOf<String>()
        obj.optJSONArray("revealedCorrectTexts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optString(i, "").trim()
                if (t.isNotBlank()) revealedCorrect.add(t)
            }
        }

        val actionTexts = mutableListOf<String>()
        obj.optJSONArray("actionButtonTexts")?.let { arr ->
            for (i in 0 until arr.length()) {
                actionTexts.add(arr.optString(i, ""))
            }
        }

        val qIdx = if (obj.isNull("questionIndex")) null else obj.optInt("questionIndex", -1).takeIf { it > 0 }
        val totalQ = if (obj.isNull("totalQuestions")) null else obj.optInt("totalQuestions", -1).takeIf { it > 0 }

        val submitX = if (obj.isNull("submitButtonX")) null else obj.optDouble("submitButtonX").toFloat()
        val submitY = if (obj.isNull("submitButtonY")) null else obj.optDouble("submitButtonY").toFloat()
        val invCount = if (obj.isNull("correctInventoryCount")) null else obj.optInt("correctInventoryCount", -1).takeIf { it >= 0 }
        val boostX = if (obj.isNull("boostButtonX")) null else obj.optDouble("boostButtonX").toFloat()
        val boostY = if (obj.isNull("boostButtonY")) null else obj.optDouble("boostButtonY").toFloat()

        return KahootDomSnapshot(
            url = obj.optString("url", ""),
            phase = phase,
            detectedModeHint = modeHint,
            questionType = qType,
            questionText = obj.optString("questionText", ""),
            questionIndex = qIdx,
            totalQuestions = totalQ,
            options = optionsList,
            hasMedia = obj.optBoolean("hasMedia", false),
            hasSubmitButton = obj.optBoolean("hasSubmitButton", false),
            submitButtonX = submitX,
            submitButtonY = submitY,
            feedbackResult = fb,
            revealedCorrectTexts = revealedCorrect,
            correctInventoryCount = invCount,
            hasNextButton = obj.optBoolean("hasNextButton", false),
            hasCanvas = obj.optBoolean("hasCanvas", false),
            hasBoostHoldButton = obj.optBoolean("hasBoostHoldButton", false),
            boostButtonX = boostX,
            boostButtonY = boostY,
            actionButtonTexts = actionTexts,
            pageTextSnippet = obj.optString("pageTextSnippet", "")
        )
    }

    private suspend fun evalJs(webView: WebView, script: String): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            try {
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value)
                }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * Zachytí reálný GPU obsah WebView (včetně hardwarově akcelerovaného HTML5 <canvas> / WebGL)
     * přes Android PixelCopy API (API 26+), se zálohou na webView.draw(canvas).
     */
    private suspend fun captureWebViewBitmap(webView: WebView, maxWidth: Int): Bitmap? =
        withContext(Dispatchers.Main) {
            val w = webView.width
            val h = webView.height
            if (w <= 8 || h <= 8) return@withContext null
            val scale = (maxWidth.toFloat() / w.toFloat()).coerceAtMost(1f)
            val bw = (w * scale).toInt().coerceAtLeast(16)
            val bh = (h * scale).toInt().coerceAtLeast(16)

            val activity = findActivity(webView.context)
            val window = activity?.window
            if (window != null && webView.isAttachedToWindow) {
                val loc = IntArray(2)
                webView.getLocationInWindow(loc)
                val rect = Rect(loc[0], loc[1], loc[0] + w, loc[1] + h)
                if (rect.width() > 8 && rect.height() > 8) {
                    val pixelCopied = requestPixelCopy(window, rect, bw, bh)
                    if (pixelCopied != null) return@withContext pixelCopied
                }
            }

            // Záložní čtení přímo z HTML5 <canvas> (funguje i při úplném přepnutí na pozadí bez PiP!)
            val canvasFallback = captureCanvasViaJs(webView)
            if (canvasFallback != null) return@withContext canvasFallback

            try {
                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.scale(scale, scale)
                webView.draw(canvas)
                bmp
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun captureCanvasViaJs(webView: WebView): Bitmap? {
        val raw = evalJs(webView, KahootDomScripts.CAPTURE_CANVAS_DATA_URL_JS) ?: return null
        val decodedUrl = decodeJsStringResult(raw) ?: return null
        if (!decodedUrl.startsWith("data:image/")) return null
        val commaIdx = decodedUrl.indexOf(',')
        if (commaIdx <= 0) return null
        return runCatching {
            val bytes = Base64.decode(decodedUrl.substring(commaIdx + 1), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    private suspend fun requestPixelCopy(
        window: android.view.Window,
        srcRect: Rect,
        targetW: Int,
        targetH: Int
    ): Bitmap? = suspendCancellableCoroutine { cont ->
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                window,
                srcRect,
                bmp,
                { result ->
                    if (cont.isActive) {
                        if (result == PixelCopy.SUCCESS) {
                            cont.resume(bmp)
                        } else {
                            bmp.recycle()
                            cont.resume(null)
                        }
                    } else {
                        bmp.recycle()
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (_: Exception) {
            bmp.recycle()
            if (cont.isActive) cont.resume(null)
        }
    }

    private fun findActivity(context: android.content.Context): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private fun decodeJsStringResult(raw: String): String? {
        if (raw == "null" || raw == "undefined" || raw.isBlank()) return null
        return runCatching {
            if (raw.startsWith("\"") && raw.endsWith("\"")) {
                JSONObject("{\"v\":$raw}").getString("v")
            } else {
                raw
            }
        }.getOrNull()
    }

    private fun updateBanner(text: String) {
        _uiState.update { it.copy(statusBannerCz = text) }
        if (_uiState.value.isRunning) {
            val acc = _uiState.value.accuracy
            val nick = _config.value.nickname.ifBlank { "AI" }
            KahootKeepAliveService.startOrUpdate(
                getApplication(),
                "Korect Asistent ($nick) • ✓${acc.actualCorrect} ✗${acc.actualWrong}",
                text
            )
        }
    }

    private fun addLog(title: String, detail: String, severity: LogSeverity) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = BotLogEntry(
            id = logIdCounter++,
            timestampLabel = time,
            title = title,
            detail = detail,
            severity = severity
        )
        _uiState.update { state ->
            state.copy(logs = (listOf(entry) + state.logs).take(80))
        }
    }

    private fun pulseHaptic(positive: Boolean) {
        runCatching {
            val app = getApplication<Application>()
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Vibrator::class.java)
            }
            if (vibrator?.hasVibrator() == true) {
                val duration = if (positive) 35L else 110L
                vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        domLoopJob?.cancel()
        minigameLoopJob?.cancel()
        touchInjector.releaseAll(webViewRef?.get() ?: BackgroundWebViewHost.currentWebView())
        BackgroundWebViewHost.releaseHiddenBackgroundWindow()
        KahootKeepAliveService.stop(getApplication())
        SharedQuizCoordinator.updateBotSessionState(running = false, mode = KahootGameMode.AUTO, phase = KahootPagePhase.UNKNOWN)
    }
}
