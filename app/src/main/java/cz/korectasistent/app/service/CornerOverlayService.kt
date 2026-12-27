package cz.korectasistent.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import cz.korectasistent.app.MainActivity
import cz.korectasistent.app.R
import cz.korectasistent.app.data.GeminiQuizClient
import cz.korectasistent.app.data.SecureKeyVault
import cz.korectasistent.app.data.VisualAnswerCache
import cz.korectasistent.app.engine.SharedQuizCoordinator
import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.CornerPosition
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.model.ScanHistoryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Plovoucí Rohový Overlay (všechny funkce z cerect asstent 2 sloučené do Korect Asistenta):
 * - Stealth rohové tlačítko (▲ červená, ◆ modrá, ● žlutá, ■ zelená, nebo červené ! při chybě)
 * - Volitelná rozbalovací karta odpovědi (potažením ke kraji schovat + tlačítko Kopírovat)
 * - Podpora rotace Portrait i Landscape
 * - V Klasickém módu SDÍLÍ jeden jediný Gemini dotaz s autonomním AI botem (0 extra API dotazů!)
 * - V Robot Runu řeší vlastní otázky zvlášť NEBO je okamžitě vytáhne ze sdíleného úložiště (VisualAnswerCache)!
 */
class CornerOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val geminiClient = GeminiQuizClient()

    private lateinit var windowManager: WindowManager
    private lateinit var vault: SecureKeyVault
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private lateinit var visualCache: VisualAnswerCache

    private var overlayView: FrameLayout? = null
    private var triggerButton: FrameLayout? = null
    private var triggerIcon: TextView? = null
    private var triggerProgressBar: ProgressBar? = null
    private var answerCard: LinearLayout? = null
    private var answerTextView: TextView? = null
    private var explanationTextView: TextView? = null
    private var sourceBadgeView: TextView? = null

    private var autoDismissRunnable: Runnable? = null
    private var isAnalyzing: Boolean = false
    private var isCardExpanded: Boolean = false
    private var currentDetectedShape: OptionShape? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        vault = SecureKeyVault(this)
        visualCache = VisualAnswerCache(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        screenCaptureManager = ScreenCaptureManager(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent.action == ACTION_REFRESH_LAYOUT) {
            removeOverlayView()
            showOverlay()
            return START_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != 0 && resultData != null) {
            startForegroundNotification()
            val metrics = resources.displayMetrics
            screenCaptureManager.initialize(resultCode, resultData, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            showOverlay()
            _isServiceRunning.value = true
            observeClassicAutoPush()
        } else {
            stopSelf()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        screenCaptureManager.ensureCurrentOrientation()
    }

    private fun observeClassicAutoPush() {
        serviceScope.launch {
            SharedQuizCoordinator.classicAutoPush.collect { sharedResult ->
                if (!vault.isClassicSingleQuerySharingEnabled() || !vault.isAutoPushClassicToOverlayEnabled()) {
                    return@collect
                }
                vault.recordSavedApiCall()
                presentOverlayResult(sharedResult, saveToHistory = true)
            }
        }
    }

    private fun startForegroundNotification() {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Rohový Overlay je aktivní")
            .setContentText("Klepněte do rohu obrazovky • V Klasiku sdílí 1 dotaz s AI botem")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Rohový AI Overlay",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Plovoucí rohový asistent pro čtení obrazovky"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun showOverlay() {
        if (overlayView != null) return
        val position = vault.getCornerPosition()
        val opacity = vault.getCornerOpacity()

        val windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = position.gravity
            x = dpToPx(10)
            y = dpToPx(14)
        }

        val root = FrameLayout(this)
        overlayView = root

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = when (position) {
                CornerPosition.TOP_RIGHT, CornerPosition.BOTTOM_RIGHT -> Gravity.END
                CornerPosition.TOP_LEFT, CornerPosition.BOTTOM_LEFT -> Gravity.START
            }
        }

        val badgeSize = dpToPx(42)
        val badge = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(badgeSize, badgeSize).apply {
                val m = dpToPx(4)
                setMargins(m, m, m, m)
            }
            alpha = opacity.coerceIn(0.05f, 1.0f)
            background = createBadgeBackground(null)
            isClickable = true
            isFocusable = true
            elevation = dpToPx(6).toFloat()
            setOnClickListener { onCornerTriggerClicked() }
        }
        triggerButton = badge

        val icon = TextView(this).apply {
            text = "✦"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        triggerIcon = icon
        badge.addView(icon)

        val progress = ProgressBar(this).apply {
            visibility = View.GONE
            isIndeterminate = true
            val pSize = dpToPx(22)
            layoutParams = FrameLayout.LayoutParams(pSize, pSize).apply { gravity = Gravity.CENTER }
            indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
        }
        triggerProgressBar = progress
        badge.addView(progress)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dpToPx(286), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                val m = dpToPx(6)
                setMargins(m, m, m, m)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(16).toFloat()
                setColor(Color.parseColor("#0F172A"))
                setStroke(dpToPx(1), Color.parseColor("#4338CA"))
            }
            val pad = dpToPx(14)
            setPadding(pad, pad, pad, pad)
            elevation = dpToPx(16).toFloat()
        }
        setupCardSwipeDismiss(card, position)
        answerCard = card

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        headerRow.addView(
            TextView(this).apply {
                text = "SPRÁVNÁ ODPOVĚĎ • Potažením schovat"
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#94A3B8"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        headerRow.addView(
            ImageView(this).apply {
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                setColorFilter(Color.parseColor("#94A3B8"))
                val cSize = dpToPx(22)
                layoutParams = LinearLayout.LayoutParams(cSize, cSize)
                setOnClickListener { hideAnswerCard() }
            }
        )
        card.addView(headerRow)

        val ansTv = TextView(this).apply {
            text = ""
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#34D399"))
            setPadding(0, dpToPx(6), 0, dpToPx(4))
        }
        answerTextView = ansTv
        card.addView(ansTv)

        val expTv = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#E2E8F0"))
            setLineSpacing(dpToPx(2).toFloat(), 1.15f)
            setPadding(0, 0, 0, dpToPx(8))
        }
        explanationTextView = expTv
        card.addView(expTv)

        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val badgeTv = TextView(this).apply {
            text = "⚡ Gemini AI"
            textSize = 10.5f
            setTextColor(Color.parseColor("#34D399"))
            val p = dpToPx(5)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(8).toFloat()
                setColor(Color.parseColor("#064E3B"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        sourceBadgeView = badgeTv
        footerRow.addView(badgeTv)

        footerRow.addView(
            TextView(this).apply {
                text = "Kopírovat"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#818CF8"))
                val p = dpToPx(6)
                setPadding(p, p, p, p)
                setOnClickListener {
                    val textToCopy = "${answerTextView?.text ?: ""}\n${explanationTextView?.text ?: ""}".trim()
                    copyToClipboard(textToCopy)
                    Toast.makeText(this@CornerOverlayService, "Odpověď zkopírována", Toast.LENGTH_SHORT).show()
                }
            }
        )
        card.addView(footerRow)

        when (position) {
            CornerPosition.TOP_RIGHT, CornerPosition.TOP_LEFT -> {
                container.addView(badge)
                container.addView(card)
            }
            CornerPosition.BOTTOM_RIGHT, CornerPosition.BOTTOM_LEFT -> {
                container.addView(card)
                container.addView(badge)
            }
        }

        root.addView(container)
        runCatching { windowManager.addView(root, windowParams) }
    }

    private fun setupCardSwipeDismiss(card: LinearLayout, position: CornerPosition) {
        var startX = 0f
        var startY = 0f
        var dragging = false
        card.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (hypot(dx.toDouble(), dy.toDouble()) > dpToPx(10)) {
                        dragging = true
                        v.translationX = dx
                        v.translationY = dy
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val dx = event.rawX - startX
                        val dy = event.rawY - startY
                        val thr = dpToPx(35)
                        val swipedCorner = when (position) {
                            CornerPosition.TOP_RIGHT -> dx > thr || dy < -thr
                            CornerPosition.BOTTOM_RIGHT -> dx > thr || dy > thr
                            CornerPosition.TOP_LEFT -> dx < -thr || dy < -thr
                            CornerPosition.BOTTOM_LEFT -> dx < -thr || dy > thr
                        }
                        if (swipedCorner || abs(dx) > dpToPx(60) || abs(dy) > dpToPx(60)) {
                            vibrateFeedback()
                            hideAnswerCard()
                        } else {
                            v.animate().translationX(0f).translationY(0f).setDuration(150L).start()
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun createBadgeBackground(optionShape: OptionShape?, isError: Boolean = false): RippleDrawable {
        val hexColor = when {
            isError -> "#DC2626"
            optionShape != null && optionShape != OptionShape.UNKNOWN -> optionShape.colorHex
            else -> "#4F46E5"
        }
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(12).toFloat()
            setColor(Color.parseColor(hexColor))
            setStroke(dpToPx(2), Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#80FFFFFF")), drawable, null)
    }

    private fun onCornerTriggerClicked() {
        vibrateFeedback()
        if (currentDetectedShape != null || isCardExpanded) {
            resetCornerBadge()
            hideAnswerCard()
            return
        }
        if (isAnalyzing) return

        isAnalyzing = true
        triggerIcon?.visibility = View.GONE
        triggerProgressBar?.visibility = View.VISIBLE
        triggerButton?.alpha = vault.getCornerOpacity().coerceIn(0.05f, 1.0f)

        serviceScope.launch {
            try {
                val sharingEnabled = vault.isClassicSingleQuerySharingEnabled()

                // 1) KLASICKÝ MÓD: nejdřív zkontroluj sdílenou odpověď (nebo počkej na běžící 1 dotaz AI bota!)
                val sharedClassic = SharedQuizCoordinator.awaitOrGetClassicAnswerForOverlay(sharingEnabled)
                if (sharedClassic != null) {
                    vault.recordSavedApiCall()
                    finishAnalyzingUi()
                    presentOverlayResult(sharedClassic, saveToHistory = true)
                    return@launch
                }

                // 2) Sejmi aktuální obrazovku přes MediaProjection (s automatickou podporou rotace)
                val bitmap = withContext(Dispatchers.Default) {
                    var shot = screenCaptureManager.captureScreen()
                    if (shot == null) {
                        delay(120L)
                        shot = screenCaptureManager.captureScreen()
                    }
                    shot
                }
                if (bitmap == null) {
                    finishAnalyzingUi()
                    showErrorFeedback("Nepodařilo se zachytit obrazovku. Restartuj Rohový Overlay.")
                    return@launch
                }

                // 3) ROBOT RUN & OPAKOVANÉ OTÁZKY: nejdřív zkontroluj trvalé lokální úložiště (0 API dotazů!)
                val cachedFromStorage = withContext(Dispatchers.Default) {
                    visualCache.findMatch(bitmap)
                }
                if (cachedFromStorage != null) {
                    bitmap.recycle()
                    vault.recordSavedApiCall()
                    finishAnalyzingUi()
                    presentOverlayResult(cachedFromStorage, saveToHistory = true)
                    return@launch
                }

                // 4) Nová otázka -> 1 dotaz na Gemini API (Rohový Overlay používá hlavní klíč č. 1; v Robot Runu bot používá klíč č. 2!)
                val apiKey = vault.getApiKey().orEmpty()
                vault.recordApiCall()
                var result = geminiClient.analyzeScreenForOverlay(apiKey, bitmap)
                if (result.isFailure) {
                    val backupKey = vault.getBotApiKey()
                    if (!backupKey.isNullOrBlank() && backupKey != apiKey) {
                        result = geminiClient.analyzeScreenForOverlay(backupKey, bitmap)
                    }
                }

                result.onSuccess { answer ->
                    withContext(Dispatchers.Default) {
                        visualCache.store(bitmap, answer)
                    }
                    SharedQuizCoordinator.publishClassicOverlayResult(answer, sharingEnabled)
                    bitmap.recycle()
                    finishAnalyzingUi()
                    presentOverlayResult(answer, saveToHistory = true)
                }.onFailure { err ->
                    bitmap.recycle()
                    finishAnalyzingUi()
                    showErrorFeedback(err.message ?: "Chyba při komunikaci s Gemini API.")
                }
            } catch (e: Exception) {
                finishAnalyzingUi()
                showErrorFeedback(e.message ?: "Neočekávaná chyba overlaye.")
            }
        }
    }

    private fun finishAnalyzingUi() {
        isAnalyzing = false
        triggerProgressBar?.visibility = View.GONE
        triggerIcon?.visibility = View.VISIBLE
    }

    private fun presentOverlayResult(answer: OverlayAnswerResult, saveToHistory: Boolean) {
        _lastDetectedAnswer.value = answer
        if (saveToHistory) {
            vault.addScanHistoryItem(
                ScanHistoryItem(
                    id = UUID.randomUUID().toString(),
                    optionShape = answer.optionShape,
                    directAnswer = answer.directAnswer,
                    explanation = answer.explanation,
                    questionSummary = answer.questionSummary,
                    timestamp = System.currentTimeMillis(),
                    modelUsed = answer.modelUsed,
                    durationMs = answer.durationMs,
                    origin = answer.origin
                )
            )
            _historyVersion.value = _historyVersion.value + 1
        }

        val popupDisabled = vault.isPopupCardDisabled()
        val stealthOnly = vault.isStealthBadgeMode()

        if (vault.isWatchNotificationEnabled()) {
            WatchNotifier.sendSymbolToWatch(this, answer)
        }

        if (answer.optionShape != OptionShape.UNKNOWN) {
            showStealthOptionBadge(answer.optionShape)
            if (!popupDisabled && !stealthOnly) {
                showAnswerCard(answer)
            }
        } else {
            if (!popupDisabled) {
                showAnswerCard(answer)
            } else {
                // I při vypnuté kartě zobraz krátce text z úložiště / textové otázky
                showAnswerCard(answer)
            }
        }
    }

    private fun showErrorFeedback(message: String) {
        if (vault.isPopupCardDisabled()) {
            currentDetectedShape = OptionShape.UNKNOWN
            triggerButton?.background = createBadgeBackground(null, isError = true)
            triggerButton?.alpha = 1.0f
            triggerIcon?.text = "!"
            triggerIcon?.textSize = 24f
            scheduleAutoDismiss()
        } else {
            showAnswerCard(
                OverlayAnswerResult(
                    optionShape = OptionShape.UNKNOWN,
                    directAnswer = "Chyba analýzy",
                    explanation = message,
                    modelUsed = "Overlay",
                    durationMs = 0L
                )
            )
        }
    }

    private fun showStealthOptionBadge(shape: OptionShape) {
        currentDetectedShape = shape
        triggerButton?.background = createBadgeBackground(shape)
        triggerButton?.alpha = 1.0f
        triggerIcon?.text = shape.symbol
        triggerIcon?.textSize = 24f
        scheduleAutoDismiss()
    }

    private fun resetCornerBadge() {
        currentDetectedShape = null
        triggerButton?.background = createBadgeBackground(null)
        triggerButton?.alpha = vault.getCornerOpacity().coerceIn(0.05f, 1.0f)
        triggerIcon?.text = "✦"
        triggerIcon?.textSize = 20f
    }

    private fun showAnswerCard(answer: OverlayAnswerResult) {
        answerCard?.translationX = 0f
        answerCard?.translationY = 0f
        answerTextView?.text = if (answer.optionShape != OptionShape.UNKNOWN) {
            "${answer.optionShape.symbol} ${answer.directAnswer}"
        } else {
            answer.directAnswer
        }
        explanationTextView?.text = answer.explanation

        val timeLabel = if (answer.durationMs > 0L) {
            String.format(Locale.US, "%.1fs", answer.durationMs / 1000.0)
        } else {
            ""
        }
        val originLabel = when (answer.origin) {
            AnswerOrigin.SHARED_CLASSIC -> "⚡ Sdíleno s AI botem • 0 API"
            AnswerOrigin.STORAGE_MEMORY -> "⚡ Z úložiště • 0 API"
            AnswerOrigin.GEMINI_API -> {
                val m = answer.modelUsed.ifBlank { "Gemini AI" }
                if (timeLabel.isNotBlank()) "⚡ $m • $timeLabel" else "⚡ $m"
            }
        }
        sourceBadgeView?.text = originLabel
        sourceBadgeView?.visibility = View.VISIBLE
        answerCard?.visibility = View.VISIBLE
        isCardExpanded = true
        scheduleAutoDismiss()
    }

    private fun scheduleAutoDismiss() {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        val delayMs = vault.getAutoDismissSeconds() * 1000L
        if (delayMs > 0L) {
            val r = Runnable {
                resetCornerBadge()
                hideAnswerCard()
            }
            autoDismissRunnable = r
            mainHandler.postDelayed(r, delayMs)
        }
    }

    private fun hideAnswerCard() {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        answerCard?.visibility = View.GONE
        answerCard?.translationX = 0f
        answerCard?.translationY = 0f
        isCardExpanded = false
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Správná odpověď", text))
    }

    private fun vibrateFeedback() {
        if (!vault.isHapticEnabled()) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), resources.displayMetrics).toInt()

    private fun removeOverlayView() {
        overlayView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        overlayView = null
        triggerButton = null
        triggerIcon = null
        triggerProgressBar = null
        answerCard = null
        answerTextView = null
        explanationTextView = null
        sourceBadgeView = null
    }

    override fun onDestroy() {
        super.onDestroy()
        _isServiceRunning.value = false
        serviceScope.cancel()
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        removeOverlayView()
        screenCaptureManager.release()
    }

    companion object {
        private const val CHANNEL_ID = "korect_corner_overlay_channel"
        private const val NOTIFICATION_ID = 4040
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val ACTION_REFRESH_LAYOUT = "cz.korectasistent.app.REFRESH_OVERLAY"

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

        private val _lastDetectedAnswer = MutableStateFlow<OverlayAnswerResult?>(null)
        val lastDetectedAnswer: StateFlow<OverlayAnswerResult?> = _lastDetectedAnswer.asStateFlow()

        private val _historyVersion = MutableStateFlow(0)
        val historyVersion: StateFlow<Int> = _historyVersion.asStateFlow()

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, CornerOverlayService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun refreshLayoutIfRunning(context: Context) {
            if (!_isServiceRunning.value) return
            val intent = Intent(context, CornerOverlayService::class.java).apply {
                action = ACTION_REFRESH_LAYOUT
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CornerOverlayService::class.java))
        }
    }
}
