package cz.korectasistent.app.data

import android.content.Context
import android.graphics.Bitmap
import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * Perzistentní vizuální úložiště pro Rohový Overlay (zejména pro Robot Run):
 * - Počítá rychlý 64-bitový diferenční hash (dHash) pro celou obrazovku (otázka + 4 dlaždice)
 *   i pro horní pás otázky.
 * - Když se v Robot Runu opakuje stejná obrazovka, vrátí uloženou odpověď okamžitě s 0 API dotazy!
 */
class VisualAnswerCache(context: Context? = null) {

    private data class CachedEntry(
        val fullHash: Long,
        val questionBandHash: Long,
        val optionShape: OptionShape,
        val directAnswer: String,
        val explanation: String,
        val questionSummary: String,
        val savedAt: Long
    )

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val entries = mutableListOf<CachedEntry>()

    init {
        loadFromPrefs()
    }

    @Synchronized
    fun findMatch(bitmap: Bitmap): OverlayAnswerResult? {
        if (entries.isEmpty()) return null
        val fullHash = computeDHash(bitmap, cropTopRatio = 0.08f, cropBottomRatio = 0.92f)
        val bandHash = computeDHash(bitmap, cropTopRatio = 0.14f, cropBottomRatio = 0.60f)

        // 1. Přesná shoda celé obrazovky (otázka + stejné rozmístění barevných tlačítek) -> vrátíme i přesný symbol barvy!
        var bestFull: CachedEntry? = null
        var bestFullDist = Int.MAX_VALUE
        for (e in entries) {
            val dist = hammingDistance(fullHash, e.fullHash)
            if (dist <= MAX_FULL_HAMMING && dist < bestFullDist) {
                bestFullDist = dist
                bestFull = e
            }
        }
        if (bestFull != null) {
            return OverlayAnswerResult(
                optionShape = bestFull.optionShape,
                correctIndices = if (bestFull.optionShape.index >= 0) listOf(bestFull.optionShape.index) else emptyList(),
                directAnswer = bestFull.directAnswer,
                explanation = bestFull.explanation.ifBlank { "Okamžitě nalezeno v lokálním úložišti." },
                questionSummary = bestFull.questionSummary,
                modelUsed = "Úložiště (přesná shoda)",
                durationMs = 4L,
                origin = AnswerOrigin.STORAGE_MEMORY
            )
        }

        // 2. Shoda pásu otázky (v Robot Runu mohly být přeházené barvy dlaždic!) -> vrátíme ověřený text odpovědi bez chybné barvy
        var bestBand: CachedEntry? = null
        var bestBandDist = Int.MAX_VALUE
        for (e in entries) {
            val dist = hammingDistance(bandHash, e.questionBandHash)
            if (dist <= MAX_BAND_HAMMING && dist < bestBandDist) {
                bestBandDist = dist
                bestBand = e
            }
        }
        if (bestBand != null && bestBand.directAnswer.isNotBlank()) {
            return OverlayAnswerResult(
                optionShape = OptionShape.UNKNOWN,
                correctIndices = emptyList(),
                directAnswer = bestBand.directAnswer,
                explanation = "Stejná otázka z úložiště (barvy tlačítek se mohou lišit — vyber text výše).",
                questionSummary = bestBand.questionSummary,
                modelUsed = "Úložiště (text odpovědi)",
                durationMs = 4L,
                origin = AnswerOrigin.STORAGE_MEMORY
            )
        }
        return null
    }

    @Synchronized
    fun store(bitmap: Bitmap, result: OverlayAnswerResult) {
        if (result.directAnswer.isBlank() && result.optionShape == OptionShape.UNKNOWN) return
        val fullHash = computeDHash(bitmap, cropTopRatio = 0.08f, cropBottomRatio = 0.92f)
        val bandHash = computeDHash(bitmap, cropTopRatio = 0.14f, cropBottomRatio = 0.60f)

        entries.removeAll { hammingDistance(it.fullHash, fullHash) <= 3 }
        entries.add(
            0,
            CachedEntry(
                fullHash = fullHash,
                questionBandHash = bandHash,
                optionShape = result.optionShape,
                directAnswer = result.directAnswer,
                explanation = result.explanation,
                questionSummary = result.questionSummary,
                savedAt = System.currentTimeMillis()
            )
        )
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(entries.lastIndex)
        }
        saveToPrefs()
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clearAll() {
        entries.clear()
        prefs?.edit()?.remove(KEY_CACHE_JSON)?.apply()
    }

    private fun saveToPrefs() {
        val p = prefs ?: return
        runCatching {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("fh", e.fullHash)
                        .put("bh", e.questionBandHash)
                        .put("sh", e.optionShape.name)
                        .put("da", e.directAnswer)
                        .put("ex", e.explanation)
                        .put("qs", e.questionSummary)
                        .put("ts", e.savedAt)
                )
            }
            p.edit().putString(KEY_CACHE_JSON, arr.toString()).apply()
        }
    }

    private fun loadFromPrefs() {
        val raw = prefs?.getString(KEY_CACHE_JSON, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sh = runCatching { OptionShape.valueOf(o.optString("sh", "UNKNOWN")) }
                    .getOrDefault(OptionShape.UNKNOWN)
                entries.add(
                    CachedEntry(
                        fullHash = o.optLong("fh", 0L),
                        questionBandHash = o.optLong("bh", 0L),
                        optionShape = sh,
                        directAnswer = o.optString("da", ""),
                        explanation = o.optString("ex", ""),
                        questionSummary = o.optString("qs", ""),
                        savedAt = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "korect_asistent_visual_cache"
        private const val KEY_CACHE_JSON = "visual_cache_v1"
        private const val MAX_ENTRIES = 160
        private const val MAX_FULL_HAMMING = 6
        private const val MAX_BAND_HAMMING = 4

        /**
         * 64-bitový diferenční hash (9x8 šedotónová mřížka): odolný vůči jasu, kompresi i drobnému šumu.
         */
        fun computeDHash(bitmap: Bitmap, cropTopRatio: Float, cropBottomRatio: Float): Long {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val y0 = (h * cropTopRatio).toInt().coerceIn(0, h - 1)
            val y1 = (h * cropBottomRatio).toInt().coerceIn(y0 + 1, h)
            val cropH = (y1 - y0).coerceAtLeast(1)

            val cols = 9
            val rows = 8
            val lum = IntArray(cols * rows)
            for (r in 0 until rows) {
                val py = (y0 + ((r + 0.5f) / rows) * cropH).toInt().coerceIn(0, h - 1)
                for (c in 0 until cols) {
                    val px = (((c + 0.5f) / cols) * w).toInt().coerceIn(0, w - 1)
                    val pxColor = bitmap.getPixel(px, py)
                    val rr = (pxColor shr 16) and 0xFF
                    val gg = (pxColor shr 8) and 0xFF
                    val bb = pxColor and 0xFF
                    lum[r * cols + c] = (rr * 299 + gg * 587 + bb * 114) / 1000
                }
            }

            var hash = 0L
            var bit = 0
            for (r in 0 until rows) {
                for (c in 0 until 8) {
                    if (lum[r * cols + c] > lum[r * cols + c + 1]) {
                        hash = hash or (1L shl bit)
                    }
                    bit++
                }
            }
            return hash
        }

        fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
    }
}
