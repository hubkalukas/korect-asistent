package cz.korectasistent.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.ApiUsageStats
import cz.korectasistent.app.model.CornerPosition
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.MinigameControlMode
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.ResponseSpeed
import cz.korectasistent.app.model.ScanHistoryItem
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Lokální šifrované úložiště pro Gemini API klíč (Android Keystore AES-256-GCM)
 * a uživatelská nastavení. Žádný klíč není natvrdo v kódu.
 */
class SecureKeyVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasApiKey(): Boolean = !getApiKey().isNullOrBlank()
    fun hasBotApiKey(): Boolean = !getBotApiKey().isNullOrBlank()

    fun saveApiKey(rawKey: String) {
        saveEncryptedKey(rawKey, KEY_API_CIPHERTEXT, KEY_API_MASKED)
    }

    fun getApiKey(): String? = readEncryptedKey(KEY_API_CIPHERTEXT)

    fun getMaskedApiKey(): String = prefs.getString(KEY_API_MASKED, "") ?: ""

    fun clearApiKey() {
        prefs.edit()
            .remove(KEY_API_CIPHERTEXT)
            .remove(KEY_API_MASKED)
            .apply()
    }

    /**
     * Volitelný 2. Gemini API klíč (zašifrovaný stejným AES-256-GCM klíčem):
     * V Robot Runu (kde má každý profil jiné otázky současně) používá AI Hráč (bot) tento vlastní klíč,
     * zatímco tvůj Rohový Overlay používá hlavní klíč č. 1 — takže na sebe nikdy nečekají!
     */
    fun saveBotApiKey(rawKey: String) {
        saveEncryptedKey(rawKey, KEY_BOT_API_CIPHERTEXT, KEY_BOT_API_MASKED)
    }

    fun getBotApiKey(): String? = readEncryptedKey(KEY_BOT_API_CIPHERTEXT)

    fun getMaskedBotApiKey(): String = prefs.getString(KEY_BOT_API_MASKED, "") ?: ""

    fun clearBotApiKey() {
        prefs.edit()
            .remove(KEY_BOT_API_CIPHERTEXT)
            .remove(KEY_BOT_API_MASKED)
            .apply()
    }

    /**
     * Vrátí správný API klíč pro AI bota:
     * - V Robot Runu / nezávislých minihrách preferuje volitelný 2. klíč (pokud je uložen), jinak hlavní klíč.
     * - V Klasickém módu používá hlavní klíč č. 1 (protože se sdílí jediný dotaz).
     */
    fun resolveApiKeyForBot(isIndependentMode: Boolean): String {
        if (isIndependentMode) {
            val botKey = getBotApiKey()
            if (!botKey.isNullOrBlank()) return botKey
        }
        return getApiKey().orEmpty()
    }

    fun resolveFallbackApiKeyForBot(isIndependentMode: Boolean): String? {
        if (isIndependentMode) {
            val botKey = getBotApiKey()
            val primaryKey = getApiKey()
            if (!botKey.isNullOrBlank() && !primaryKey.isNullOrBlank() && botKey != primaryKey) {
                return primaryKey
            }
        }
        return null
    }

    private fun saveEncryptedKey(rawKey: String, cipherPrefKey: String, maskPrefKey: String) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(cipherPrefKey).remove(maskPrefKey).apply()
            return
        }
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)

        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        val masked = maskKey(cleaned)
        prefs.edit()
            .putString(cipherPrefKey, encoded)
            .putString(maskPrefKey, masked)
            .apply()
    }

    private fun readEncryptedKey(cipherPrefKey: String): String? {
        val encoded = prefs.getString(cipherPrefKey, null) ?: return null
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH) return null
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun getLastNickname(): String = prefs.getString(KEY_LAST_NICKNAME, "") ?: ""
    fun saveLastNickname(nickname: String) {
        prefs.edit().putString(KEY_LAST_NICKNAME, nickname.trim()).apply()
    }

    fun getDefaultTargetPercent(): Int = prefs.getInt(KEY_DEFAULT_TARGET, 80).coerceIn(50, 100)
    fun saveDefaultTargetPercent(percent: Int) {
        prefs.edit().putInt(KEY_DEFAULT_TARGET, percent.coerceIn(50, 100)).apply()
    }

    fun getDefaultSpeed(): ResponseSpeed {
        val name = prefs.getString(KEY_DEFAULT_SPEED, ResponseSpeed.NATURAL.name)
        return runCatching { ResponseSpeed.valueOf(name ?: "") }.getOrDefault(ResponseSpeed.NATURAL)
    }

    fun saveDefaultSpeed(speed: ResponseSpeed) {
        prefs.edit().putString(KEY_DEFAULT_SPEED, speed.name).apply()
    }

    fun getDefaultMode(): KahootGameMode {
        val name = prefs.getString(KEY_DEFAULT_MODE, KahootGameMode.AUTO.name)
        return runCatching { KahootGameMode.valueOf(name ?: "") }.getOrDefault(KahootGameMode.AUTO)
    }

    fun saveDefaultMode(mode: KahootGameMode) {
        prefs.edit().putString(KEY_DEFAULT_MODE, mode.name).apply()
    }

    fun getDefaultControlMode(): MinigameControlMode {
        val name = prefs.getString(KEY_CONTROL_MODE, MinigameControlMode.HYBRID.name)
        return runCatching { MinigameControlMode.valueOf(name ?: "") }.getOrDefault(MinigameControlMode.HYBRID)
    }

    fun saveDefaultControlMode(mode: MinigameControlMode) {
        prefs.edit().putString(KEY_CONTROL_MODE, mode.name).apply()
    }

    fun isShowCvOverlay(): Boolean = prefs.getBoolean(KEY_CV_OVERLAY, true)
    fun saveShowCvOverlay(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CV_OVERLAY, enabled).apply()
    }

    fun isHapticEnabled(): Boolean = prefs.getBoolean(KEY_HAPTIC, true)
    fun saveHapticEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    // --- Nastavení Rohového Overlaye (sloučeno z cerect asstent 2) ---

    fun getCornerPosition(): CornerPosition =
        CornerPosition.fromName(prefs.getString(KEY_CORNER_POSITION_V2, CornerPosition.BOTTOM_RIGHT.name))

    fun saveCornerPosition(pos: CornerPosition) {
        prefs.edit().putString(KEY_CORNER_POSITION_V2, pos.name).apply()
    }

    fun isAutoStartOverlayEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_START_OVERLAY, true)
    fun saveAutoStartOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_START_OVERLAY, enabled).apply()
    }

    fun getCornerOpacity(): Float = prefs.getFloat(KEY_CORNER_OPACITY, 0.20f).coerceIn(0.05f, 1.0f)
    fun saveCornerOpacity(alpha: Float) {
        prefs.edit().putFloat(KEY_CORNER_OPACITY, alpha.coerceIn(0.05f, 1.0f)).apply()
    }

    fun getAutoDismissSeconds(): Int = prefs.getInt(KEY_AUTO_DISMISS_SEC, 4).coerceIn(0, 15)
    fun saveAutoDismissSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_AUTO_DISMISS_SEC, seconds.coerceIn(0, 15)).apply()
    }

    fun isStealthBadgeMode(): Boolean = prefs.getBoolean(KEY_STEALTH_BADGE, true)
    fun saveStealthBadgeMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STEALTH_BADGE, enabled).apply()
    }

    fun isPopupCardDisabled(): Boolean = prefs.getBoolean(KEY_DISABLE_POPUP_CARD, false)
    fun savePopupCardDisabled(disabled: Boolean) {
        prefs.edit().putBoolean(KEY_DISABLE_POPUP_CARD, disabled).apply()
    }

    fun isClassicSingleQuerySharingEnabled(): Boolean = prefs.getBoolean(KEY_CLASSIC_SINGLE_QUERY, true)
    fun saveClassicSingleQuerySharingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLASSIC_SINGLE_QUERY, enabled).apply()
    }

    fun isAutoPushClassicToOverlayEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_PUSH_CLASSIC, true)
    fun saveAutoPushClassicToOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PUSH_CLASSIC, enabled).apply()
    }

    fun isFullBackgroundModeEnabled(): Boolean = prefs.getBoolean(KEY_FULL_BACKGROUND_MODE, true)
    fun saveFullBackgroundModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FULL_BACKGROUND_MODE, enabled).apply()
    }

    fun isWatchNotificationEnabled(): Boolean = prefs.getBoolean(KEY_WATCH_NOTIFICATION, true)
    fun saveWatchNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WATCH_NOTIFICATION, enabled).apply()
    }

    fun recordApiCall() {
        val now = System.currentTimeMillis()
        val today = todayDateKey(now)
        val savedDate = prefs.getString(KEY_API_USAGE_DATE, "") ?: ""
        val current = if (savedDate == today) prefs.getInt(KEY_API_USAGE_TODAY, 0) else 0
        val savedCalls = if (savedDate == today) prefs.getInt(KEY_API_SAVED_TODAY, 0) else 0
        prefs.edit()
            .putString(KEY_API_USAGE_DATE, today)
            .putInt(KEY_API_USAGE_TODAY, current + 1)
            .putInt(KEY_API_SAVED_TODAY, savedCalls)
            .apply()
        synchronized(recentCallTimestamps) {
            recentCallTimestamps.add(now)
            recentCallTimestamps.removeAll { now - it > 60_000L }
        }
    }

    fun recordSavedApiCall() {
        val now = System.currentTimeMillis()
        val today = todayDateKey(now)
        val savedDate = prefs.getString(KEY_API_USAGE_DATE, "") ?: ""
        val current = if (savedDate == today) prefs.getInt(KEY_API_USAGE_TODAY, 0) else 0
        val savedCalls = if (savedDate == today) prefs.getInt(KEY_API_SAVED_TODAY, 0) else 0
        prefs.edit()
            .putString(KEY_API_USAGE_DATE, today)
            .putInt(KEY_API_USAGE_TODAY, current)
            .putInt(KEY_API_SAVED_TODAY, savedCalls + 1)
            .apply()
    }

    fun getApiUsageStats(): ApiUsageStats {
        val now = System.currentTimeMillis()
        val today = todayDateKey(now)
        val savedDate = prefs.getString(KEY_API_USAGE_DATE, "") ?: ""
        val usedToday = if (savedDate == today) prefs.getInt(KEY_API_USAGE_TODAY, 0) else 0
        val savedToday = if (savedDate == today) prefs.getInt(KEY_API_SAVED_TODAY, 0) else 0
        val usedMin = synchronized(recentCallTimestamps) {
            recentCallTimestamps.removeAll { now - it > 60_000L }
            recentCallTimestamps.size
        }
        return ApiUsageStats(
            usedToday = usedToday,
            savedBySharingToday = savedToday,
            usedThisMinute = usedMin,
            dateKey = today
        )
    }

    fun resetTodayApiUsage() {
        val today = todayDateKey(System.currentTimeMillis())
        prefs.edit()
            .putString(KEY_API_USAGE_DATE, today)
            .putInt(KEY_API_USAGE_TODAY, 0)
            .putInt(KEY_API_SAVED_TODAY, 0)
            .apply()
        synchronized(recentCallTimestamps) { recentCallTimestamps.clear() }
    }

    fun getScanHistory(): List<ScanHistoryItem> {
        val raw = prefs.getString(KEY_SCAN_HISTORY, "[]") ?: "[]"
        val out = mutableListOf<ScanHistoryItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val shape = runCatching { OptionShape.valueOf(o.optString("shape", "UNKNOWN")) }
                    .getOrDefault(OptionShape.UNKNOWN)
                val origin = runCatching { AnswerOrigin.valueOf(o.optString("origin", "GEMINI_API")) }
                    .getOrDefault(AnswerOrigin.GEMINI_API)
                out.add(
                    ScanHistoryItem(
                        id = o.optString("id", "$i"),
                        optionShape = shape,
                        directAnswer = o.optString("directAnswer", ""),
                        explanation = o.optString("explanation", ""),
                        questionSummary = o.optString("questionSummary", ""),
                        timestamp = o.optLong("timestamp", 0L),
                        modelUsed = o.optString("modelUsed", ""),
                        durationMs = o.optLong("durationMs", 0L),
                        origin = origin
                    )
                )
            }
        }
        return out
    }

    fun addScanHistoryItem(item: ScanHistoryItem) {
        val updated = (listOf(item) + getScanHistory()).take(30)
        runCatching {
            val arr = JSONArray()
            updated.forEach { entry ->
                arr.put(
                    JSONObject()
                        .put("id", entry.id)
                        .put("shape", entry.optionShape.name)
                        .put("directAnswer", entry.directAnswer)
                        .put("explanation", entry.explanation)
                        .put("questionSummary", entry.questionSummary)
                        .put("timestamp", entry.timestamp)
                        .put("modelUsed", entry.modelUsed)
                        .put("durationMs", entry.durationMs)
                        .put("origin", entry.origin.name)
                )
            }
            prefs.edit().putString(KEY_SCAN_HISTORY, arr.toString()).apply()
        }
    }

    fun clearScanHistory() {
        prefs.edit().remove(KEY_SCAN_HISTORY).apply()
    }

    private fun todayDateKey(nowMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    private fun maskKey(key: String): String {
        if (key.length <= 8) return "••••••••"
        return "${key.take(4)}••••${key.takeLast(4)}"
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "korect_asistent_vault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "korect_asistent_gemini_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128

        private const val KEY_API_CIPHERTEXT = "api_ciphertext"
        private const val KEY_API_MASKED = "api_masked"
        private const val KEY_BOT_API_CIPHERTEXT = "bot_api_ciphertext"
        private const val KEY_BOT_API_MASKED = "bot_api_masked"
        private const val KEY_FULL_BACKGROUND_MODE = "full_background_mode"
        private const val KEY_WATCH_NOTIFICATION = "watch_symbol_notification_enabled"
        private const val KEY_LAST_NICKNAME = "last_nickname"
        private const val KEY_DEFAULT_TARGET = "default_target_percent"
        private const val KEY_DEFAULT_SPEED = "default_speed"
        private const val KEY_DEFAULT_MODE = "default_mode"
        private const val KEY_CONTROL_MODE = "default_control_mode"
        private const val KEY_CV_OVERLAY = "show_cv_overlay"
        private const val KEY_HAPTIC = "haptic_enabled"
        private const val KEY_CORNER_POSITION_V2 = "overlay_corner_position_v2"
        private const val KEY_AUTO_START_OVERLAY = "overlay_auto_start_enabled"
        private const val KEY_CORNER_OPACITY = "overlay_corner_opacity"
        private const val KEY_AUTO_DISMISS_SEC = "overlay_auto_dismiss_sec"
        private const val KEY_STEALTH_BADGE = "overlay_stealth_badge"
        private const val KEY_DISABLE_POPUP_CARD = "overlay_disable_popup_card"
        private const val KEY_CLASSIC_SINGLE_QUERY = "classic_single_query_sharing"
        private const val KEY_AUTO_PUSH_CLASSIC = "auto_push_classic_to_overlay"
        private const val KEY_API_USAGE_DATE = "api_usage_date"
        private const val KEY_API_USAGE_TODAY = "api_usage_today"
        private const val KEY_API_SAVED_TODAY = "api_saved_today"
        private const val KEY_SCAN_HISTORY = "overlay_scan_history_v1"

        private val recentCallTimestamps = mutableListOf<Long>()
    }
}
