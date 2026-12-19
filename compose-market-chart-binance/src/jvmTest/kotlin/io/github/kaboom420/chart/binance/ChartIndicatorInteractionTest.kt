package io.github.kaboom420.chart.binance

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.kaboom420.chart.*
import io.github.kaboom420.indicators.Studies
import org.junit.Rule
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ChartIndicatorInteractionTest {
    @get:Rule val ui = createComposeRule()
    private val controls = ChartControls(Studies, ChartOptions(priceRange = 80.0..120.0, volume = false))
    private val state = ChartState(initialBars = 100.0)
    private val history = PriceHistory(List(100) {
        Candle(it * 300_000L, 100.0, 110.0, 90.0, 100.0, 1.0)
    })
    private val chart get() = ui.onNodeWithTag("test-price")
    private fun mount() {
        ui.setContent { MarketChart(history, Modifier.fillMaxSize().testTag("test-price"),
            state, controls = controls, toolbar = false) }
        ui.waitUntil(5_000) {
            ui.onAllNodesWithText("Calculating indicators…", substring = true).fetchSemanticsNodes().isEmpty()
        }
        chart.captureToImage()
    }

    @Test fun onlyTheClickedInstanceIsDeletedAndRestored() {
        val high = controls.add("EMA", source = io.github.kaboom420.indicators.Source.HIGH)
        val low = controls.add("EMA", source = io.github.kaboom420.indicators.Source.LOW)
        mount()
        chart.performMouseInput { click(Offset(471f, (height - 28) * 0.25f)) }
        ui.runOnIdle { assertEquals(high, state.selectedStudy) }
        chart.performKeyInput { pressKey(Key.Delete) }
        ui.runOnIdle { assertEquals(listOf(low), controls.studies) }
        chart.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        ui.runOnIdle { assertEquals(listOf(high, low), controls.studies) }
    }

    @Test fun indicatorLegendAcceptsASelection() {
        val ema = controls.add("EMA")
        mount()
        chart.performMouseInput { click(Offset(20f, 35f)) }
        ui.runOnIdle { assertEquals(ema.key, state.selectedStudy?.key) }
        chart.performKeyInput { pressKey(Key.Backspace) }
        ui.runOnIdle { assertTrue(controls.studies.isEmpty()) }
    }

    @Test fun oneConfiguredStudyIsOneUndoStep() {
        ui.setContent { MarketChart(history, Modifier.fillMaxSize(), state, controls = controls) }
        ui.onNodeWithText("Indicators").performClick()
        ui.onNodeWithTag("chart:search").performTextReplacement("relative strength index")
        ui.onNodeWithText("Relative Strength Index").assertIsDisplayed().performClick()
        ui.onNodeWithTag("chart:input:Length").performTextReplacement("9")
        ui.onNodeWithText("Add to chart").performClick()
        ui.onNodeWithText("Undo").performClick()
        ui.runOnIdle { assertTrue(controls.studies.isEmpty()); assertFalse(state.canUndo) }
        ui.onNodeWithText("Redo").performClick()
        ui.runOnIdle { assertEquals(9.0, controls.studies.single().values["Length"]) }
        ui.onNodeWithText("Indicators  1").performClick()
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText("Delete RSI").performClick()
        ui.runOnIdle { assertTrue(controls.studies.isEmpty()) }
        ui.onNodeWithText("Undo").performClick()
        ui.runOnIdle { assertEquals(9.0, controls.studies.single().values["Length"]) }
    }
}
