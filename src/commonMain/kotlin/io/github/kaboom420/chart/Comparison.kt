package io.github.kaboom420.chart

/**
 * One value with the time when it became usable.
 * @property availableAt Availability time in UTC epoch milliseconds, e.g. a candle close or a feed receipt.
 * @property value Measured value, or NaN to explicitly break the series.
 */
public data class Observation(public val availableAt: Long, public val value: Double) {
    init { require(!value.isInfinite()) }
}

/**
 * Align observations to [size] bars in one chronological pass. Supply [asOf] as the latest
 * time whose information a bar may display. A value known later is never carried backwards.
 * [maxAgeMillis] defaults to exact time matches. Increase it to permit carrying a slower
 * series forward for a bounded time. The last update at an identical time wins.
 *
 * Use this to compare instruments, signal feeds or differently sampled price histories.
 * A higher-timeframe close is available at its end, never at its beginning.
 */
public fun Iterable<Observation>.alignTo(
    size: Int, maxAgeMillis: Long = 0, asOf: (Int) -> Long,
): Samples {
    require(size >= 0 && maxAgeMillis >= 0)
    val rows = iterator()
    var next = if (rows.hasNext()) rows.next() else null
    var last: Observation? = null
    var previous = Long.MIN_VALUE
    return Samples(DoubleArray(size) { i ->
        val cutoff = asOf(i)
        require(cutoff >= previous) { "Non-monotone chart clock" }
        previous = cutoff
        while (true) {
            val candidate = next ?: break
            if (candidate.availableAt > cutoff) break
            last = candidate
            next = if (rows.hasNext()) rows.next().also {
                require(it.availableAt >= candidate.availableAt) { "Out-of-order observation" }
            } else null
        }
        val floor = if (cutoff < Long.MIN_VALUE + maxAgeMillis) Long.MIN_VALUE else cutoff - maxAgeMillis
        last?.takeIf { it.availableAt >= floor }?.value ?: Double.NaN
    })
}

/**
 * Rescale a comparison series to [base] at [anchor]. All earlier values are missing
 * so that a future normalization point cannot affect a replay. Returns an indexed snapshot.
 */
public fun Samples.rebased(anchor: Int, base: Double = 100.0): Samples {
    val reference = this[anchor]
    require(reference.isFinite() && reference != 0.0 && base.isFinite())
    return Samples(DoubleArray(size) { i -> if (i < anchor) Double.NaN else this[i] / reference * base })
}

/** Direction of a price or indicator crossing a threshold. */
public enum class Crossing {
    /** First value at or above the threshold after a lower value. */
    UP,
    /** First value at or below the threshold after a higher value. */
    DOWN,
}

/**
 * Single-owner, local threshold alert. Call [observe] for each value or confirmed bar.
 * The host chooses how to notify a user. This class has no background service or network access.
 * A missing observation resets continuity. Equal repeats do not trigger duplicate alerts.
 *
 * @property level Trigger price or indicator value.
 * @property direction Optional single direction to report, or null for either.
 */
public class LevelAlert(public val level: Double, public val direction: Crossing? = null) {
    init { require(level.isFinite()) }
    private var previous = Double.NaN

    /** Forget the last observation, for example after a data gap or replay seek. */
    public fun reset() { previous = Double.NaN }

    /** Record a new [value] and return the event that it triggered, if any. */
    public fun observe(value: Double): Crossing? {
        val prior = previous
        previous = if (value.isFinite()) value else Double.NaN
        val event = when {
            prior < level && previous >= level -> Crossing.UP
            prior > level && previous <= level -> Crossing.DOWN
            else -> null
        }
        return event?.takeIf { direction == null || direction == it }
    }

    /** A matching dashed horizontal line. Use when constructing the chart or pane's guides. */
    public fun guide(label: String = ""): Guide = Guide(level, label = label)
}
