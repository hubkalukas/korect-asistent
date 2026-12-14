package cz.korectasistent.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.MinigameControlMode
import cz.korectasistent.app.model.ResponseSpeed
import java.security.KeyStore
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

    fun saveApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            clearApiKey()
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
            .putString(KEY_API_CIPHERTEXT, encoded)
            .putString(KEY_API_MASKED, masked)
            .apply()
    }

    fun getApiKey(): String? {
        val encoded = prefs.getString(KEY_API_CIPHERTEXT, null) ?: return null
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

    fun getMaskedApiKey(): String = prefs.getString(KEY_API_MASKED, "") ?: ""

    fun clearApiKey() {
        prefs.edit()
            .remove(KEY_API_CIPHERTEXT)
            .remove(KEY_API_MASKED)
            .apply()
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
        private const val KEY_LAST_NICKNAME = "last_nickname"
        private const val KEY_DEFAULT_TARGET = "default_target_percent"
        private const val KEY_DEFAULT_SPEED = "default_speed"
        private const val KEY_DEFAULT_MODE = "default_mode"
        private const val KEY_CONTROL_MODE = "default_control_mode"
        private const val KEY_CV_OVERLAY = "show_cv_overlay"
        private const val KEY_HAPTIC = "haptic_enabled"
    }
}
