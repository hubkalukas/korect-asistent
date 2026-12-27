package cz.korectasistent.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import cz.korectasistent.app.R
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import java.util.concurrent.atomic.AtomicInteger

/**
 * Odesílá stručný znak a barvu (např. "▲ Červená", "◆ Modrá") jako systémovou notifikaci,
 * kterou oficiální aplikace Mi Fitness / Notify for Xiaomi okamžitě zobrazí na displeji
 * Xiaomi Smart Band 11 NFC (i při otevřené kalkulačce nebo ciferníku).
 */
object WatchNotifier {

    const val WATCH_CHANNEL_ID = "korect_watch_symbol_stealth_v2"
    private const val LEGACY_CHANNEL_ID = "korect_watch_symbol_channel"
    private const val BASE_NOTIFICATION_ID = 5100
    private const val ID_RANGE = 100
    private const val AUTO_TIMEOUT_MS = 1_500L

    private val idCounter = AtomicInteger(0)
    private val testShapeCounter = AtomicInteger(0)
    @Volatile
    private var lastPostedId: Int = -1

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Odstraň starý HIGH kanál, aby na mobilu nikdy nevyskakoval horní banner
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }

        val existing = nm.getNotificationChannel(WATCH_CHANNEL_ID)
        if (existing != null) return

        // IMPORTANCE_DEFAULT: nikdy nezobrazí heads-up banner přes obrazovku mobilu,
        // ale Mi Fitness / NotificationListener jej spolehlivě zachytí a přepošle na hodinky.
        val channel = NotificationChannel(
            WATCH_CHANNEL_ID,
            "Znak na hodinky (skryté na mobilu)",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Tiché předání znaku na chytrý náramek bez vyskakování na displeji mobilu"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = NotificationCompat.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)
    }

    /**
     * Formátuje odpověď čistě pro malý displej hodinek:
     * - 1 tvar: titulek "▲ Červená", tělo "▲"
     * - více tvarů: titulek "▲ Červená + ■ Zelená", tělo "▲  ■"
     * - textová otázka: titulek "✦ Odpověď", tělo krátký text
     */
    fun formatForWatch(answer: OverlayAnswerResult): Pair<String, String> {
        val multiShapes = answer.correctIndices
            .distinct()
            .map { OptionShape.fromIndex(it) }
            .filter { it != OptionShape.UNKNOWN }

        if (multiShapes.size > 1) {
            val title = multiShapes.joinToString(" + ") { "${it.symbol} ${it.czechName}" }
            val body = multiShapes.joinToString("  ") { it.symbol }
            return title to body
        }

        val shape = if (answer.optionShape != OptionShape.UNKNOWN) {
            answer.optionShape
        } else {
            multiShapes.firstOrNull() ?: OptionShape.UNKNOWN
        }

        return if (shape != OptionShape.UNKNOWN) {
            "${shape.symbol} ${shape.czechName}" to shape.symbol
        } else {
            val shortText = answer.directAnswer.trim().ifBlank { "—" }.take(40)
            "✦ Odpověď" to shortText
        }
    }

    fun sendSymbolToWatch(context: Context, answer: OverlayAnswerResult): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val (title, body) = formatForWatch(answer)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Zruš předchozí notifikaci a použij nové ID, aby Mi Fitness každou otázku ihned přeposlalo
        val prev = lastPostedId
        if (prev >= BASE_NOTIFICATION_ID) {
            nm.cancel(prev)
        }
        val nextId = BASE_NOTIFICATION_ID + (idCounter.getAndIncrement() % ID_RANGE)
        lastPostedId = nextId

        val notification = NotificationCompat.Builder(context, WATCH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setSilent(true)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setWhen(System.currentTimeMillis())
            .setTimeoutAfter(AUTO_TIMEOUT_MS)
            .build()

        nm.notify(nextId, notification)
        return true
    }

    fun sendTestSymbol(context: Context): OptionShape? {
        if (!hasNotificationPermission(context)) return null
        val shapes = listOf(
            OptionShape.RED_TRIANGLE,
            OptionShape.BLUE_DIAMOND,
            OptionShape.YELLOW_CIRCLE,
            OptionShape.GREEN_SQUARE
        )
        val shape = shapes[testShapeCounter.getAndIncrement() % shapes.size]
        val ok = sendSymbolToWatch(
            context,
            OverlayAnswerResult(
                optionShape = shape,
                correctIndices = listOf(shape.index),
                directAnswer = shape.czechName
            )
        )
        return if (ok) shape else null
    }
}
