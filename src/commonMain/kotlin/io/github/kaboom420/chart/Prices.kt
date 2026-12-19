package io.github.kaboom420.chart

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.max
import kotlin.math.min

/**
 * One OHLCV bar in ascending time order. Non-time-based charts may repeat timestamps.
 *
 * @property time Opening time in UTC epoch milliseconds.
 * @property open First price.
 * @property high Highest price.
 * @property low Lowest price.
 * @property close Last price.
 * @property volume Number of units traded during this bar.
 * @property turnover Optional traded quote value for trade-weighted VWAP.
 * @property buyVolume Optional buy-initiated portion of [volume].
 */
public data class Candle(
    public val time: Long,
    public val open: Double,
    public val high: Double,
    public val low: Double,
    public val close: Double,
    public val volume: Double = 0.0,
    public val turnover: Double? = null,
    public val buyVolume: Double? = null,
) {
    init {
        require(high.isFinite() && low.isFinite() && open in low..high && close in low..high)
        require(volume.isFinite() && volume >= 0.0)
        require(turnover == null || turnover.isFinite())
        require(buyVolume == null || buyVolume in 0.0..volume)
    }
}

/**
 * Random access to consecutive bars. Implement with a memory map, column store, or list.
 * Existing bars must remain unchanged except when followed by [PriceHistory.refreshTail].
 * An adapter can return values from the original dataset without allocating a list of bars.
 */
public interface CandleSource {
    /** Number of available bars. */
    public val size: Int

    /** Raw bar at a zero-based [index]. */
    public operator fun get(index: Int): Candle
}

/**
 * A fixed, thread-safe series. The size and every returned [Candle] must remain stable.
 *
 * Implement this interface for a read-only column store or memory map. Automatic studies
 * can read it directly on a worker without copying the entire history to the UI thread.
 * Use [CandleSource] for a mutable live feed and call [PriceHistory.refreshTail] after updates.
 */
public interface ImmutableCandleSource : CandleSource

/**
 * Expose [size] rows of immutable history. [read] may run concurrently on multiple dispatchers.
 * Both the data and the lookup must remain valid while the chart or its studies use them.
 */
public fun immutableCandleSource(size: Int, read: (Int) -> Candle): ImmutableCandleSource =
    object : ImmutableCandleSource {
        override val size: Int = size.also { require(it >= 0) }
        override fun get(index: Int): Candle = read(index)
    }

/** Use existing [bars] without copying their contents. */
public fun candleSource(bars: List<Candle>): CandleSource = object : CandleSource {
    override val size: Int get() = bars.size
    override fun get(index: Int): Candle = bars[index]
}

/** Wrap [size] rows of a fixed-length dataset with a random-access [read] function. */
public fun candleSource(size: Int, read: (Int) -> Candle): CandleSource = object : CandleSource {
    override val size: Int = size.also { require(it >= 0) }
    override fun get(index: Int): Candle = read(index)
}

internal const val FAN = 8
private const val CHANGE_HISTORY = 64

/**
 * Level zero lives in the original dataset. Higher levels hold only complete groups.
 * The incomplete right edge is always decomposed into smaller groups on demand.
 */
internal class Pyramid<T : Any>(
    private val raw: (Int) -> T,
    private val merge: (start: Int, until: Int, level: List<T>?) -> T,
) {
    private val levels = mutableListOf<MutableList<T>>()
    var size: Int = 0
        private set

    fun refresh(first: Int, newSize: Int) {
        require(first in 0..min(size, newSize))
        size = newSize
        var count = size
        var dirty = first
        var depth = 0
        while (count >= FAN) {
            val source = levels.getOrNull(depth - 1)
            val target = levels.getOrNull(depth) ?: mutableListOf<T>().also { levels.add(it) }
            count /= FAN
            dirty /= FAN
            if (target.size > count) target.subList(count, target.size).clear()
            for (bucket in dirty until count) {
                val index = bucket * FAN
                val value = merge(index, index + FAN, source)
                if (bucket == target.size) target.add(value) else target[bucket] = value
            }
            depth++
        }
        while (levels.size > depth) levels.removeAt(levels.lastIndex)
    }

    /** Visit exact tiles. The boundary groups cannot leak older or unrevealed data. */
    inline fun visit(from: Int, until: Int, maxStep: Int, accept: (Int, Int, T) -> Unit) {
        require(from in 0..until && until <= size)
        var at = from
        var span = 1
        var level = -1
        while (at < until) {
            val remaining = until - at
            while (span > remaining || at % span != 0) {
                span /= FAN
                level--
            }
            while (span <= maxStep / FAN && span <= remaining / FAN && at % (span * FAN) == 0) {
                span *= FAN
                level++
            }
            val item = if (level < 0) raw(at) else levels[level][at / span]
            accept(at, at + span, item)
            at += span
        }
    }
}

/**
 * Read-optimized OHLCV index for both live and recorded charts.
 *
 * Construction reads the dataset once. Build off the UI thread, then transfer ownership to the
 * chart. A second owner may read the same index while it remains immutable. One aggregate per
 * eight children keeps the extra row count below one seventh of the input. During replay the
 * caller supplies an exclusive end so even a partial final bucket cannot expose future prices.
 *
 * @property source Authoritative, random-access bars in nondecreasing time order.
 */
public class PriceHistory(public val source: CandleSource) : CandleSource {
    /** Build an index over an existing list. */
    public constructor(bars: List<Candle>) : this(candleSource(bars))

    private fun Candle.seed(): Double = open * 0.5 + close * 0.5
    private fun Candle.mean(): Double = (open * 0.25 + high * 0.25 + low * 0.25 + close * 0.25).coerceIn(low, high)
    private var heikinSeeds = DoubleArray(source.size / FAN)

    // Level-zero buckets are built sequentially. Compare the last raw time with the
    // next bucket's first time as well, including the unindexed tail of 0..7 bars.
    private var validatedTime = Long.MIN_VALUE
    private val tree = Pyramid(source::get) { start, until, level ->
        fun read(i: Int) = if (level == null) source[i] else level[i]
        val first = read(start)
        var next = if (level != null) 0.0 else {
            val seed = if (start == 0) first.seed() else heikinSeeds[start / FAN - 1]
            seed * 0.5 + first.mean() * 0.5
        }
        var last = first
        var high = first.high
        var low = first.low
        var volume = first.volume
        var turnover = first.turnover
        var buys = first.buyVolume
        for (i in start + 1 until until) {
            val bar = read(i)
            require(bar.time >= last.time) { "Out-of-order candles" }
            last = bar
            if (level == null) next = next * 0.5 + bar.mean() * 0.5
            high = max(high, bar.high)
            low = min(low, bar.low)
            volume += bar.volume
            turnover = turnover?.let { bar.turnover?.plus(it) }
            buys = buys?.let { bar.buyVolume?.plus(it) }
        }
        if (level == null) {
            require(first.time >= validatedTime) { "Out-of-order candles" }
            validatedTime = last.time
            heikinSeeds[start / FAN] = next
        }
        Candle(first.time, first.open, high, low, last.close, volume, turnover, buys)
    }

    /** Increments after refreshing the source. Compose observes changes to this field. */
    public var revision: Long by androidx.compose.runtime.mutableLongStateOf(0L)
        private set

    internal var changedFrom: Int = 0
        private set
    // First changed index of each recent refresh, so a reader that skipped revisions can still
    // find the earliest bar that changed since the revision it last saw.
    private val recentChanges = IntArray(CHANGE_HISTORY)

    /** Earliest index changed after [since], or null when that revision is too old to tell. */
    internal fun changedSince(since: Long): Int? {
        val missed = revision - since
        if (missed < 0 || missed > CHANGE_HISTORY) return null
        var first = Int.MAX_VALUE
        for (r in since + 1..revision) first = min(first, recentChanges[(r % CHANGE_HISTORY).toInt()])
        return first
    }
    private var lastObserved: Double? = null

    /** Sign of the last nonzero price change. A repeated quote preserves its predecessor's color. */
    public var tickDirection: Int = 0
        private set

    init { refreshTail(0) }

    /** Number of indexed bars. */
    override val size: Int get() = tree.size

    /** Exact raw candle, regardless of the rendering resolution. */
    override fun get(index: Int): Candle {
        require(index in 0 until size)
        return source[index]
    }

    /**
     * Rebuild from [firstChanged] after replacing, appending, or truncating bars.
     * Changing only the latest candle touches at most one node per level.
     * Call on the chart's owning thread before exposing the new data.
     */
    public fun refreshTail(firstChanged: Int = (size - 1).coerceAtLeast(0)) {
        require(firstChanged in 0..min(size, source.size))
        val start = firstChanged - firstChanged % FAN
        validatedTime = if (start > 0) source[start - 1].time else Long.MIN_VALUE
        val oldSize = size
        val groups = source.size / FAN
        if (groups > heikinSeeds.size) {
            heikinSeeds = heikinSeeds.copyOf(max(groups, 32 + heikinSeeds.size * 3 / 2))
        }
        tree.refresh(firstChanged, source.size)
        for (i in size - size % FAN until size) {
            val time = source[i].time
            require(time >= validatedTime) { "Out-of-order candles" }
            validatedTime = time
        }
        changedFrom = firstChanged
        recentChanges[((revision + 1) % CHANGE_HISTORY).toInt()] = firstChanged
        if (size == 0) {
            tickDirection = 0
            lastObserved = null
        } else {
            val current = source[size - 1]
            val previous = when {
                size == oldSize && firstChanged == size - 1 -> lastObserved ?: current.open
                size >= 2 -> source[size - 2].close
                else -> current.open
            }
            tickDirection = when {
                current.close > previous -> 1
                current.close < previous -> -1
                size < oldSize || firstChanged == 0 && size != oldSize -> current.close.compareTo(current.open)
                else -> tickDirection
            }
            lastObserved = current.close
        }
        revision++
    }

    /**
     * Heikin-Ashi candle at [index]. Initialization uses the first raw (open + close) / 2.
     * Each subsequent synthetic open averages the preceding synthetic open and close.
     * Uses at most seven earlier bars and a cached boundary, even far from the origin.
     * Use the real [get] value, not this visualization, for fills.
     */
    public fun heikinAshi(index: Int): Candle = project(index, index + 1, get(index))

    /**
     * Aggregate the synthetic candles in [from, until) in the same order as individual
     * Heikin-Ashi construction. This is different from transforming a single raw aggregate.
     */
    public fun heikinAshi(from: Int, until: Int): Candle = project(from, until, aggregate(from, until))

    internal fun project(from: Int, until: Int, actual: Candle): Candle {
        val group = from / FAN
        val start = group * FAN
        var open = if (group == 0) source[0].seed() else heikinSeeds[group - 1]
        for (i in start until from) open = (open * 0.5) + (source[i].mean() * 0.5)
        val close = if (until == from + 1) actual.mean() else source[until - 1].mean()
        // Every later synthetic open is a convex combination of this open and the
        // earlier synthetic closes in this group. Only the first can extend its range.
        return actual.copy(open = open, high = max(actual.high, open), low = min(actual.low, open), close = close)
    }

    /** Lower bound by opening time. Returns [until] when no such bar has been revealed. */
    public fun lowerBound(time: Long, until: Int = size): Int {
        require(until in 0..size)
        var lo = 0
        var hi = until
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            if (source[mid].time < time) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Exact aggregate of [from, until), including the boundaries and the raw volume. */
    public fun aggregate(from: Int, until: Int): Candle {
        require(from < until)
        var high = Double.NEGATIVE_INFINITY
        var low = Double.POSITIVE_INFINITY
        var volume = 0.0
        var turnover: Double? = 0.0
        var buys: Double? = 0.0
        tree.visit(from, until, Int.MAX_VALUE) { _, _, b ->
            high = max(high, b.high)
            low = min(low, b.low)
            volume += b.volume
            turnover = turnover?.let { b.turnover?.plus(it) }
            buys = buys?.let { b.buyVolume?.plus(it) }
        }
        val first = source[from]
        return Candle(first.time, first.open, high, low, source[until - 1].close, volume, turnover, buys)
    }

    /**
     * Visit only visible data in chronological order. Each callback receives the original range
     * [start, endExclusive) and its aggregate. Use the same [viewport] for plots and overlays.
     */
    public fun visit(viewport: Viewport, draw: (start: Int, endExclusive: Int, candle: Candle) -> Unit) {
        tree.visit(viewport.start, viewport.endExclusive, viewport.stride, draw)
    }
}
