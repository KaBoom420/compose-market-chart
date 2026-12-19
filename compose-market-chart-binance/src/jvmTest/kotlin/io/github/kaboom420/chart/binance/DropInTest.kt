package io.github.kaboom420.chart.binance

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import io.github.kaboom420.chart.Candle
import io.github.kaboom420.chart.ChartControls
import io.github.kaboom420.chart.ChartOptions
import io.github.kaboom420.chart.ChartStudy
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DropInTest {
    @get:Rule val ui = createComposeRule()

    private val feed = MarketFeed { request ->
        flow {
            assertEquals("BTCUSDT", request.symbol)
            val bars = List(request.limit) { i ->
                val x = 89.0 + i * 0.07 + 8.0 * sin(i * 0.052)
                val y = x + sin(i * 0.8)
                Candle(i * 900000L, x, max(x, y) + 1, min(x, y) - 1, y, 50.0 + i % 23)
            }
            emit(QuoteUpdate.Snapshot(bars))
            emit(QuoteUpdate.Tick(bars.last().copy(close = bars.last().close - 0.1), false))
            awaitCancellation()
        }
    }

    @Test fun discoverSearchCustomizeAndRemove() {
        val controls = ChartControls(options = ChartOptions(symbol = "BTCUSDT"))
        ui.setContent { BinanceChart(controls = controls, feed = feed) }
        ui.onNodeWithText("Live").assertIsDisplayed()
        ui.onNodeWithText("Indicators").performClick()
        ui.onNodeWithTag("chart:search").performTextReplacement("relative strength index")
        ui.onNodeWithText("Relative Strength Index").assertIsDisplayed().performClick()
        ui.onNodeWithTag("chart:input:Length").performTextReplacement("9")
        ui.onNodeWithText("Add to chart").performClick()
        ui.runOnIdle {
            assertEquals("RSI", controls.studies.single().id)
            assertEquals(9.0, controls.studies.single().values["Length"])
            controls.add("EMA", mapOf("Length" to 21.0))
            controls.toggle(controls.studies.first().key)
            assertTrue(!controls.studies.first().visible)
            controls.remove(controls.studies.first().key)
            assertEquals("EMA", controls.studies.single().id)
        }
        ui.onNodeWithText("Indicators  1").performClick()
        ui.onNodeWithText("Length 21   ·   CLOSE   ·   Price").assertIsDisplayed()
        ui.onNodeWithText("Remove").performClick()
        ui.runOnIdle { assertTrue(controls.studies.isEmpty()) }
    }

    @Test fun previewInstalledIndicatorsOnLiveCandles() {
        val controls = ChartControls(options = ChartOptions(symbol = "BTCUSDT · 15m"), studies = listOf(
            ChartStudy("avg", "EMA"), ChartStudy("bands", "BB"), ChartStudy("rsi", "RSI"),
        ))
        ui.setContent { BinanceChart(controls = controls, feed = feed) }
        ui.onNodeWithText("Live").assertIsDisplayed()
        ui.waitForIdle()
        ui.onNodeWithText("Indicators  3").assertIsDisplayed()
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithText("Chart settings").assertIsDisplayed()
        val path = File("build/screens/settings.png")
        path.parentFile.mkdirs()
        Image.makeFromBitmap(ui.onRoot().captureToImage().asSkiaBitmap()).use {
            it.encodeToData(EncodedImageFormat.PNG)?.use { data -> path.writeBytes(data.bytes) }
        }
        assertTrue(path.length() > 0)
    }
}
