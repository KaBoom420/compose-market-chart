package io.github.kaboom420.chart.binance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kaboom420.binance.Interval
import io.github.kaboom420.chart.ChartControls
import io.github.kaboom420.chart.ChartLayer
import io.github.kaboom420.chart.ChartOptions
import io.github.kaboom420.chart.ChartState
import io.github.kaboom420.chart.MarketChart
import io.github.kaboom420.chart.Pane
import io.github.kaboom420.chart.Plot
import io.github.kaboom420.chart.PriceHistory
import io.github.kaboom420.chart.Trade
import io.github.kaboom420.chart.TradeBook
import io.github.kaboom420.chart.TradeTab
import io.github.kaboom420.chart.TradeCard
import io.github.kaboom420.chart.Guide
import io.github.kaboom420.chart.Ribbon
import io.github.kaboom420.chart.rememberChartControls
import io.github.kaboom420.chart.rememberChartState
import io.github.kaboom420.indicators.Studies
import kotlinx.coroutines.CancellationException

private val publicFeed = BinancePublicFeed()

/**
 * Start a native chart with a single call, BinanceChart(). Defaults to public BTCUSDT
 * perpetual futures on 15-minute bars. This composable owns a read-only subscription until
 * it leaves composition. It never needs a Binance key. Android apps need Internet permission.
 *
 * @param modifier Size and placement inside a bounded layout.
 * @param symbol USDⓈ-M symbol, BTCUSDT by default.
 * @param interval Candlestick period, including calendar months.
 * @param feed Optional independent data source, including tests or deterministic replays.
 * @param initialBars Number of bars to fetch initially.
 * @param toolbar Show built-in settings, studies, drawing and navigation buttons.
 * @param status Show the feed status row and retry action.
 * @param controls Optional hoisted settings. The default supplies the full study catalogue.
 * @param state Optional externally held navigation and drawing state.
 * @param plots Extra price overlays.
 * @param panes Extra panes with their own scales.
 * @param trades Optional positions indexed against the same rolling market window.
 * @param guides Horizontal markers.
 * @param ribbons Fill bands between series.
 * @param tradeBook Precomputed position index. Takes precedence over trades.
 * @param tradeTabs Lazy pages for just the inspected trade.
 * @param inspector Custom position inspector.
 * @param onTradeSelected Notification when a position is selected.
 * @param onBarClick Callback when a bar is clicked.
 * @param onCursor Callback for the currently hovered bar.
 * @param layers Extra rendering passes and overrides.
 * @param onHistory Callback after each update. Copy data on the owning thread before sharing.
 * @param onStopChange Receives a proposed initial stop adjustment, without submitting an order.
 * @param tradeFooter Optional actions or content inside the built-in inspector.
 */
@Composable
public fun BinanceChart(
    modifier: Modifier = Modifier,
    symbol: String = "BTCUSDT",
    interval: Interval = Interval.M15,
    feed: MarketFeed = publicFeed,
    initialBars: Int = 499,
    toolbar: Boolean = true,
    status: Boolean = true,
    controls: ChartControls? = null,
    state: ChartState? = null,
    plots: List<Plot> = emptyList(),
    panes: List<Pane> = emptyList(),
    trades: List<Trade> = emptyList(),
    layers: List<ChartLayer> = emptyList(),
    onHistory: ((PriceHistory) -> Unit)? = null,
    onStopChange: ((Trade, Double) -> Unit)? = null,
    guides: List<Guide> = emptyList(),
    ribbons: List<Ribbon> = emptyList(),
    tradeBook: TradeBook? = null,
    tradeTabs: ((Trade) -> List<TradeTab>)? = null,
    inspector: (@Composable (TradeCard) -> Unit)? = null,
    onTradeSelected: ((Trade) -> Unit)? = null,
    onBarClick: ((Int) -> Unit)? = null,
    onCursor: ((Int?) -> Unit)? = null,
    tradeFooter: (@Composable (Trade) -> Unit)? = null,
) {
    val request = MarketRequest(symbol.uppercase(), interval, initialBars)
    key(request, feed) {
        val settings = controls ?: rememberChartControls(
            ChartOptions(symbol = "${request.symbol}  ·  ${interval.wire}"), library = Studies,
        )
        val chart = state ?: rememberChartState()
        val buffer = remember { LiveHistory() }
        var history by remember { mutableStateOf(buffer.history) }
        var refresh by remember { mutableIntStateOf(0) }
        var caption by remember { mutableStateOf("Connecting") }
        var live by remember { mutableStateOf(false) }
        val colors = settings.options.colors
        val callback by androidx.compose.runtime.rememberUpdatedState(onHistory)
        LaunchedEffect(refresh) {
            live = false
            caption = "Connecting"
            try {
                feed.observe(request).collect { update ->
                    when (update) {
                        is QuoteUpdate.Snapshot -> { live = false; caption = "Snapshot" }
                        is QuoteUpdate.Tick -> { live = true; caption = if (update.closed) "Closed bar" else "Live" }
                        is QuoteUpdate.Retrying -> { live = false; caption = "${update.reason} · retry ${update.seconds}s" }
                    }
                    val prior = history
                    history = buffer.accept(update)
                    if (history !== prior && prior.size > 0) {
                        chart.rebase(prior, history)
                    }
                    if (update !is QuoteUpdate.Retrying) callback?.invoke(history)
                }
                live = false
                caption = "Feed ended"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                live = false
                caption = "Data unavailable"
            }
        }
        Column(modifier.fillMaxSize().background(colors.background)) {
            if (status) {
                Row(Modifier.fillMaxWidth().padding(10.dp, 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!toolbar || settings.options.symbol.isBlank()) {
                        BasicText("${request.symbol} · ${interval.wire}", style = TextStyle(
                            color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                    }
                    BasicText(caption, Modifier.weight(1f), style = TextStyle(
                        color = if (live) colors.up else colors.muted, fontSize = 12.sp))
                    BasicText("Reconnect", Modifier.clip(RoundedCornerShape(6.dp)).clickable { refresh++ }
                        .background(colors.surface).padding(10.dp, 5.dp),
                        style = TextStyle(color = colors.selection, fontSize = 12.sp))
                }
            }
            MarketChart(history, Modifier.fillMaxWidth().weight(1f), chart, settings.options, plots, panes,
                guides = guides, ribbons = ribbons, trades = trades, tradeBook = tradeBook,
                layers = layers, onStopChange = onStopChange, onTradeSelected = onTradeSelected,
                onBarClick = onBarClick, onCursor = onCursor, tradeTabs = tradeTabs, inspector = inspector,
                controls = settings, toolbar = toolbar, tradeFooter = tradeFooter)
        }
    }
}
