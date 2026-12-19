package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * Drawing order, from the background toward the user. Each stage can be decorated or replaced.
 * [PANE] runs once per lower pane. Main-pane stages are clipped unless [ChartLayer.clip] is false.
 */
public enum class Stage {
    /** First pass over the chart surface, beneath the grid. */
    BACKGROUND,
    /** Axis labels, grids and dividers. */
    AXES,
    /** Behind the main prices and positions. */
    UNDERLAY,
    /** Position rectangles for open and closed trades. */
    TRADES,
    /** The market candles, line or other primary price visualization. */
    PRICE,
    /** Moving averages, dots or other price-aligned series. */
    OVERLAY,
    /** Independent indicator panel. */
    PANE,
    /** Current price line and axis badge. */
    LAST_PRICE,
    /** User annotations. */
    DRAWINGS,
    /** OHLCV and study labels. */
    LEGEND,
    /** Crosshair and cursor coordinates. */
    CURSOR,
    /** Last canvas pass. Useful for arbitrary badges, watermarks and timelines. */
    FOREGROUND,
}

/**
 * Add a native Compose rendering pass. Unless [replace] is true, the pass draws after the
 * built-in painter at [stage]. Multiple custom passes at one stage retain list order.
 *
 * @property stage Point at which the callback is invoked.
 * @property replace Suppress the built-in renderer for the affected stage and pane.
 * @property pane Optional zero-based index for [Stage.PANE]. Null selects every secondary pane.
 * @property clip Constrain drawing to the data region. Axes and full-canvas layers default to no clip.
 * @property draw Custom painter. Reads of Compose state automatically invalidate the drawing layer.
 */
public class ChartLayer(
    public val stage: Stage,
    public val replace: Boolean = false,
    public val pane: Int? = null,
    public val clip: Boolean = stage in setOf(Stage.PRICE, Stage.UNDERLAY, Stage.TRADES, Stage.OVERLAY, Stage.PANE, Stage.DRAWINGS),
    public val draw: ChartDrawScope.() -> Unit,
) {
    init { require(pane == null || pane >= 0 && stage == Stage.PANE) }
}

/**
 * Draw directly on the same Compose canvas and coordinate system as the chart.
 * Values on the vertical axis are in the original price or indicator units. All positions are
 * in canvas pixels. The backing series is clipped to the replay cursor, including manual reads.
 */
public class ChartDrawScope internal constructor(
    private val canvas: DrawScope, private val frame: Frame, private val axis: Axis, private val paint: Paint,
    /** Zero-based pane number, or null for a full-chart or primary layer. */
    public val pane: Int?,
    /** Cursor index on interactive stages, if visible. */
    public val cursor: Int?,
    /** Pointer position on interactive stages. */
    public val pointer: Offset?,
) : DrawScope by canvas {
    /** Horizontal projection and exact visible interval. */
    public val viewport: Viewport get() = frame.view
    /** Top of this pane in pixels. */
    public val top: Float get() = axis.top
    /** Bottom of this pane in pixels. */
    public val bottom: Float get() = axis.bottom
    /** Current chart preferences. */
    public val options: ChartOptions get() = frame.options
    /** X coordinate of a raw bar center. */
    public fun x(index: Int): Float = viewport.x(index)
    /** Map a numeric price or indicator value to the canvas. */
    public fun y(value: Double): Float = axis.y(value)
    /** Inverse of [y] inside the pane. */
    public fun valueAt(pixel: Float): Double = axis.price(pixel)
    /** Project an anchor to canvas pixels. */
    public fun point(bar: Int, value: Double): Offset = Offset(x(bar), y(value))
    /** Exact raw candle or null outside the revealed data. */
    public fun candleAt(index: Int): Candle? = if (index in 0 until viewport.revealed) frame.history[index] else null
    /**
     * Draw [text] using the chart's cached font metrics. Returns the width in pixels.
     * [at] is the vertical center. Set [align] to 0 for left, 0.5 for center or 1 for right.
     * [sizeSp] is in scalable pixels. Optional [background] draws a padded badge.
     */
    public fun label(
        text: String, at: Offset, color: Color = options.colors.text, align: Float = 0f,
        background: Color? = null, bold: Boolean = false, sizeSp: Float = 11f,
    ): Float {
        require(align in 0f..1f && sizeSp.isFinite() && sizeSp > 0f)
        return paint.label(text, at.x, at.y, color, align, background, bold, sizeSp, clamp = false)
    }

    /** Iterate visible, aggregated candles with the same resolution as the price layer. */
    public fun forEachTile(block: (start: Int, endExclusive: Int, candle: Candle) -> Unit) {
        for (tile in frame.tiles) block(tile.first, tile.last + 1, tile.candle)
    }
}

internal inline fun Paint.pass(
    layers: List<ChartLayer>, stage: Stage, index: Int? = null, state: ChartState? = null,
    standard: () -> Unit,
) {
    if (layers.isEmpty()) { standard(); return }
    if (layers.none { it.stage == stage && (it.pane == null || it.pane == index) && it.replace }) standard()
    for (layer in layers) {
        if (layer.stage != stage || (layer.pane != null && layer.pane != index)) continue
        val axis = if (index == null) frame.main else frame.panes[index].axis
        val chart = ChartDrawScope(scope, frame, axis, this, index, state?.cursorBar?.takeIf { it in 0 until view.revealed }, state?.pointer)
        if (layer.clip) scope.clipRect(0f, axis.top, w, axis.bottom) { layer.draw(chart) }
        else layer.draw(chart)
    }
}
