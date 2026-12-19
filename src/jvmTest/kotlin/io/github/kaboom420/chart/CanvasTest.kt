package io.github.kaboom420.chart

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Rule
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasTest {
    @get:Rule val ui = createComposeRule()

    private val bars = run {
        val rng = Random(31)
        var price = 93.0
        List(143) { i ->
            val start = price
            price += rng.nextDouble(-1.3, 1.4) + 0.21 * sin(i * 0.1)
            Candle(
                1_767_225_600_000L + i * 900000L, start, max(start, price) + rng.nextDouble(0.1, 0.8),
                min(start, price) - rng.nextDouble(0.05, 0.65), price, rng.nextDouble(0.2, 1.0) * 124.0,
            )
        }
    }
    private val history = PriceHistory(bars)

    private fun save(name: String) {
        val bitmap = ui.onRoot().captureToImage().asSkiaBitmap()
        check(bitmap.width > 100 && bitmap.height > 100)
        val file = File("build/screens/$name.png")
        file.parentFile.mkdirs()
        Image.makeFromBitmap(bitmap).use { it.encodeToData(EncodedImageFormat.PNG)?.use { data -> file.writeBytes(data.bytes) } }
        assertTrue(file.length() > 2000)
    }

    @Test fun playerOnlyRevealsAvailableTrades() {
        val replay = BarReplay(bars.size, 75)
        val state = ChartState().apply { pin("position") }
        val example = Trade("position", Side.LONG, Fill(75, 100.0), Fill(76, 105.0), exitReason = "Time stop")
        ui.setContent {
            Column {
                MarketChart(history, Modifier.fillMaxWidth().weight(1f), state,
                    trades = listOf(example), revealed = replay.revealed)
                ReplayBar(replay)
            }
        }
        ui.onNodeWithTag("chart:trade").assertDoesNotExist()
        ui.onNodeWithText("Next").performClick()
        ui.onNodeWithTag("chart:trade").assertIsDisplayed()
        ui.onNodeWithText("Time stop").assertDoesNotExist()
        ui.onNodeWithText("Next").performClick()
        ui.onNodeWithText("Time stop").assertIsDisplayed()
        ui.onNodeWithText("Back").performClick()
        ui.onNodeWithText("Time stop").assertDoesNotExist()
        ui.onNodeWithText("Start").performClick()
        ui.onNodeWithTag("chart:trade").assertDoesNotExist()
    }

    @Test fun lazyPagesStayPrivateUntilRevealed() {
        val state = ChartState(initialBars = 113.0)
        val deals = (1..80).map { Trade(it.toString(), Side.LONG, Fill(it, bars[it].close), Fill(it + 1, bars[it + 1].close)) }
        val queried = mutableSetOf<String>()
        var count by mutableIntStateOf(bars.size)
        ui.setContent {
            MarketChart(history, Modifier.fillMaxSize(), state, trades = deals, revealed = count, tradeTabs = { trade ->
                queried += trade.id
                listOf(TradeTab("Entry", "Entry evidence", availableAt = trade.entry.bar),
                    TradeTab("Settlement", "Closed details"))
            })
        }
        ui.runOnIdle { assertTrue(queried.isEmpty()); state.pin("64") }
        ui.onNodeWithText("Settlement").assertIsDisplayed()
        ui.runOnIdle { assertEquals(setOf("64"), queried); count = 65 }
        ui.onNodeWithText("Settlement").assertDoesNotExist()
        ui.onNodeWithText("Entry").assertIsDisplayed()
    }

    @Test fun inspectorAndReplay() {
        val state = ChartState(initialBars = 113.0)
        val level = bars[76].close
        val positions = listOf(
            Trade("8", Side.LONG, Fill(76, level), Fill(94, bars[94].close), 3.0, level - 3.5, level + 10.5,
                listOf(TradeTab("Decision", "A test entry", availableAt = 76), TradeTab("Market", "Market snapshot"))),
            Trade("9", Side.SHORT, Fill(126, bars[126].open), stop = bars[126].open + 9.5, target = bars[126].open - 4),
        )
        val line = Samples(bars.size) { i -> bars.subList(max(0, i - 13), i + 1).map { it.close }.average() }
        val moving = Plot("SMA 14", line, Color(0xFFFFBD68))
        val lower = listOf(Pane("Oscillator", listOf(Plot("Signal", Samples(bars.size) { 50 + sin(it / 6.0) * 34 })),
            listOf(Guide(30.0), Guide(70.0)), range = 0.0..100.0))
        var count by mutableIntStateOf(bars.size)
        ui.setContent {
            MarketChart(history, Modifier.fillMaxSize(), state,
                ChartOptions(symbol = "DEMO", quote = "USD"), listOf(moving), lower, trades = positions, revealed = count)
        }
        ui.waitForIdle()
        save("positions")
        ui.runOnIdle { state.pin("8") }
        ui.onNodeWithTag("chart:tab:1").assertIsDisplayed().performClick()
        ui.onNodeWithText("A test entry").assertIsDisplayed()
        save("decision")
        ui.onNodeWithText("Market").assertIsDisplayed()
        ui.runOnIdle { count = 84 }
        ui.onNodeWithText("Market").assertDoesNotExist()
        ui.onNodeWithText("OPEN  ·  Mark to market").assertIsDisplayed()
        ui.onNodeWithTag("chart:dismiss").performClick()
        ui.onNodeWithTag("chart:trade").assertDoesNotExist()
        ui.runOnIdle { count = 0 }
        ui.waitForIdle()
    }

    @Test fun mouseDragAndTouchDrawing() {
        val state = ChartState(64.0)
        ui.setContent { MarketChart(history, Modifier.fillMaxSize().testTag("chart"), state) }
        val chart = ui.onNodeWithTag("chart")
        chart.performMouseInput {
            moveTo(Offset(240f, 260f)); press(); moveTo(Offset(354f, 260f)); release(); exit(Offset(-1f, 260f))
        }
        ui.runOnIdle {
            assertNotNull(state.left)
            assertTrue(state.left!! < 83)
            state.tool = Tool.RECTANGLE
        }
        chart.performTouchInput { swipe(Offset(90f, 175f), Offset(355f, 316f), 150) }
        ui.runOnIdle {
            assertEquals(1, state.drawings.size)
            assertEquals(Tool.RECTANGLE, state.drawings[0].tool)
            state.undo()
            assertTrue(state.drawings.isEmpty())
            state.redo()
            assertEquals(1, state.drawings.size)
            state.tool = Tool.HORIZONTAL
        }
        chart.performMouseInput { click(Offset(340f, 118f)) }
        ui.runOnIdle { assertEquals(Tool.HORIZONTAL, state.drawings.last().tool) }
    }

    @Test fun hoverPinAndDragInitialStop() {
        val state = ChartState(initialBars = 100.0)
        state.show(0.0, 100.0)
        val trade = Trade("case", Side.LONG, Fill(30, 95.0), Fill(70, 105.0), stop = 90.0, target = 109.0,
            tabs = listOf(TradeTab("Evidence", "Observed before the order", availableAt = 30)))
        var proposal: Double? = null
        var selected: String? = null
        ui.setContent {
            MarketChart(history, Modifier.fillMaxSize().testTag("chart"), state,
                ChartOptions(priceRange = 80.0..120.0, volume = false), trades = listOf(trade),
                onTradeSelected = { selected = it.id }, onStopChange = { t, price ->
                    assertEquals(trade, t)
                    proposal = price
                })
        }
        val chart = ui.onNodeWithTag("chart")
        chart.performMouseInput { moveTo(Offset(420f, 400f)) }
        ui.onNodeWithTag("chart:trade").assertIsDisplayed()
        chart.performMouseInput { click(Offset(420f, 400f)) }
        ui.runOnIdle {
            assertEquals("case", selected)
            assertEquals("case", state.pinnedTrade)
        }
        ui.onNodeWithText("Evidence").performClick()
        ui.onNodeWithText("Observed before the order").assertIsDisplayed()
        ui.onNodeWithTag("chart:dismiss").performClick()
        chart.performMouseInput {
            val x = width * 0.40f
            val h = height - 28f
            moveTo(Offset(x, h * 0.75f))
            press()
            moveTo(Offset(x, h * 0.67f))
            moveTo(Offset(x, h * 0.65f))
            release()
        }
        ui.runOnIdle {
            assertEquals(94.0, assertNotNull(proposal), 0.02)
            assertEquals(90.0, trade.stop)
        }
    }

    @Test fun missingIndicatorsGiveDependencyAndSettingsAreOptional() {
        val controls = ChartControls(library = null)
        ui.setContent { MarketChart(history, Modifier.fillMaxSize(), controls = controls) }
        ui.onNodeWithText("Indicators").performClick()
        ui.onNodeWithText("kmp-market-indicators:0.3.0", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithText("Area").performClick()
        ui.onNodeWithText("Percent").performClick()
        ui.onNodeWithText("Volume").performClick()
        ui.runOnIdle {
            assertEquals(ChartType.AREA, controls.options.type)
            assertEquals(PriceScale.PERCENT, controls.options.scale)
            assertTrue(!controls.options.volume)
        }
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithTag("chart:editor").assertDoesNotExist()
    }

    @Test fun customLayersExposeNoFutureAndMatchAxis() {
        val seen = mutableSetOf<Stage>()
        val custom = Stage.entries.map { pass -> ChartLayer(pass, replace = pass == Stage.PRICE) {
            assertEquals(null, candleAt(90))
            assertEquals(bars[89], candleAt(89))
            assertEquals(98.0, valueAt(y(98.0)), 1.0e-3)
            seen.add(pass)
            if (pass == Stage.PRICE) {
                forEachTile { start, until, b ->
                    assertTrue(until <= 90)
                    drawCircle(Color.Yellow, 2f, point(start, b.close))
                }
            }
        } }
        ui.setContent { MarketChart(history, Modifier.fillMaxSize(), layers = custom, revealed = 90,
            panes = listOf(Pane("Secondary", emptyList(), range = 0.0..100.0))) }
        ui.onRoot().captureToImage()
        ui.runOnIdle { assertEquals(Stage.entries.toSet(), seen) }
    }

    @Test fun everyRendererAndScale() {
        var config by mutableStateOf(ChartOptions())
        val drawings = Tool.entries.filter { it !in listOf(Tool.CURSOR, Tool.ERASER) }.map {
            Drawing(it, Anchor(50, bars[50].close), Anchor(93, bars[93].close), label = "Test")
        }
        val state = ChartState(initialDrawings = drawings)
        val data = Samples(bars.size) { sin(it / 5.0) }
        val lower = listOf(Pane("All", PlotType.entries.map { Plot(it.name, data, type = it) }))
        ui.setContent { MarketChart(history, Modifier.fillMaxSize(), state, config, panes = lower) }
        for ((i, type) in ChartType.entries.withIndex()) {
            ui.runOnIdle {
                config = config.copy(type = type, scale = PriceScale.entries[i % 4], inverted = i % 2 == 0,
                    colors = if (i % 3 == 0) ChartColors.Light else ChartColors.Dark)
            }
            ui.waitForIdle()
        }
    }
}
