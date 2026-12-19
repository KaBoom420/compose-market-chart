package io.github.kaboom420.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Native Compose financial chart. Supply a [PriceHistory] once, then replace the reference
 * on symbol changes. Scrolling, drawings and cursor state live in [state]. All overlay sample
 * indices, [Trade] executions and the exclusive [revealed] end use the original bar axis.
 *
 * The plot and the crosshair are isolated drawing layers. Only the visible range is dispatched
 * to the canvas. For very long price or trade series build their indices on a worker thread.
 *
 * @param history Read-only view or a single-owner live index.
 * @param modifier Sizing, presentation and accessibility modifiers.
 * @param state Hoist this to save independent navigation per instrument.
 * @param options Rendering and interaction preferences.
 * @param plots Price overlays.
 * @param panes Independently scaled lower panels.
 * @param guides Horizontal reference lines.
 * @param ribbons Filled channels on the price scale.
 * @param trades Convenience list for automatic trade indexing. Use immutable snapshots.
 * @param tradeBook Precomputed alternative for large trade logs. Takes precedence over [trades].
 * @param revealed Number of raw bars eligible to display, or null to follow all incoming data.
 * @param layers Ordered extensibility points for arbitrary Compose drawing.
 * @param onTradeSelected Called when a position is pinned by a tap or click.
 * @param onStopChange Enables draggable initial stop borders and reports proposals to the host.
 * No trade is modified automatically. The host can preview changes and request confirmation.
 * @param onBarClick Called when the user selects an empty part of the plot.
 * @param onCursor Called when the raw index changes or when the cursor leaves the plot.
 * @param controls Optional built-in toolbar and study editor. Its display options override [options].
 * @param toolbar Show built-in controls. Hiding buttons preserves the configured studies.
 * @param tradeTabs Build extra pages lazily only for an inspected position. Receives a replay-safe view.
 * @param inspector Replace the whole floating card. Apply [TradeCard.modifier] to its outer element.
 * @param tradeFooter Custom inspector content such as comparison or strategy commands.
 */
@Composable
public fun MarketChart(
    history: PriceHistory,
    modifier: Modifier = Modifier,
    state: ChartState = rememberChartState(),
    options: ChartOptions = ChartOptions(),
    plots: List<Plot> = emptyList(),
    panes: List<Pane> = emptyList(),
    guides: List<Guide> = emptyList(),
    ribbons: List<Ribbon> = emptyList(),
    trades: List<Trade> = emptyList(),
    tradeBook: TradeBook? = null,
    revealed: Int? = null,
    layers: List<ChartLayer> = emptyList(),
    onTradeSelected: ((Trade) -> Unit)? = null,
    onStopChange: ((Trade, Double) -> Unit)? = null,
    onBarClick: ((Int) -> Unit)? = null,
    onCursor: ((Int?) -> Unit)? = null,
    controls: ChartControls? = null,
    toolbar: Boolean = true,
    tradeTabs: ((Trade) -> List<TradeTab>)? = null,
    inspector: (@Composable (TradeCard) -> Unit)? = null,
    tradeFooter: (@Composable (Trade) -> Unit)? = null,
) {
    if (controls != null) {
        val data = rememberStudyLayers(history, controls)
        val active = controls.options
        val available = revealed?.coerceIn(0, history.size) ?: history.size
        Box(modifier.background(active.colors.background)) {
            Column(Modifier.fillMaxSize()) {
                if (toolbar) ChartToolbar(state, controls, available)
                if (data.errors.isNotEmpty()) {
                    UiText(data.errors.values.joinToString(" · "), active.colors.down,
                        Modifier.fillMaxWidth().padding(8.dp), size = 12)
                } else if (data.pending.isNotEmpty()) {
                    UiText("Calculating indicators…", active.colors.muted, Modifier.padding(8.dp), size = 12)
                }
                MarketChart(
                    history, Modifier.fillMaxWidth().weight(1f), state, active,
                    plots + data.plots, panes + data.panes, guides, ribbons + data.ribbons, trades, tradeBook, revealed, layers,
                    onTradeSelected, onStopChange, onBarClick, onCursor, tradeTabs = tradeTabs, inspector = inspector, tradeFooter = tradeFooter,
                )
            }
            if (toolbar) ChartEditor(state, controls)
        }
        return
    }
    val revision = history.revision
    val available = revealed?.coerceIn(0, history.size) ?: history.size
    val book = tradeBook ?: remember(trades) { if (trades.isEmpty()) null else TradeBook(trades) }
    val density = LocalDensity.current.density
    val measure = rememberTextMeasurer(cacheSize = 192)
    val focus = remember { FocusRequester() }
    var dimensions by remember { mutableStateOf(IntSize.Zero) }
    val callbacks by rememberUpdatedState(Callbacks({ focus.requestFocus() }, onTradeSelected, onStopChange, onBarClick, onCursor))
    val dataRevisions = buildList {
        for (plot in plots) if (plot.visible) add(plot.samples.revision)
        for (r in ribbons) { add(r.bottom.revision); add(r.top.revision) }
        for (p in panes) if (p.visible) {
            for (plot in p.plots) if (plot.visible) add(plot.samples.revision)
            for (r in p.ribbons) { add(r.bottom.revision); add(r.top.revision) }
        }
    }
    val f = remember(
        history, revision, dimensions, density, options, plots, panes, available, book, dataRevisions,
        state, state.left, state.bars, state.priceZoom, state.priceOffset,
    ) {
        if (dimensions.width < 1 || dimensions.height < 1) null else frame(
            history, state,
            max(1f, dimensions.width - options.priceWidth.value * density),
            max(1f, dimensions.height - options.timeHeight.value * density),
            density, options, available, plots, panes, book,
        )
    }
    // Seeking backward must not leave an invisible annotation armed for deletion.
    val selection = state.selectedDrawing
    LaunchedEffect(state, selection, options.showDrawings, available) {
        val at = selection?.let { state.drawings.getOrNull(it)?.availableAt }
        if (at != null && (!options.showDrawings || at >= available)) state.clearSelection()
    }
    val latest by rememberUpdatedState(f)
    val description = buildString {
        append(options.symbol.ifBlank { "Market chart" })
        append(", $available bars")
        if (available > 0) append(", last close ${decimal(history[available - 1].close, options.decimals)}")
    }
    Box(modifier.clipToBounds().background(options.colors.background).onSizeChanged { dimensions = it }) {
        Box(Modifier.fillMaxSize().semantics { contentDescription = description }
            .focusRequester(focus).onKeyEvent { event -> latest?.let { state.keyEvent(it, event) } ?: false }
            .focusable().pointerInput(state, history) { input(state, { latest }, { callbacks }) }) {
            if (f != null) {
                Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                    val p = Paint(this, f, measure)
                    f.studyHits.strokes.clear()
                    p.pass(layers, Stage.BACKGROUND) {}
                    p.pass(layers, Stage.AXES) { p.axes() }
                    p.pass(layers, Stage.UNDERLAY) {
                        p.ribbons(f.main, ribbons)
                        p.guides(f.main, guides)
                    }
                    p.pass(layers, Stage.TRADES) { p.positions() }
                    p.pass(layers, Stage.PRICE) { p.candles() }
                    p.pass(layers, Stage.OVERLAY) { p.plots(f.main, plots, state.studySelection) }
                    f.panes.forEachIndexed { index, (config, axis) ->
                        p.pass(layers, Stage.PANE, index) {
                            p.ribbons(axis, config.ribbons)
                            p.guides(axis, config.guides)
                            p.plots(axis, config.plots, state.studySelection)
                        }
                    }
                    p.pass(layers, Stage.LAST_PRICE) { p.currentPrice() }
                    if (available == 0) p.label("No bars", f.view.width / 2, f.main.height / 2, align = 0.5f)
                }
                Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                    val p = Paint(this, f, measure)
                    p.pass(layers, Stage.DRAWINGS, state = state) { p.annotations(state) }
                    f.studyHits.labels.clear()
                    p.pass(layers, Stage.LEGEND, state = state) { p.labels(plots, state.cursorBar ?: state.linkedBar) }
                    p.tradeFocus(state, onStopChange != null)
                    p.pass(layers, Stage.CURSOR, state = state) { p.crosshair(state) }
                    p.pass(layers, Stage.FOREGROUND, state = state) {}
                }
            }
        }
        if (f != null && book != null && options.showTrades) {
            FloatingInspector(state, f, book, dimensions, tradeTabs, inspector, tradeFooter)
        }
    }
}

/**
 * Content and placement for a custom position inspector.
 * @property trade Replay-safe trade including dynamically supplied pages.
 * @property mark Latest revealed price.
 * @property modifier Positioned modifier including hover tracking and measurement.
 * @property options Active chart appearance.
 * @property timeAt Lookup returning null for unrevealed bars.
 * @property pinned Whether the user has pinned this card.
 * @property onPin Toggle pinned state.
 * @property onDismiss Close the inspector.
 */
public class TradeCard internal constructor(
    public val trade: Trade, public val mark: Double, public val modifier: Modifier,
    public val options: ChartOptions, public val timeAt: (Int) -> Long?,
    public val pinned: Boolean, public val onPin: () -> Unit, public val onDismiss: () -> Unit,
)

@Composable
private fun FloatingInspector(
    state: ChartState, frame: Frame, book: TradeBook, size: IntSize,
    pages: ((Trade) -> List<TradeTab>)?, inspector: (@Composable (TradeCard) -> Unit)?,
    footer: (@Composable (Trade) -> Unit)?,
) {
    val pinned = state.pinnedTrade
    val id = pinned ?: state.hoverTrade ?: return
    val count = frame.view.revealed
    val current = remember(id, count, book) { book.find(id, count) } ?: return
    val trade = remember(current, count, pages) {
        if (pages == null) current else current.copy(tabs = current.tabs + pages(current)).asOf(count)
    } ?: return
    val hover = state.hoverTrade
    val over = state.overCard
    val pointerInside = state.pointer?.let { frame.tradeAt(it)?.trade?.id == hover } == true
    LaunchedEffect(hover, pinned, pointerInside, over) {
        if (!pointerInside && !over && pinned == null) {
            delay(360)
            state.hoverTrade = null
        }
    }
    val d = frame.density
    var card by remember { mutableStateOf(IntSize.Zero) }
    val margin = (8f * d).roundToInt()
    val origin = state.hoverOrigin
    val left = if (origin.x + 390f * d < size.width) origin.x + 13f * d else origin.x - card.width - 13f * d
    val x = left.roundToInt().coerceIn(margin, max(margin, size.width - card.width - margin))
    val maxY = max(margin, size.height - card.height - margin)
    val belowLegend = if (x < size.width * 0.6f && frame.options.showOhlc) (53f * d).roundToInt() else margin
    val y = (origin.y - 62f * d).roundToInt().coerceIn(minOf(belowLegend, maxY), maxY)
    val cardData = TradeCard(
        trade, frame.mark, Modifier.offset { IntOffset(x, y) }.onSizeChanged { card = it }
            .pointerInput(state) {
                awaitPointerEventScope {
                    while (true) {
                        when (awaitPointerEvent(PointerEventPass.Initial).type) {
                            PointerEventType.Enter -> state.overCard = true
                            PointerEventType.Exit -> state.overCard = false
                        }
                    }
                }
            },
        frame.options, timeAt = { if (it in 0 until frame.view.revealed) frame.history[it].time else null },
        pinned = pinned != null, onPin = { state.pin(if (pinned == null) trade.id else null) },
        onDismiss = { state.pin(null) },
    )
    if (inspector != null) inspector(cardData) else TradeInspector(
        cardData.trade, cardData.mark, cardData.modifier, cardData.options, cardData.timeAt,
        cardData.pinned, cardData.onPin, cardData.onDismiss, footer,
    )
}
