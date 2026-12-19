package io.github.kaboom420.chart

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.max

/**
 * A horizontal projection in physical pixels. Fractional bar offsets provide smooth panning.
 * The position of bar i is i + 0.5. Filtering happens before reading or drawing any bars.
 *
 * @property left Fractional left edge in bar units.
 * @property bars Width of the view in bar units, including any blank space.
 * @property width Width of the plotting region in physical pixels.
 * @property revealed Number of bars available to this frame, including a replay cursor.
 */
public data class Viewport(
    public val left: Double,
    public val bars: Double,
    public val width: Float,
    public val revealed: Int,
) {
    init {
        require(left.isFinite() && bars.isFinite() && bars > 0.0 && width > 0f && width.isFinite())
        require(revealed >= 0)
    }

    /** First visible raw bar, inclusive. */
    public val start: Int = floor(left).toInt().coerceIn(0, revealed)

    /** First raw bar outside the right boundary. */
    public val endExclusive: Int = ceil(left + bars).toInt().coerceIn(start, revealed)

    /** Raw bar spacing in pixels. */
    public val spacing: Double = width / bars

    /**
     * Size of a full tile. Tiles are aligned to the dataset, so that panning cannot move
     * their boundaries. Local zoom always uses single candles.
     */
    public val stride: Int = run {
        var step = 1
        while (step <= Int.MAX_VALUE / FAN && step * spacing < 0.8) step *= FAN
        step
    }

    /** Horizontal position of the center of a raw bar or an aggregated range. */
    public fun x(index: Int, until: Int = index + 1): Float =
        ((index - left + (until - index) * 0.5) * spacing).toFloat()

    /** Exact bar at [x] or null in trailing space. */
    public fun indexAt(x: Float): Int? =
        if (x < 0f || x >= width) null else floor(left + x / spacing).toInt().takeIf { it in start until endExclusive }

    /** Raw index for a cursor, clamped to the available dataset. */
    public fun nearest(x: Float): Int? =
        if (revealed == 0) null else floor(left + x / spacing).toInt().coerceIn(0, revealed - 1)

    /** Bound panning to the data, with optional blank space at the right. */
    public fun bounded(trailing: Double = 0.0): Viewport {
        require(trailing >= 0.0)
        val maxLeft = max(0.0, revealed - bars + min(trailing, bars * 0.85))
        return copy(left = left.coerceIn(0.0, maxLeft))
    }

    /** Zoom by [factor] around [x]. A factor above one zooms in. */
    public fun zoom(factor: Double, x: Float, minimum: Double = 4.0, maximum: Double = max(4.0, revealed.toDouble())): Viewport {
        require(factor > 0 && minimum > 0.0 && maximum >= minimum)
        val count = (bars / factor).coerceIn(minimum, maximum)
        val pivot = (x / width).coerceIn(0f, 1f)
        return copy(left = left + (bars - count) * pivot, bars = count)
    }

    /** Drag the plotted contents by [pixels] in screen coordinates. */
    public fun drag(pixels: Float): Viewport = copy(left = left - pixels / spacing)
}
