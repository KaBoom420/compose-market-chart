package io.github.kaboom420.chart

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

/**
 * A range of indicator samples in chronological order. Indices always refer to the full input.
 * A missing value (NaN) interrupts a line. Smaller tiles carry exact gaps at higher zoom.
 *
 * @property first First value in the range, including NaN.
 * @property last Last value in the range, including NaN.
 * @property low Smallest defined value in the tile or NaN.
 * @property high Largest defined value in the tile or NaN.
 * @property lowIndex Original zero-based index of the minimum, or -1 for no values.
 * @property highIndex Original zero-based index of the maximum, or -1 for no values.
 * @property hasGap True when one or more values are missing.
 */
public data class ValueTile(
    public val first: Double,
    public val last: Double,
    public val low: Double,
    public val high: Double,
    public val lowIndex: Int,
    public val highIndex: Int,
    public val hasGap: Boolean,
)

/**
 * Indexed line or histogram, aligned with [PriceHistory] by raw bar index.
 *
 * NaN denotes an unavailable sample (including warm-up). At compressed zoom levels every
 * tile carries both extrema and their original bar indices to preserve narrow spikes.
 * Use [refreshTail] for incremental updates to a mutable source.
 */
public class Samples(size: Int, private val read: (Int) -> Double) {
    /** Use a dense array without copying it. */
    public constructor(values: DoubleArray) : this(values.size, values::get)

    private fun raw(i: Int): ValueTile {
        val x = read(i)
        val index = if (x.isFinite()) i else -1
        return ValueTile(x, x, x, x, index, index, index < 0)
    }

    private val tree = Pyramid(::raw) { start, until, level ->
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        var bottom = -1
        var top = -1
        var gap = false
        var first = Double.NaN
        var last = Double.NaN
        for (i in start until until) {
            if (level == null) {
                val x = read(i)
                if (i == start) first = x
                last = x
                if (!x.isFinite()) gap = true else {
                    if (x < lo) { lo = x; bottom = i }
                    if (x > hi) { hi = x; top = i }
                }
            } else {
                val child = level[i]
                if (i == start) first = child.first
                last = child.last
                if (child.hasGap) gap = true
                if (child.low < lo) { lo = child.low; bottom = child.lowIndex }
                if (child.high > hi) { hi = child.high; top = child.highIndex }
            }
        }
        ValueTile(first, last, if (bottom < 0) Double.NaN else lo, if (top < 0) Double.NaN else hi, bottom, top, gap)
    }

    init { tree.refresh(0, size) }

    /** Number of values, including any leading warm-up. */
    public val size: Int get() = tree.size

    /** Revision of the indexed source, observable by Compose. */
    public var revision: Long by mutableLongStateOf(0L)
        private set

    /** Update [size] and re-index all observations starting at [firstChanged]. */
    public fun refreshTail(firstChanged: Int, size: Int = this.size) {
        tree.refresh(firstChanged, size)
        revision++
    }

    /** Exact value, or NaN outside this series. */
    public operator fun get(i: Int): Double = if (i in 0 until size) read(i) else Double.NaN

    /** Visible minimum and maximum, computed without scanning the full window. */
    public fun range(viewport: Viewport): ClosedFloatingPointRange<Double>? {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        tree.visit(minOf(viewport.start, size), minOf(viewport.endExclusive, size), Int.MAX_VALUE) { _, _, b ->
            if (b.low.isFinite() && b.low < lo) lo = b.low
            if (b.high.isFinite() && b.high > hi) hi = b.high
        }
        return if (lo <= hi) lo..hi else null
    }

    /** Visit the visible tiles at exactly the same resolution as [PriceHistory.visit]. */
    public fun visit(viewport: Viewport, draw: (start: Int, endExclusive: Int, tile: ValueTile) -> Unit) {
        tree.visit(minOf(viewport.start, size), minOf(viewport.endExclusive, size), viewport.stride, draw)
    }
}
