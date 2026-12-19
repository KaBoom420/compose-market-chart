package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Aggressor volume observed at one price during a raw chart bar. Supply exchange prints or
 * pre-aggregated cells. A candle alone cannot determine the distribution of its volume by price.
 *
 * @property bar Zero-based index of the source bar.
 * @property price Traded price, in the same units as the price axis.
 * @property buy Buyer-initiated quantity (at the ask).
 * @property sell Seller-initiated quantity (at the bid).
 */
public data class VolumeCell(
    public val bar: Int, public val price: Double, public val buy: Double, public val sell: Double,
) {
    init {
        require(bar >= 0 && price.isFinite() && buy >= 0 && sell >= 0 && (buy + sell).isFinite() && buy + sell > 0)
    }
}

/**
 * Aggressor volume at a single price level within a requested time window.
 * @property price Center of the price bucket.
 * @property buy Volume initiated by buyers.
 * @property sell Volume initiated by sellers.
 */
public data class VolumeLevel(public val price: Double, public val buy: Double, public val sell: Double) {
    /** Volume independent of side. */
    public val total: Double get() = buy + sell
    /** Net buyer-initiated quantity. */
    public val delta: Double get() = buy - sell
}

/**
 * Immutable, replay-aware index for volume profiles and footprints. Construct once per dataset
 * outside composition. Bins are centered on multiples of [step], with exact half steps rounded
 * to even. Rows are sorted by price. Each has a sparse time index and cumulative quantities,
 * so panning a profile does not revisit all individual prints. All sums use double precision.
 *
 * @param cells Executions or pre-aggregated volume in any order. Repeated cells are additive.
 * @property step Price units per row, normally a multiple of the minimum tick.
 */
public class VolumeAtPrice(cells: Iterable<VolumeCell>, public val step: Double) {
    private class Row(val price: Double, ordered: List<VolumeCell>) {
        val bars = IntArray(ordered.size)
        val buys = DoubleArray(ordered.size + 1)
        val sells = DoubleArray(ordered.size + 1)
        var count = 0

        init {
            for (cell in ordered) {
                if (count == 0 || cell.bar != bars[count - 1]) {
                    bars[count] = cell.bar
                    buys[count + 1] = buys[count]
                    sells[count + 1] = sells[count]
                    count++
                }
                buys[count] += cell.buy
                sells[count] += cell.sell
                require((buys[count] + sells[count]).isFinite()) { "Volume overflow" }
            }
        }

        fun index(bar: Int): Int {
            var a = 0
            var b = count
            while (a < b) {
                val m = (a + b) ushr 1
                if (bars[m] < bar) a = m + 1 else b = m
            }
            return a
        }
    }

    private val rows: List<Row>
    init {
        require(step.isFinite() && step > 0.0)
        val levels = cells.groupBy { cell ->
            val tick = round(cell.price / step)
            require(abs(tick) < 9_007_199_254_740_992.0 && (tick * step).isFinite()) { "Price out of tick range" }
            tick.toLong()
        }
        rows = levels.keys.sorted().map { tick -> Row(tick * step, levels.getValue(tick).sortedBy { it.bar }) }
    }

    private fun firstLevel(price: Double): Int {
        var a = 0
        var b = rows.size
        while (a < b) {
            val m = (a + b) ushr 1
            if (rows[m].price < price) a = m + 1 else b = m
        }
        return a
    }

    private inline fun visit(
        view: Viewport, low: Double, high: Double, accept: (row: Row, first: Int, end: Int) -> Unit,
    ) {
        require(low <= high)
        var n = firstLevel(low)
        while (n < rows.size) {
            val row = rows[n++]
            if (row.price > high) break
            val begin = row.index(view.start)
            val end = row.index(view.endExclusive)
            if (begin < end) accept(row, begin, end)
        }
    }

    /** Sum the visible bars, optionally restricting bucket centers to [low] through [high]. */
    public fun profile(
        viewport: Viewport, low: Double = Double.NEGATIVE_INFINITY, high: Double = Double.POSITIVE_INFINITY,
    ): List<VolumeLevel> = buildList {
        visit(viewport, low, high) { row, a, b ->
            add(VolumeLevel(row.price, row.buys[b] - row.buys[a], row.sells[b] - row.sells[a]))
        }
    }

    /** Visit occupied cells within both the price and the revealed time range. */
    public fun forEachCell(
        viewport: Viewport, low: Double = Double.NEGATIVE_INFINITY, high: Double = Double.POSITIVE_INFINITY,
        accept: (bar: Int, level: VolumeLevel) -> Unit,
    ) {
        visit(viewport, low, high) { row, a, b ->
            for (i in a until b) {
                val buy = row.buys[i + 1] - row.buys[i]
                val sell = row.sells[i + 1] - row.sells[i]
                accept(row.bars[i], VolumeLevel(row.price, buy, sell))
            }
        }
    }

    /**
     * Draw a right-aligned visible-range volume profile occupying up to [fraction] of the price
     * pane width. When [pointOfControl] is enabled, mark the largest visible row (lowest price
     * breaks a tie). Changing the zoom can change the point of control.
     */
    public fun profileLayer(fraction: Float = 0.19f, pointOfControl: Boolean = true): ChartLayer {
        require(fraction in 0f..1f && fraction > 0f)
        return ChartLayer(Stage.UNDERLAY) {
            val a = valueAt(top)
            val b = valueAt(bottom)
            val levels = profile(viewport, min(a, b), max(a, b))
            val peak = levels.maxByOrNull { it.total } ?: return@ChartLayer
            if (peak.total <= 0.0) return@ChartLayer
            val edge = viewport.width
            for (row in levels) {
                val lo = y(row.price - 0.5 * step)
                val hi = y(row.price + 0.5 * step)
                val start = min(lo, hi)
                val height = max(1f, abs(hi - lo) - 0.75f)
                val buyWidth = (row.buy / peak.total * edge * fraction).toFloat()
                val sellWidth = (row.sell / peak.total * edge * fraction).toFloat()
                val opacity = if (row == peak) 0.50f else 0.23f
                drawRect(options.colors.up.copy(alpha = opacity), Offset(edge - buyWidth, start), Size(buyWidth, height))
                drawRect(options.colors.down.copy(alpha = opacity), Offset(edge - buyWidth - sellWidth, start), Size(sellWidth, height))
            }
            if (pointOfControl) {
                val py = y(peak.price)
                drawLine(options.colors.selection.copy(alpha = 0.7f), Offset(0f, py), Offset(edge, py), max(1f, density))
                label("POC", Offset(edge - 4f * density, py), options.colors.selection, 1f, options.colors.panel)
            }
        }
    }

    /**
     * Draw a heat map of occupied price cells. At sufficient zoom [showNumbers] adds
     * sell × buy counts. When bars are closer than [minimumBarWidth] density-independent
     * pixels, skip the layer to avoid scanning dense historical prints during overview.
     */
    public fun footprintLayer(minimumBarWidth: Float = 9f, showNumbers: Boolean = true): ChartLayer {
        require(minimumBarWidth.isFinite() && minimumBarWidth > 0f)
        return ChartLayer(Stage.OVERLAY) {
            if (viewport.spacing < minimumBarWidth * density) return@ChartLayer
            val a = valueAt(top)
            val b = valueAt(bottom)
            val width = max(1f, viewport.spacing.toFloat() - 2f * density)
            var peak = 0.0
            forEachCell(viewport, min(a, b), max(a, b)) { _, row -> peak = max(peak, row.total) }
            if (peak <= 0.0) return@ChartLayer
            forEachCell(viewport, min(a, b), max(a, b)) { index, row ->
                val lo = y(row.price - 0.5 * step)
                val hi = y(row.price + 0.5 * step)
                val height = max(1f, abs(hi - lo) - 1f)
                val c = if (row.delta >= 0) options.colors.up else options.colors.down
                val color = c.copy(alpha = (0.12 + 0.56 * row.total / peak).toFloat())
                val px = x(index)
                drawRect(color, Offset(px - width * 0.5f, min(lo, hi)), Size(width, height))
                if (showNumbers && height >= 16f * density * fontScale && width > 50f * density * fontScale) {
                    val text = "${compact(row.sell)} × ${compact(row.buy)}"
                    if (text.length * 7f * density * fontScale < width) {
                        label(text, Offset(px, y(row.price)), align = 0.5f, sizeSp = 10f)
                    }
                }
            }
        }
    }
}
