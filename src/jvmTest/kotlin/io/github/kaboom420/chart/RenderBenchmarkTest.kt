package io.github.kaboom420.chart

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.Locale
import kotlin.math.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** Reproducible, offline software-rendering measurement. No timers in production code. */
@OptIn(ExperimentalComposeUiApi::class)
class RenderBenchmarkTest {
    private val n = 2_103_840
    private val wave = DoubleArray(4096) { sin(it * 2.0 * PI / 4096) }
    private fun price(i: Int) = 312.0 + wave[(i * 3) and 4095] * 8 + wave[(i * 39) and 4095] * 1.8 +
        wave[(i * 91) and 4095] * 0.6 + wave[(i * 729) and 4095] * 0.4
    private fun fmt(value: Double) = String.format(Locale.ROOT, "%.2f", value)

    @Test fun softwareRendering() {
        assumeTrue(System.getenv("CHART_BENCHMARK") == "true")
        runBlocking {
            val root = File("build/reports").apply { mkdirs() }
            val log = StringBuilder()
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            var reads = 0
            val start = System.nanoTime()
            val history = PriceHistory(candleSource(n) { i ->
                reads++
                val o = price(i - 1)
                val c = price(i)
                Candle(i * 60_000L, o, max(o, c) + 0.15, min(o, c) - 0.15, c, 350.0 + i % 109)
            })
            val indexed = System.nanoTime()
            val signals = List(5) { k ->
                val data = DoubleArray(n) { i ->
                    val base = 312.0 + wave[(i * 3) and 4095] * 8
                    val delta = wave[((i - k * 5) * 39) and 4095]
                    if (k < 3) base + (1.7 - 0.25 * k) * delta else 50.0 + 34 * delta
                }
                Plot("Series ${k + 1}", Samples(data), chartPalette[k])
            }
            val positions = List(100_000) { j ->
                val i = j * 21
                val side = if (j % 2 == 0) Side.LONG else Side.SHORT
                val open = price(i)
                Trade((j + 1).toString(), side, Fill(i, open), Fill(i + 11, price(i + 11)), 1.0,
                    open - side.sign * 1.5, open + side.sign * 3.0)
            }
            val book = TradeBook(positions)
            val built = System.nanoTime()
            log.appendLine("bars=$n indexed_plots=5 trades=${positions.size} width=1440 height=900 density=1")
            log.appendLine("index_ms=${fmt((indexed - start) / 1e6)} extra_indices_ms=${fmt((built - indexed) / 1e6)}")
            val state = ChartState(initialBars = 140.0)
            val plots = signals.take(3)
            val panes = listOf(Pane("Oscillators", signals.drop(3), listOf(Guide(30.0), Guide(70.0)), range = 0.0..100.0))
            var callbacks = 0
            var tileCount = 0
            var lastLeft = 0.0
            val layers = listOf(ChartLayer(Stage.OVERLAY) {
                callbacks++
                lastLeft = viewport.left
                tileCount = 0
                forEachTile { _, _, _ -> tileCount++ }
            })
            val style = ChartOptions(symbol = "SYNTH · 1m", quote = "USD", colors = ChartColors.Dark.copy(selection = Color.Cyan))
            val scene = ImageComposeScene(1440, 900, density = Density(1f), coroutineContext = scope.coroutineContext) {
                MarketChart(history, Modifier.fillMaxSize(), state, style, plots, panes, tradeBook = book, layers = layers)
            }
            try {
                repeat(4) { scene.render().close(); delay(10.milliseconds) }
                for ((name, count) in listOf("detail" to 140, "medium" to 16_384, "overview" to n)) {
                    val times = mutableListOf<Long>()
                    var top = 0
                    var readMax = 0
                    repeat(105) { t ->
                        val i = if (count == n) t else (n / 3 + t * 7_997) % (n - count)
                        val span = if (count == n) n - i else count
                        reads = 0
                        val prior = callbacks
                        val before = System.nanoTime()
                        state.show(i.toDouble(), span.toDouble())
                        Snapshot.sendApplyNotifications()
                        scene.render().use { image ->
                            val elapsed = System.nanoTime() - before
                            if (t >= 25) times.add(elapsed)
                            if (t == 30) image.encodeToData(EncodedImageFormat.PNG)?.use {
                                File(root, "scene-$name.png").writeBytes(it.bytes)
                            }
                        }
                        assertTrue(callbacks > prior)
                        assertEquals(i.toDouble(), lastLeft, 0.0001)
                        assertTrue(tileCount in 1..1900)
                        top = max(top, tileCount)
                        readMax = max(readMax, reads)
                    }
                    val sorted = times.sorted()
                    fun at(p: Double) = fmt(sorted[ceil(times.size * p).toInt() - 1] / 1e6)
                    log.appendLine("$name frames=${times.size} tiles_max=$top reads_max=$readMax " +
                        "p50_ms=${at(0.5)} p95_ms=${at(0.95)} max_ms=${at(1.0)}")
                }
                File(root, "render-benchmark.txt").writeText(log.toString())
                println(log.toString())
            } finally {
                scene.close()
                scope.cancel()
            }
        }
    }
}
