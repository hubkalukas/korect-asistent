package cz.korectasistent.app

import cz.korectasistent.app.model.OptionShape
import cz.korectasistent.app.model.OverlayAnswerResult
import cz.korectasistent.app.service.WatchNotifier
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchNotifierTest {

    @Test
    fun formatSingleShapeReturnsSymbolAndCzechColor() {
        val cases = listOf(
            OptionShape.RED_TRIANGLE to ("▲ Červená" to "▲"),
            OptionShape.BLUE_DIAMOND to ("◆ Modrá" to "◆"),
            OptionShape.YELLOW_CIRCLE to ("● Žlutá" to "●"),
            OptionShape.GREEN_SQUARE to ("■ Zelená" to "■")
        )
        for ((shape, expected) in cases) {
            val result = WatchNotifier.formatForWatch(
                OverlayAnswerResult(
                    optionShape = shape,
                    correctIndices = listOf(shape.index),
                    directAnswer = "Nějaká odpověď"
                )
            )
            assertEquals(expected, result)
        }
    }

    @Test
    fun formatMultiSelectReturnsAllSymbolsAndColors() {
        val result = WatchNotifier.formatForWatch(
            OverlayAnswerResult(
                optionShape = OptionShape.RED_TRIANGLE,
                correctIndices = listOf(0, 3),
                directAnswer = "Více odpovědí"
            )
        )
        assertEquals("▲ Červená + ■ Zelená" to "▲  ■", result)
    }

    @Test
    fun formatUnknownShapeFallsBackToShortAnswer() {
        val result = WatchNotifier.formatForWatch(
            OverlayAnswerResult(
                optionShape = OptionShape.UNKNOWN,
                correctIndices = emptyList(),
                directAnswer = "Praha"
            )
        )
        assertEquals("✦ Odpověď" to "Praha", result)
    }
}
