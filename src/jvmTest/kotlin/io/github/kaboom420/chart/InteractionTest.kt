package io.github.kaboom420.chart

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Rule
import java.io.File
import kotlin.math.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class InteractionTest {
    @get:Rule val ui = createComposeRule()
    private val source = PriceHistory(List(100) {
        Candle(it * 60_000L, 100.0, 100.5, 99.5, 100.0, 1.0)
    })
    private val style = ChartOptions(
        priceRange = 80.0..120.0, volume = false, priceWidth = 0.dp, timeHeight = 0.dp,
        showOhlc = false, gridY = false, gridX = false,
    )
    private val state = ChartState(initialBars = 100.0).apply { show(0.0, 100.0) }
    private val chart get() = ui.onNodeWithTag("test-chart")

    @Test fun reselectMeasureInsideDeleteAndUndoFromTheChart() {
        state.tool = Tool.MEASURE
        ui.setContent { MarketChart(source, Modifier.fillMaxSize().testTag("test-chart"), state, style) }
        chart.performTouchInput { swipe(Offset(130f, 150f), Offset(495f, 410f), 150) }
        ui.runOnIdle { assertEquals("Measure", state.selectionName) }
        chart.performMouseInput { click(Offset(70f, 510f)) }
        ui.runOnIdle { assertNull(state.selectionName) }
        chart.performMouseInput { click(Offset(369f, 224f)) }
        ui.runOnIdle { assertEquals(0, state.selectedDrawing) }
        chart.performKeyInput { pressKey(Key.Delete) }
        ui.runOnIdle { assertTrue(state.drawings.isEmpty()); assertNull(state.selectionName) }
        chart.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        ui.runOnIdle { assertEquals(Tool.MEASURE, state.drawings.single().tool) }
        chart.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }
        ui.runOnIdle { assertTrue(state.drawings.isEmpty()) }
    }

    @Test fun toolbarDeleteUndoAndRedoWorkWithTouchOnly() {
        val controls = ChartControls(library = null, options = style)
        state.tool = Tool.RECTANGLE
        ui.setContent { MarketChart(source, Modifier.fillMaxSize().testTag("test-chart"), state, controls = controls) }
        chart.performTouchInput { swipe(Offset(175f, 240f), Offset(493f, 410f), 140) }
        ui.onNodeWithText("Delete Rectangle").assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(state.drawings.isEmpty()) }
        ui.onNodeWithText("Undo").performClick()
        ui.runOnIdle { assertEquals(Tool.RECTANGLE, state.drawings.single().tool) }
        ui.onNodeWithText("Redo").performClick()
        ui.runOnIdle { assertTrue(state.drawings.isEmpty()) }
    }

    @Test fun profitAndLossColorOnlyTheFilledDistanceAndRespectTheReplayBoundary() {
        val trades = listOf(
            Trade("a", Side.LONG, Fill(2, 100.0), Fill(19, 110.0), stop = 85.0, target = 115.0),
            Trade("b", Side.SHORT, Fill(22, 100.0), Fill(39, 90.0), stop = 115.0, target = 85.0),
            Trade("c", Side.SHORT, Fill(42, 100.0), Fill(59, 110.0), stop = 115.0, target = 85.0),
            Trade("d", Side.LONG, Fill(62, 100.0), Fill(79, 90.0), stop = 85.0, target = 115.0),
            Trade("e", Side.LONG, Fill(82, 100.0, 5.0), Fill(99, 106.0, 5.0), stop = 85.0, target = 115.0)
        )
        var shown by mutableIntStateOf(99)
        ui.setContent { MarketChart(source, Modifier.fillMaxSize().testTag("test-chart"), state, style,
            trades = trades, revealed = shown) }
        val before = chart.captureToImage().toPixelMap()
        fun sample(p: androidx.compose.ui.graphics.PixelMap, x: Int, price: Int) =
            p[(p.width * x / 100), (p.height * (120 - price) / 40)]
        assertTrue(sample(before, 90, 103).red < 0.3f)
        ui.runOnIdle { shown = 100 }
        val p = chart.captureToImage().toPixelMap()
        assertTrue(sample(p, 10, 106).green > 0.55f)
        assertTrue(sample(p, 30, 94).green > 0.55f)
        assertTrue(sample(p, 50, 106).red > 0.65f)
        assertTrue(sample(p, 70, 94).red > 0.65f)
        // The last position closed above entry but fees outweighed that gain.
        assertTrue(sample(p, 90, 103).red > 0.65f)
        for (x in listOf(10, 30, 50, 70, 90)) {
            assertTrue(sample(p, x, 113).green < 0.3f)
            assertTrue(sample(p, x, 87).red < 0.3f)
        }
    }

    @Test fun closedAndOpenOverlaysWithLiveLookingCandles() {
        var last = 100.0
        val prices = PriceHistory(List(100) { i ->
            val start = last
            last = 100.0 + 5.6 * sin((i - 7) * 0.155) + 1.0 * sin(i * 1.76)
            Candle(1767225600000L + 900_000L * i, start, max(start, last) + 0.85,
                min(start, last) - 0.7, last, 95.0 + i % 23 * 4.0)
        })
        fun entry(id: String, side: Side, a: Int, b: Int?): Trade {
            val p = prices[a].open
            val sign = if (side == Side.LONG) 1 else -1
            return Trade(id, side, Fill(a, p, 0.07), b?.let { Fill(it, prices[it].close, 0.06) },
                2.0, p - sign * 11.5, p + sign * 13.5)
        }
        val positions = listOf(entry("1", Side.LONG, 5, 16), entry("2", Side.LONG, 21, 33),
            entry("3", Side.SHORT, 43, 53), entry("4", Side.SHORT, 61, 76), entry("5", Side.LONG, 83, null))
        ui.setContent { MarketChart(prices, Modifier.fillMaxSize(), state,
            ChartOptions(volume = false, symbol = "SAMPLE"), trades = positions) }
        val file = File("build/screens/outcomes.png")
        file.parentFile.mkdirs()
        Image.makeFromBitmap(ui.onRoot().captureToImage().asSkiaBitmap()).use { image ->
            image.encodeToData(EncodedImageFormat.PNG)?.use { file.writeBytes(it.bytes) }
        }
        assertTrue(file.length() > 2000)
    }
}
