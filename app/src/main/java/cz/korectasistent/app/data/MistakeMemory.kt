package cz.korectasistent.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class LearnedQuestionMemory(
    val questionKey: String,
    val verifiedCorrectTexts: Set<String> = emptySet(),
    val eliminatedWrongTexts: Set<String> = emptySet(),
    val verifiedTypedAnswer: String? = null,
    val eliminatedTypedAnswers: Set<String> = emptySet(),
    val timesSeen: Int = 1
)

data class MemoryStats(
    val totalQuestionsTracked: Int = 0,
    val verifiedCorrectCount: Int = 0,
    val eliminatedMistakesCount: Int = 0
)

/**
 * Paměť pro učení se z chyb a ověřených odpovědí (perzistentní napříč koly i relacemi):
 * - Když AI na otázku odpoví ŠPATNĚ (nešlo o záměrnou chybu v koncovce), zapamatuje si
 *   chybnou odpověď a při příštím výskytu stejné otázky ji NATVRDO vyloučí (a předá Gemini jako varování).
 * - Když AI odpoví SPRÁVNĚ, uloží si ověřenou správnou odpověď a příště ji zvolí okamžitě se 100% jistotou!
 */
class MistakeMemory(context: Context? = null) {

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val store = LinkedHashMap<String, LearnedQuestionMemory>()

    init {
        loadFromPrefs()
    }

    fun lookup(questionText: String, optionTexts: List<String>): LearnedQuestionMemory? {
        val key = buildKey(questionText, optionTexts)
        return store[key]
    }

    /**
     * Zaznamená skutečný výsledek odpovědi z Kahootu.
     * Pokud šlo o záměrnou chybu v koncovce (wasIntentionalMiss=true), NEULOŽÍ ji jako novou nechtěnou chybu AI,
     * ale jako potvrzenou špatnou možnost (což jen zpřesní budoucí správné volby!).
     */
    fun recordResult(
        questionText: String,
        optionTexts: List<String>,
        chosenOptionTexts: List<String>,
        chosenTypedAnswer: String?,
        wasCorrect: Boolean
    ) {
        val key = buildKey(questionText, optionTexts)
        if (key.isBlank()) return

        val existing = store[key] ?: LearnedQuestionMemory(questionKey = key, timesSeen = 0)
        val normChosen = chosenOptionTexts.map { normalizeText(it) }.filter { it.isNotBlank() }.toSet()
        val normTyped = chosenTypedAnswer?.let { normalizeText(it) }?.takeIf { it.isNotBlank() }

        val updated = if (wasCorrect) {
            existing.copy(
                verifiedCorrectTexts = existing.verifiedCorrectTexts + normChosen,
                eliminatedWrongTexts = existing.eliminatedWrongTexts - normChosen,
                verifiedTypedAnswer = normTyped ?: existing.verifiedTypedAnswer,
                timesSeen = existing.timesSeen + 1
            )
        } else {
            existing.copy(
                eliminatedWrongTexts = existing.eliminatedWrongTexts + normChosen,
                verifiedCorrectTexts = existing.verifiedCorrectTexts - normChosen,
                eliminatedTypedAnswers = if (normTyped != null) {
                    existing.eliminatedTypedAnswers + normTyped
                } else {
                    existing.eliminatedTypedAnswers
                },
                timesSeen = existing.timesSeen + 1
            )
        }

        store[key] = updated
        trimIfOversized()
        saveToPrefs()
    }

    /**
     * Pokud už známe 100% ověřenou správnou odpověď pro aktuální otázku, vrátí její aktuální indexy
     * (funguje i když Kahoot v dalším kole zamíchá pořadí 4 tlačítek!).
     */
    fun findVerifiedCorrectIndices(questionText: String, currentOptions: List<String>): List<Int> {
        val mem = lookup(questionText, currentOptions) ?: return emptyList()
        if (mem.verifiedCorrectTexts.isEmpty()) return emptyList()
        val matches = mutableListOf<Int>()
        currentOptions.forEachIndexed { idx, txt ->
            if (normalizeText(txt) in mem.verifiedCorrectTexts) {
                matches.add(idx)
            }
        }
        return matches
    }

    /**
     * Vrátí indexy možností, o kterých z minulých chyb prokazatelně víme, že jsou ŠPATNĚ.
     */
    fun findEliminatedWrongIndices(questionText: String, currentOptions: List<String>): Set<Int> {
        val mem = lookup(questionText, currentOptions) ?: return emptySet()
        if (mem.eliminatedWrongTexts.isEmpty()) return emptySet()
        val blocked = mutableSetOf<Int>()
        currentOptions.forEachIndexed { idx, txt ->
            if (normalizeText(txt) in mem.eliminatedWrongTexts) {
                blocked.add(idx)
            }
        }
        return blocked
    }

    fun getEliminatedWrongLabels(questionText: String, currentOptions: List<String>): List<String> {
        val mem = lookup(questionText, currentOptions) ?: return emptyList()
        if (mem.eliminatedWrongTexts.isEmpty()) return emptyList()
        val matchedLabels = currentOptions.filter { normalizeText(it) in mem.eliminatedWrongTexts }
        return matchedLabels.ifEmpty { mem.eliminatedWrongTexts.toList() }
    }

    fun stats(): MemoryStats {
        var verified = 0
        var eliminated = 0
        store.values.forEach { m ->
            if (m.verifiedCorrectTexts.isNotEmpty() || m.verifiedTypedAnswer != null) verified++
            eliminated += m.eliminatedWrongTexts.size + m.eliminatedTypedAnswers.size
        }
        return MemoryStats(
            totalQuestionsTracked = store.size,
            verifiedCorrectCount = verified,
            eliminatedMistakesCount = eliminated
        )
    }

    fun clearAll() {
        store.clear()
        prefs?.edit()?.remove(KEY_MEMORY_JSON)?.apply()
    }

    private fun trimIfOversized() {
        while (store.size > MAX_ENTRIES) {
            val oldestKey = store.keys.firstOrNull() ?: break
            store.remove(oldestKey)
        }
    }

    private fun saveToPrefs() {
        val p = prefs ?: return
        runCatching {
            val arr = JSONArray()
            store.values.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("k", item.questionKey)
                        .put("vc", JSONArray(item.verifiedCorrectTexts.toList()))
                        .put("ew", JSONArray(item.eliminatedWrongTexts.toList()))
                        .put("vt", item.verifiedTypedAnswer ?: JSONObject.NULL)
                        .put("et", JSONArray(item.eliminatedTypedAnswers.toList()))
                        .put("n", item.timesSeen)
                )
            }
            p.edit().putString(KEY_MEMORY_JSON, arr.toString()).apply()
        }
    }

    private fun loadFromPrefs() {
        val raw = prefs?.getString(KEY_MEMORY_JSON, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("k", "").takeIf { it.isNotBlank() } ?: continue
                val vc = jsonArrayToSet(obj.optJSONArray("vc"))
                val ew = jsonArrayToSet(obj.optJSONArray("ew"))
                val vt = obj.optString("vt", "").takeIf { it.isNotBlank() && it != "null" }
                val et = jsonArrayToSet(obj.optJSONArray("et"))
                val n = obj.optInt("n", 1)
                store[key] = LearnedQuestionMemory(key, vc, ew, vt, et, n)
            }
        }
    }

    private fun jsonArrayToSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "")
            if (v.isNotBlank()) out.add(v)
        }
        return out
    }

    companion object {
        private const val PREFS_NAME = "korect_asistent_mistake_memory"
        private const val KEY_MEMORY_JSON = "memory_v1"
        private const val MAX_ENTRIES = 400

        /**
         * Klíč otázky nezávislý na pořadí zamíchaných odpovědí (takže funguje i když Kahoot
         * v příštím kole Robot Runu přehodí barvy tlačítek!).
         */
        fun buildKey(questionText: String, optionTexts: List<String>): String {
            val normQ = normalizeText(questionText)
            val normOpts = optionTexts.map { normalizeText(it) }.filter { it.isNotBlank() }.sorted()
            if (normQ.isBlank() && normOpts.isEmpty()) return ""
            return "$normQ||${normOpts.joinToString("|")}"
        }

        fun normalizeText(raw: String): String {
            return raw.trim()
                .lowercase(Locale.ROOT)
                .replace(Regex("""\s+"""), " ")
        }
    }
}
