package cz.korectasistent.app.data

import android.graphics.Bitmap
import android.util.Base64
import cz.korectasistent.app.model.AnswerOrigin
import cz.korectasistent.app.model.KahootDomSnapshot
import cz.korectasistent.app.model.KahootGameMode
import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.model.QuestionType
import cz.korectasistent.app.model.QuizAiDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class GeminiModelSpec(
    val id: String,
    val displayName: String,
    val tierNote: String
)

/**
 * Přesný a rychlý Google Gemini API klient s automatickým 4-modelovým failover poolem:
 * gemini-3.6-flash (primární vysoká přesnost) -> gemini-3.8-flash -> gemini-3.5-flash-lite -> gemini-3.1-flash-lite.
 */
class GeminiQuizClient {

    suspend fun solveQuestion(
        apiKey: String,
        snapshot: KahootDomSnapshot,
        screenshot: Bitmap?,
        eliminatedWrongLabels: List<String> = emptyList()
    ): Result<QuizAiDecision> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Chybí Gemini API klíč. Zadej jej v Nastavení."))
        }

        val prompt = buildQuizPrompt(snapshot, eliminatedWrongLabels)
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            if (screenshot != null) {
                val base64Jpeg = encodeBitmapJpeg(screenshot)
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", base64Jpeg)
                    )
                )
            }
        }

        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("maxOutputTokens", 768)
                    .put("responseMimeType", "application/json")
            )

        var lastError = "Neznámá chyba Gemini API"
        for (model in CANDIDATE_MODELS) {
            val startMs = System.currentTimeMillis()
            try {
                val rawJson = callModel(model.id, apiKey, payload.toString())
                val elapsed = System.currentTimeMillis() - startMs
                val parsed = parseQuizDecision(
                    rawText = rawJson,
                    optionCount = snapshot.options.size,
                    questionType = snapshot.questionType,
                    modelUsed = model.displayName,
                    latencyMs = elapsed
                )
                return@withContext Result.success(parsed)
            } catch (e: Exception) {
                lastError = "${model.id}: ${e.message ?: e.javaClass.simpleName}"
            }
        }

        Result.failure(RuntimeException("Všechny modely selhaly ($lastError)"))
    }

    /**
     * Analýza libovolné obrazovky pro plovoucí Rohový Overlay (sloučeno z cerect asstent 2):
     * rozpozná Kahoot barevné tvary (▲ červená, ◆ modrá, ● žlutá, ■ zelená) i obecné textové otázky.
     */
    suspend fun analyzeScreenForOverlay(
        apiKey: String,
        screenshot: Bitmap
    ): Result<OverlayAnswerResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Chybí Gemini API klíč. Ulož jej v Nastavení."))
        }

        val prompt = """
            Jsi přesný a rychlý kvízový AI asistent pro čtení obrazovky (Kahoot, Quizizz, testy, textové otázky v češtině, němčině, angličtině, slovenštině).
            Pečlivě přečti otázku i všechny viditelné barevné dlaždice ze snímku obrazovky. Pozor na zápory (NENÍ / NOT / NICHT / KEIN) a význam slov v cizích jazycích!
            Vrať VÝHRADNĚ platný JSON objekt bez markdownu:
            {
              "reasoning": "krátké ověření otázky a možností česky",
              "optionShape": "RED_TRIANGLE|BLUE_DIAMOND|YELLOW_CIRCLE|GREEN_SQUARE|UNKNOWN",
              "directAnswer": "přesný text správné odpovědi",
              "explanation": "stručné české vysvětlení (max 1 věta)",
              "questionSummary": "krátký přepis otázky z obrazovky"
            }
            Mapování barev Kahoot:
            - RED_TRIANGLE = červená ▲ (vlevo nahoře)
            - BLUE_DIAMOND = modrá ◆ (vpravo nahoře)
            - YELLOW_CIRCLE = žlutá ● (vlevo dole)
            - GREEN_SQUARE = zelená ■ (vpravo dole)
            - UNKNOWN = pokud na obrazovce nejsou barevné kvízové volby (např. otevřená otázka / text).
        """.trimIndent()

        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", encodeBitmapJpeg(screenshot, maxDim = 960, quality = 78))
                )
            )

        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("maxOutputTokens", 512)
                    .put("responseMimeType", "application/json")
            )

        var lastError = "Neznámá chyba Gemini API"
        for (model in CANDIDATE_MODELS) {
            val startMs = System.currentTimeMillis()
            try {
                val rawJson = callModel(model.id, apiKey, payload.toString(), timeoutMs = 8000)
                val elapsed = System.currentTimeMillis() - startMs
                val obj = JSONObject(stripCodeFences(rawJson))
                val shapeRaw = obj.optString("optionShape", "UNKNOWN")
                val shape = runCatching { OptionShape.valueOf(shapeRaw.uppercase()) }
                    .getOrElse { OptionShape.fromText(shapeRaw) }
                val direct = obj.optString("directAnswer", "").trim()
                    .ifBlank { if (shape != OptionShape.UNKNOWN) "${shape.symbol} ${shape.czechName}" else "Bez textu" }
                val explanation = obj.optString("explanation", "").trim()
                val summary = obj.optString("questionSummary", "").trim()
                return@withContext Result.success(
                    OverlayAnswerResult(
                        optionShape = shape,
                        correctIndices = if (shape.index >= 0) listOf(shape.index) else emptyList(),
                        directAnswer = direct,
                        explanation = explanation,
                        questionSummary = summary,
                        modelUsed = model.displayName,
                        durationMs = elapsed,
                        origin = AnswerOrigin.GEMINI_API
                    )
                )
            } catch (e: Exception) {
                lastError = "${model.id}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        Result.failure(RuntimeException("Analýza selhala ($lastError)"))
    }

    suspend fun classifyMinigameScreen(
        apiKey: String,
        screenshot: Bitmap
    ): Result<KahootGameMode> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalStateException("Chybí API klíč"))

        val prompt = """
            Podívej se na obrazovku Kahoot minihry a urči herní mód.
            Vrať VÝHRADNĚ JSON objekt: {"mode": "ROBOT_RUN_SAFE_ZONE|TREASURE_TROVE|TALLEST_TOWER|SUBMARINE_SQUAD|COLOR_KINGDOMS|CLASSIC_ASSIGNMENT"}.
            - ROBOT_RUN_SAFE_ZONE: aréna se zeleným bezpečným polem / lasery / robotem / únikem před usmažením
            - TREASURE_TROVE: padající poklady / truhly / odpadky
            - TALLEST_TOWER: stavění věže z padajících kostek
            - SUBMARINE_SQUAD: ponorka / držení tlačítka boost
            - COLOR_KINGDOMS: obsazování barevných polí / království / pyramida / chill art
            - CLASSIC_ASSIGNMENT: standardní kvízová otázka nebo scoreboard
        """.trimIndent()

        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", encodeBitmapJpeg(screenshot, maxDim = 512, quality = 65))
                )
            )

        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("maxOutputTokens", 128)
                    .put("responseMimeType", "application/json")
            )

        for (model in CANDIDATE_MODELS.take(2)) {
            try {
                val raw = callModel(model.id, apiKey, payload.toString(), timeoutMs = 4500)
                val obj = JSONObject(stripCodeFences(raw))
                val modeStr = obj.optString("mode", "ROBOT_RUN_SAFE_ZONE").uppercase()
                val mode = runCatching { KahootGameMode.valueOf(modeStr) }
                    .getOrDefault(KahootGameMode.ROBOT_RUN_SAFE_ZONE)
                return@withContext Result.success(mode)
            } catch (_: Exception) {
                // try next model
            }
        }
        Result.failure(RuntimeException("Nepodařilo se klasifikovat minihru"))
    }

    suspend fun testApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Zadej API klíč."))
        }
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Odpověz jedním slovem: OK"))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 16).put("temperature", 0.0)
            )

        var lastError = ""
        for (model in CANDIDATE_MODELS) {
            val start = System.currentTimeMillis()
            try {
                callModel(model.id, apiKey.trim(), payload.toString(), timeoutMs = 6000)
                val ms = System.currentTimeMillis() - start
                return@withContext Result.success("Klíč funguje • ${model.displayName} (${ms} ms)")
            } catch (e: Exception) {
                lastError = "${model.id}: ${e.message}"
            }
        }
        Result.failure(RuntimeException("Test selhal: $lastError"))
    }

    private fun buildQuizPrompt(
        snapshot: KahootDomSnapshot,
        eliminatedWrongLabels: List<String> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Jsi nejpřesnější vícejazyčný (čeština, němčina, angličtina, slovenština) kvízový AI řešitel.")
        sb.appendLine("DŮLEŽITÉ: Pokud je přiložen snímek obrazovky, přečti otázku i VŠECHNY barevné možnosti (červený ▲ [0], modrý ◆ [1], žlutý ● [2], zelený ■ [3]) primárně ze snímku obrazovky a porovnej je s textem níže.")
        sb.appendLine("Pozor na zápory (NENÍ / NEPATŘÍ / NOT / NICHT / KEIN) a u cizích jazyků si otázku i každou ze 4 možností pečlivě přelož a ověř, než zvolíš index!")
        if (eliminatedWrongLabels.isNotEmpty()) {
            sb.appendLine("KRITICKÉ UČENÍ Z PŘEDCHOZÍ CHYBY: Z minulého kola PROKAZATELNĚ VÍME, že tyto odpovědi jsou ŠPATNĚ — NIKDY je nevybírej jako správné: ${eliminatedWrongLabels.joinToString(", ")}")
        }
        sb.appendLine("Typ otázky: ${snapshot.questionType.name}")
        if (snapshot.questionText.isNotBlank()) {
            sb.appendLine("Text otázky z DOMu: ${snapshot.questionText}")
        }
        if (snapshot.options.isNotEmpty()) {
            sb.appendLine("Možnosti z DOMu (indexované od 0: [0]=červená ▲, [1]=modrá ◆, [2]=žlutá ●, [3]=zelená ■):")
            snapshot.options.forEach { opt ->
                val textLabel = opt.text.ifBlank { "(bez textu – přečti z obrázku)" }
                sb.appendLine("  [${opt.index}] (${opt.shape}): $textLabel")
            }
        }
        if (snapshot.pageTextSnippet.isNotBlank()) {
            sb.appendLine("Kontext obrazovky: ${snapshot.pageTextSnippet.take(200)}")
        }
        sb.appendLine()
        sb.appendLine("Vrať VÝHRADNĚ platný JSON objekt bez markdownu. NEJPRVE vyplň pole 'reasoning' (krátce přelož otázku a vyhodnoť všechny 4 možnosti), a TEPRVE POTOM vyber 'correctIndices':")
        sb.appendLine("""{"reasoning": "krátké ověření otázky a všech možností česky", "correctIndices": [0], "wrongIndices": [1, 2, 3], "typedAnswer": "text pokud je TYPE_ANSWER jinak null", "typedWrongAnswer": "uvěřitelná chybná textová odpověď nebo null", "confidence": 0.99, "explanation": "stručné české vysvětlení správné volby (max 1 věta)"}""")
        sb.appendLine("Pravidla:")
        sb.appendLine("- Pro QUIZ / TRUE_FALSE dej do correctIndices přesně 1 nejpřesnější správný index (0..3) a do wrongIndices všechny zbývající chybné indexy.")
        sb.appendLine("- Pro MULTI_SELECT dej do correctIndices všechny správné indexy a do wrongIndices chybné indexy.")
        sb.appendLine("- Index [0]=červená vlevo nahoře, [1]=modrá vpravo nahoře, [2]=žlutá vlevo dole, [3]=zelená vpravo dole.")
        return sb.toString()
    }

    private fun callModel(
        modelId: String,
        apiKey: String,
        bodyJson: String,
        timeoutMs: Int = 7000
    ): String {
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            conn.outputStream.use { os ->
                os.write(bodyJson.toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                val errMsg = runCatching {
                    JSONObject(responseBody).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException("HTTP $code ${errMsg.take(120)}".trim())
            }

            val root = JSONObject(responseBody)
            val candidates = root.optJSONArray("candidates")
                ?: throw IllegalStateException("Chybí candidates v odpovědi")
            val first = candidates.optJSONObject(0)
                ?: throw IllegalStateException("Prázdná odpověď modelu")
            val content = first.optJSONObject("content")
                ?: throw IllegalStateException("Chybí content")
            val parts = content.optJSONArray("parts")
                ?: throw IllegalStateException("Chybí parts")
            val text = parts.optJSONObject(0)?.optString("text")
                ?: throw IllegalStateException("Chybí text odpovědi")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseQuizDecision(
        rawText: String,
        optionCount: Int,
        questionType: QuestionType,
        modelUsed: String,
        latencyMs: Long
    ): QuizAiDecision {
        val cleaned = stripCodeFences(rawText)
        val obj = JSONObject(cleaned)

        val maxIdx = (optionCount - 1).coerceAtLeast(3)
        val correctList = mutableListOf<Int>()
        val wrongList = mutableListOf<Int>()

        obj.optJSONArray("correctIndices")?.let { arr ->
            for (i in 0 until arr.length()) {
                val idx = arr.optInt(i, -1)
                if (idx in 0..maxIdx && idx !in correctList) {
                    correctList.add(idx)
                }
            }
        }
        obj.optJSONArray("wrongIndices")?.let { arr ->
            for (i in 0 until arr.length()) {
                val idx = arr.optInt(i, -1)
                if (idx in 0..maxIdx && idx !in correctList && idx !in wrongList) {
                    wrongList.add(idx)
                }
            }
        }

        if (correctList.isEmpty() && questionType != QuestionType.TYPE_ANSWER) {
            correctList.add(0)
        }
        if (optionCount > 1) {
            for (idx in 0 until optionCount) {
                if (idx !in correctList && idx !in wrongList) {
                    wrongList.add(idx)
                }
            }
        }

        val typedAnswer = obj.optString("typedAnswer", "").takeIf { it.isNotBlank() && it != "null" }
        val typedWrong = obj.optString("typedWrongAnswer", "").takeIf { it.isNotBlank() && it != "null" }
        val confidence = obj.optDouble("confidence", 0.9).coerceIn(0.0, 1.0)
        val explanation = obj.optString("explanation", "").trim()

        return QuizAiDecision(
            correctIndices = correctList,
            wrongIndices = wrongList,
            typedAnswer = typedAnswer,
            typedWrongAnswer = typedWrong,
            confidence = confidence,
            explanation = explanation,
            modelUsed = modelUsed,
            latencyMs = latencyMs
        )
    }

    private fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }

    private fun encodeBitmapJpeg(bitmap: Bitmap, maxDim: Int = 960, quality: Int = 78): String {
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val ratio = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        val CANDIDATE_MODELS = listOf(
            GeminiModelSpec("gemini-3.6-flash", "Gemini 3.6 Flash", "Primární • vysoká přesnost"),
            GeminiModelSpec("gemini-3.8-flash", "Gemini 3.8 Flash", "Záloha • nejvyšší přesnost"),
            GeminiModelSpec("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite", "Rychlá Lite záloha"),
            GeminiModelSpec("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite", "Záložní Lite")
        )
    }
}
