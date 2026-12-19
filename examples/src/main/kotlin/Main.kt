import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.kaboom420.chart.*
import io.github.kaboom420.chart.binance.BinanceChart
import io.github.kaboom420.indicators.Studies
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.*
import kotlin.random.Random

/** Synthetic data keeps this example reproducible and usable on an airplane. */
private fun syntheticBars(): List<Candle> {
    val random = Random(1978)
    var price = 106.0
    return List(260) { i ->
        val drift = when (i) {
            in 102..130 -> -0.22
            in 131..158 -> 0.32
            in 166..184 -> -0.15
            in 185..211 -> 0.48
            in 213..228 -> -0.22
            in 232..255 -> 0.27
            else -> 0.0
        }
        val open = price
        price += random.nextDouble(-0.88, 0.9) + 0.18 * cos(i / 2.8) + drift
        val volume = (abs(open - price) + random.nextDouble(0.35, 1.45)) * 1_230
        Candle(1_767_225_600_000L + i * 900_000L, open, max(open, price) + random.nextDouble(0.04, 0.58),
            min(open, price) - random.nextDouble(0.04, 0.52), price, volume, volume * (open + price) / 2)
    }
}

private class Example(showFlow: Boolean = false) {
    val history = PriceHistory(syntheticBars())
    val state = ChartState(initialBars = 168.0).apply { pin("42") }
    val controls = ChartControls(
        library = Studies,
        options = ChartOptions(symbol = "SIM / USD    ·    15m    ·    Offline", quote = "USD", decimals = 2,
            colors = ChartColors.Dark.copy(selection = Color(0xFFA991FF))),
        studies = listOf(
            ChartStudy("fast", "EMA", mapOf("Length" to 9.0), colors = listOf(Color(0xFFF9BD61))),
            ChartStudy("slow", "EMA", mapOf("Length" to 21.0), colors = listOf(Color(0xFF689DFF))),
            ChartStudy("rsi", "RSI", colors = listOf(Color(0xFFB49CFF))),
        ),
    )
    private val bid = history[185].open
    private val ask = history[240].open
    val trades = listOf(
        Trade("42", Side.LONG, Fill(185, bid, 0.25), Fill(210, history[210].close, 0.27), size = 5.0,
            stop = bid - 4.0, target = bid + 13.0, exitReason = "Time limit",
            tabs = listOf(
                TradeTab("Decision", "Buy on the next bar. Close after 26 bars unless a protective level is touched first.",
                    listOf(TradeField("Rule", "Timed entry"), TradeField("Exposure", "5 units")), availableAt = 185),
                TradeTab("Costs", "The execution prices already include slippage.",
                    listOf(TradeField("Entry fee", "0.25 USD"), TradeField("Exit fee", "0.27 USD"))),
            )),
        Trade("43", Side.LONG, Fill(240, ask, 0.26), size = 5.0, stop = ask - 4.0, target = ask + 8.0),
    )

    init {
        // Keep the sample ledger internally consistent, including protective levels.
        for (trade in trades) {
            for (i in trade.entry.bar..(trade.exit?.bar ?: history.size - 1)) {
                check(history[i].low > requireNotNull(trade.stop) && history[i].high < requireNotNull(trade.target))
            }
        }
    }

    private val flow = simulatedTape()
    private var layers by androidx.compose.runtime.mutableStateOf(emptyList<ChartLayer>())

    // Generated prints, used only to illustrate distribution and footprint rendering.
    private fun simulatedTape(): VolumeAtPrice {
        val rng = Random(43)
        val events = buildList {
            for (i in 0 until history.size) {
                val b = history[i]
                repeat(140) {
                    val tradePrice = rng.nextDouble(b.low, b.high)
                    val qty = b.volume / 140.0
                    val buy = rng.nextDouble() < if (tradePrice > b.close) 0.35 else 0.7
                    add(VolumeCell(i, tradePrice, if (buy) qty else 0.0, if (buy) 0.0 else qty))
                }
            }
        }
        return VolumeAtPrice(events, 0.25)
    }

    fun showFootprint() {
        state.dismiss()
        state.show(236.0, 12.0)
        controls.options = controls.options.copy(symbol = "SIM / USD    ·    Offline    ·    Sell × Buy",
            colors = ChartColors.Dark, type = ChartType.OHLC, volume = false, showTrades = false)
        controls.studies.filter { it.visible }.forEach { controls.toggle(it.key) }
        layers = listOf(flow.footprintLayer())
    }

    fun showProfile() {
        state.dismiss()
        state.reset()
        controls.options = controls.options.copy(symbol = "SIM / USD    ·    Offline    ·    Volume profile",
            type = ChartType.CANDLES, showTrades = false, rightPadding = 35.0)
        layers = listOf(flow.profileLayer())
    }

    init { if (showFlow) showFootprint() }

    @Composable fun Show(replay: BarReplay? = null) {
        Column(Modifier.fillMaxSize()) {
            MarketChart(history, Modifier.fillMaxWidth().weight(1f), state, trades = trades, controls = controls,
                layers = layers, revealed = replay?.revealed)
            if (replay != null) ReplayBar(replay, colors = controls.options.colors)
        }
    }
}

fun main(args: Array<String>) {
    if ("--render" in args) {
        render()
        return
    }
    val example = Example(showFlow = "--footprint" in args)
    if ("--profile" in args) example.showProfile()
    val player = if ("--replay" in args) BarReplay(example.history.size, 188) else null
    application {
        Window(onCloseRequest = ::exitApplication, title = "Compose Market Chart",
            state = rememberWindowState(width = 1360.dp, height = 840.dp)) {
            if ("--live" in args) BinanceChart() else example.Show(player)
        }
    }
}

/** Render the same component in CI, with no display server or exchange connection. */
@OptIn(ExperimentalComposeUiApi::class)
private fun render() = runBlocking {
    val scope = CoroutineScope(coroutineContext + SupervisorJob())
    val app = Example()
    val scene = ImageComposeScene(1440, 840, density = Density(1f), coroutineContext = scope.coroutineContext) { app.Show() }
    try {
        val dir = File("build/screens").apply { mkdirs() }
        fun capture(name: String) {
            Snapshot.sendApplyNotifications()
            scene.render().use { image ->
                image.encodeToData(EncodedImageFormat.PNG)!!.use { File(dir, "$name.png").writeBytes(it.bytes) }
            }
        }
        repeat(24) { scene.render().close(); delay(10) }
        capture("trades")
        app.state.dismiss()
        app.controls.menu = ChartMenu.STUDIES
        repeat(4) { scene.render().close(); yield() }
        capture("studies")
        app.controls.menu = null
        app.controls.options = app.controls.options.copy(type = ChartType.HEIKIN_ASHI, colors = ChartColors.Light)
        repeat(4) { scene.render().close(); yield() }
        capture("light")
        app.showProfile()
        repeat(4) { scene.render().close(); yield() }
        capture("profile")
        app.showFootprint()
        repeat(4) { scene.render().close(); yield() }
        capture("footprint")
        println("Rendered the offline example in build/screens")
    } finally {
        scene.close()
        scope.cancel()
    }
}
