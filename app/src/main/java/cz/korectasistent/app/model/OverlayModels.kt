package cz.korectasistent.app.model

import android.view.Gravity
import java.util.Locale

enum class OptionShape(
    val symbol: String,
    val czechName: String,
    val colorHex: String,
    val index: Int
) {
    RED_TRIANGLE("▲", "Červená", "#E21B3C", 0),
    BLUE_DIAMOND("◆", "Modrá", "#1368CE", 1),
    YELLOW_CIRCLE("●", "Žlutá", "#D89E00", 2),
    GREEN_SQUARE("■", "Zelená", "#26890C", 3),
    UNKNOWN("✦", "Text / Jiné", "#4F46E5", -1);

    companion object {
        fun fromIndex(idx: Int?): OptionShape = when (idx) {
            0 -> RED_TRIANGLE
            1 -> BLUE_DIAMOND
            2 -> YELLOW_CIRCLE
            3 -> GREEN_SQUARE
            else -> UNKNOWN
        }

        fun fromText(text: String): OptionShape {
            val upper = text.uppercase(Locale.ROOT)
            return when {
                upper.contains("RED") || upper.contains("ČERVEN") || upper.contains("TRIANGLE") ||
                    upper.contains("TROJÚHEL") || text.contains("▲") || upper.contains("OPTION_A") ||
                    upper.contains("OPTION 1") -> RED_TRIANGLE

                upper.contains("BLUE") || upper.contains("MODR") || upper.contains("DIAMOND") ||
                    upper.contains("KOSOČT") || text.contains("◆") || text.contains("♦") ||
                    upper.contains("OPTION_B") || upper.contains("OPTION 2") -> BLUE_DIAMOND

                upper.contains("YELLOW") || upper.contains("ŽLUT") || upper.contains("CIRCLE") ||
                    upper.contains("KRUH") || upper.contains("KOLEČ") || text.contains("●") ||
                    upper.contains("OPTION_C") || upper.contains("OPTION 3") -> YELLOW_CIRCLE

                upper.contains("GREEN") || upper.contains("ZELEN") || upper.contains("SQUARE") ||
                    upper.contains("ČTVER") || text.contains("■") || text.contains("█") ||
                    upper.contains("OPTION_D") || upper.contains("OPTION 4") -> GREEN_SQUARE

                else -> UNKNOWN
            }
        }
    }
}

enum class CornerPosition(
    val titleCz: String,
    val gravity: Int
) {
    TOP_RIGHT("Vpravo nahoře", Gravity.TOP or Gravity.END),
    TOP_LEFT("Vlevo nahoře", Gravity.TOP or Gravity.START),
    BOTTOM_RIGHT("Vpravo dole", Gravity.BOTTOM or Gravity.END),
    BOTTOM_LEFT("Vlevo dole", Gravity.BOTTOM or Gravity.START);

    companion object {
        fun fromName(name: String?): CornerPosition =
            entries.firstOrNull { it.name == name } ?: TOP_RIGHT
    }
}

enum class AnswerOrigin(val badgeLabelCz: String) {
    GEMINI_API("Gemini AI"),
    SHARED_CLASSIC("Sdíleno (1 dotaz • 0 API)"),
    STORAGE_MEMORY("Z úložiště (0 API)")
}

data class OverlayAnswerResult(
    val optionShape: OptionShape = OptionShape.UNKNOWN,
    val correctIndices: List<Int> = emptyList(),
    val directAnswer: String,
    val explanation: String = "",
    val questionSummary: String = "",
    val modelUsed: String = "",
    val durationMs: Long = 0L,
    val origin: AnswerOrigin = AnswerOrigin.GEMINI_API,
    val timestamp: Long = System.currentTimeMillis()
)

data class ScanHistoryItem(
    val id: String,
    val optionShape: OptionShape,
    val directAnswer: String,
    val explanation: String,
    val questionSummary: String,
    val timestamp: Long,
    val modelUsed: String,
    val durationMs: Long,
    val origin: AnswerOrigin = AnswerOrigin.GEMINI_API
)

data class ApiUsageStats(
    val usedToday: Int = 0,
    val savedBySharingToday: Int = 0,
    val usedThisMinute: Int = 0,
    val dateKey: String = ""
)
