package cz.korectasistent.app.model

enum class KahootGameMode(
    val titleCz: String,
    val subtitleCz: String
) {
    AUTO(
        titleCz = "Auto-detekce",
        subtitleCz = "Sám pozná klasický kvíz, Assignment i akční minihry"
    ),
    CLASSIC_ASSIGNMENT(
        titleCz = "Klasik / Assignment",
        subtitleCz = "Standardní otázky, True/False, Multi-select, Type answer"
    ),
    ROBOT_RUN_SAFE_ZONE(
        titleCz = "Robot Run (Zelené pole)",
        subtitleCz = "Otázky + aktivní chození do zelené bezpečné zóny před laserem"
    ),
    TREASURE_TROVE(
        titleCz = "Treasure Trove",
        subtitleCz = "Otázky + automatické chytání pokladů (vyhýbá se pastem)"
    ),
    TALLEST_TOWER(
        titleCz = "Tallest Tower",
        subtitleCz = "Otázky + přesné pokládání bloků a výběr vylepšení"
    ),
    SUBMARINE_SQUAD(
        titleCz = "Submarine Squad",
        subtitleCz = "Otázky + automatické držení boostu ponorky"
    ),
    COLOR_KINGDOMS(
        titleCz = "Color Kingdoms / Další",
        subtitleCz = "Obsazování polí, Lost Pyramid, Chill Art, Confidence"
    )
}

enum class ResponseSpeed(
    val titleCz: String,
    val minDelayMs: Long,
    val maxDelayMs: Long
) {
    TURBO("Turbo (0,2–0,5 s)", 200L, 500L),
    NATURAL("Lidská (0,9–2,1 s)", 900L, 2100L),
    CALM("Klidná (1,8–3,2 s)", 1800L, 3200L)
}

enum class MinigameControlMode(val titleCz: String) {
    HYBRID("Hybrid (Tažení + Dotyk + Šipky)"),
    JOYSTICK_DRAG("Tažení / Joystick"),
    TAP_TARGET("Klikání na cíl")
}

data class SessionConfig(
    val pinOrUrl: String = "",
    val nickname: String = "",
    val targetAccuracyPercent: Int = 80,
    val gameMode: KahootGameMode = KahootGameMode.AUTO,
    val responseSpeed: ResponseSpeed = ResponseSpeed.NATURAL,
    val controlMode: MinigameControlMode = MinigameControlMode.HYBRID,
    val fallbackQuestionCount: Int? = null,
    val showCvOverlay: Boolean = true,
    val hapticFeedback: Boolean = true
) {
    fun normalizedStartUrl(): String {
        val trimmed = pinOrUrl.trim()
        return when {
            trimmed.startsWith("file:///android_asset/kahoot_test_suite.html", ignoreCase = true) -> trimmed
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains("kahoot.it", ignoreCase = true) -> "https://$trimmed"
            else -> "https://kahoot.it/"
        }
    }

    fun extractedPin(): String {
        val trimmed = pinOrUrl.trim()
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            return "999999"
        }
        if (trimmed.contains("kahoot.it", ignoreCase = true)) {
            val regex = Regex("""(?:challenge/|pin=|gameid=)(\d{4,12})""", RegexOption.IGNORE_CASE)
            return regex.find(trimmed)?.groupValues?.getOrNull(1) ?: ""
        }
        return trimmed.filter { it.isDigit() }
    }
}

enum class KahootPagePhase(val labelCz: String) {
    UNKNOWN("Načítám stránku…"),
    COOKIE_CONSENT("Zavírám cookies…"),
    ENTER_PIN("Zadávám Game PIN"),
    ENTER_NICKNAME("Zadávám přezdívku"),
    SPIN_NICKNAME("Generuji přezdívku"),
    LOBBY("Čekám v lobby"),
    QUESTION_LOADING("Připravuji další otázku"),
    QUESTION_ACTIVE("Řeším otázku"),
    FEEDBACK("Vyhodnocení odpovědi"),
    SCOREBOARD("Scoreboard"),
    CONFIDENCE_PROMPT("Volba jistoty"),
    MINIGAME_ARENA("Akční minihra"),
    PODIUM("Hra dokončena")
}

enum class QuestionType {
    QUIZ,
    TRUE_FALSE,
    MULTI_SELECT,
    TYPE_ANSWER,
    PUZZLE
}

data class KahootOptionDom(
    val index: Int,
    val text: String,
    val shape: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

data class KahootDomSnapshot(
    val url: String = "",
    val phase: KahootPagePhase = KahootPagePhase.UNKNOWN,
    val detectedModeHint: KahootGameMode = KahootGameMode.AUTO,
    val questionType: QuestionType = QuestionType.QUIZ,
    val questionText: String = "",
    val questionIndex: Int? = null,
    val totalQuestions: Int? = null,
    val options: List<KahootOptionDom> = emptyList(),
    val hasMedia: Boolean = false,
    val hasSubmitButton: Boolean = false,
    val submitButtonX: Float? = null,
    val submitButtonY: Float? = null,
    val feedbackResult: FeedbackOutcome = FeedbackOutcome.UNKNOWN,
    val correctInventoryCount: Int? = null,
    val hasNextButton: Boolean = false,
    val hasCanvas: Boolean = false,
    val hasBoostHoldButton: Boolean = false,
    val boostButtonX: Float? = null,
    val boostButtonY: Float? = null,
    val actionButtonTexts: List<String> = emptyList(),
    val pageTextSnippet: String = ""
) {
    fun questionFingerprint(): String {
        val optSig = options.joinToString("|") { "${it.index}:${it.text.trim()}" }
        return "${questionIndex ?: -1}#${questionText.trim()}#$optSig"
    }
}

enum class FeedbackOutcome {
    CORRECT,
    WRONG,
    UNKNOWN
}

data class QuizAiDecision(
    val correctIndices: List<Int>,
    val wrongIndices: List<Int>,
    val typedAnswer: String? = null,
    val typedWrongAnswer: String? = null,
    val confidence: Double = 0.9,
    val explanation: String = "",
    val modelUsed: String = "",
    val latencyMs: Long = 0L
)

data class MinigamePoint(
    val normX: Float,
    val normY: Float
)

data class MinigameZoneBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val isDanger: Boolean
)

data class MinigameVisionFrame(
    val activeMode: KahootGameMode = KahootGameMode.ROBOT_RUN_SAFE_ZONE,
    val safeTarget: MinigamePoint? = null,
    val playerPosition: MinigamePoint? = null,
    val dangerZones: List<MinigameZoneBox> = emptyList(),
    val safeZoneConfidence: Float = 0f,
    val greenCoveragePercent: Float = 0f,
    val dangerCoveragePercent: Float = 0f,
    val actionDescriptionCz: String = "Skenuji arénu…",
    val steeringDx: Float = 0f,
    val steeringDy: Float = 0f,
    val shouldTapTarget: Boolean = false,
    val shouldHoldBoost: Boolean = false,
    val frameTimeMs: Long = 0L
)

enum class LogSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
    INTENTIONAL_MISS
}

data class BotLogEntry(
    val id: Long,
    val timestampLabel: String,
    val title: String,
    val detail: String,
    val severity: LogSeverity
)

data class AccuracySnapshot(
    val targetPercent: Int = 80,
    val totalQuestions: Int? = null,
    val currentQuestionNumber: Int = 0,
    val actualCorrect: Int = 0,
    val actualWrong: Int = 0,
    val plannedTotalErrors: Int = 0,
    val errorsStillNeeded: Int = 0,
    val shouldMissNextQuestion: Boolean = false,
    val currentAccuracyPercent: Int = 100,
    val projectedFinalPercent: Int = 100,
    val summaryCz: String = "Čekám na start kvízu"
)

data class BotUiState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val phase: KahootPagePhase = KahootPagePhase.UNKNOWN,
    val activeMode: KahootGameMode = KahootGameMode.AUTO,
    val statusBannerCz: String = "Připraveno ke spuštění",
    val accuracy: AccuracySnapshot = AccuracySnapshot(),
    val latestVisionFrame: MinigameVisionFrame? = null,
    val logs: List<BotLogEntry> = emptyList(),
    val lastError: String? = null,
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = "",
    val learnedVerifiedCount: Int = 0,
    val learnedEliminatedMistakesCount: Int = 0
)
