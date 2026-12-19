package io.github.kaboom420.chart

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Side of a linear trade. */
public enum class Side(
    /** Price movement multiplier for a signed profit calculation. */
    public val sign: Int,
) {
    /** Gains when price rises. */
    LONG(1),
    /** Gains when price falls. */
    SHORT(-1),
}

/**
 * A completed execution with its own fees. Index zero is the first bar in [PriceHistory].
 * @property bar Zero-based bar containing this fill.
 * @property price Actual execution price, after slippage.
 * @property fee Fee in the instrument's quote currency. Rebates may be negative.
 */
public data class Fill(public val bar: Int, public val price: Double, public val fee: Double = 0.0) {
    init { require(bar >= 0 && price.isFinite() && fee.isFinite()) }
}

/**
 * One user-defined row in the trade card.
 * @property label Field name or description.
 * @property value Preformatted value including units.
 * @property emphasis Positive for gain, negative for loss, zero for a neutral value.
 */
public data class TradeField(public val label: String, public val value: String, public val emphasis: Int = 0)

/**
 * A rich page in the built-in trade inspector. Pages may combine tabular facts and prose.
 * @property title Text displayed on the tab.
 * @property note Plain text, such as a decision summary, position thesis or exchange warning.
 * @property fields Additional label/value pairs.
 * @property availableAt Earliest fully observed bar for this snapshot. By default, reveal only on exit.
 */
public data class TradeTab(
    public val title: String,
    public val note: String = "",
    public val fields: List<TradeField> = emptyList(),
    public val availableAt: Int? = null,
) {
    init { require(title.isNotBlank() && (availableAt == null || availableAt >= 0)) }
}

/**
 * Change to a position's protection. Both values are absolute prices, null disables the level.
 * @property bar First bar to use the new settings.
 * @property stop New protective price, including break-even or trailing stops.
 * @property target New take-profit price.
 */
public data class Protection(public val bar: Int, public val stop: Double?, public val target: Double?) {
    init { require(bar >= 0 && stop?.isFinite() != false && target?.isFinite() != false) }
}

/**
 * A paid or received cash adjustment such as a funding payment.
 * @property bar First bar on which this amount is known.
 * @property value Signed quote amount. Positive means credit.
 */
public data class CashFlow(public val bar: Int, public val value: Double) {
    init { require(bar >= 0 && value.isFinite()) }
}

/**
 * A position on the original raw bar axis. Supply an immutable snapshot. The chart renders risk,
 * objective and P/L as separate rectangles, clipped to the current replay cursor. Open positions
 * remain open until an [exit] is provided. No orders are placed.
 *
 * @property id Stable, nonblank identifier unique in its book.
 * @property side Long or short.
 * @property entry Initial fill.
 * @property exit Closing fill, null while open.
 * @property size Positive quantity including the contract multiplier for a linear product.
 * @property stop Initial stop price.
 * @property target Initial take-profit price.
 * @property tabs Optional extra tabs for market or decision details.
 * @property changes Ordered history of stop and target adjustments.
 * @property cashFlows Timed credits or debits including funding.
 * @property exitReason Description shown after the exit has been revealed.
 * @property reportedNet Optional authoritative closed P/L, for example on inverse contracts.
 */
public data class Trade(
    public val id: String,
    public val side: Side,
    public val entry: Fill,
    public val exit: Fill? = null,
    public val size: Double = 1.0,
    public val stop: Double? = null,
    public val target: Double? = null,
    public val tabs: List<TradeTab> = emptyList(),
    public val changes: List<Protection> = emptyList(),
    public val cashFlows: List<CashFlow> = emptyList(),
    public val exitReason: String? = null,
    public val reportedNet: Double? = null,
) {
    init {
        require(id.isNotBlank() && size > 0 && size.isFinite())
        require(exit == null || exit.bar >= entry.bar)
        require(stop?.isFinite() != false && target?.isFinite() != false)
        require(reportedNet == null || (exit != null && reportedNet.isFinite()))
        require(exit != null || exitReason == null)
        var previous = entry.bar
        for (step in changes) {
            require(step.bar > previous && (exit == null || step.bar <= exit.bar))
            previous = step.bar
        }
        for (event in cashFlows) require(event.bar >= entry.bar && (exit == null || event.bar <= exit.bar))
    }

    /** Sum of entry and currently known exit fees in quote currency. */
    public val fees: Double get() = entry.fee + (exit?.fee ?: 0.0)

    /** Latest known stop or initial stop if unchanged. */
    public val activeStop: Double? get() = if (changes.isEmpty()) stop else changes.last().stop

    /** Latest known target or initial target if unchanged. */
    public val activeTarget: Double? get() = if (changes.isEmpty()) target else changes.last().target

    /** Net quote result. Open positions use [mark] and do not assume future exit fees. */
    public fun net(mark: Double): Double = reportedNet ?:
        ((exit?.price ?: mark) - entry.price) * side.sign * size - fees + cashFlows.sumOf(CashFlow::value)

    /** Ratio of absolute target distance to initial risk. Undefined if one level or risk is absent. */
    public val rewardRisk: Double?
        get() {
            val risk = stop?.let { abs(entry.price - it) } ?: return null
            return if (target == null || risk == 0.0) null else abs(target - entry.price) / risk
        }

    /**
     * Return only information available through [revealed] bars (exclusive end).
     * A future exit, costs, notes and level changes never reach a replay tooltip.
     */
    public fun asOf(revealed: Int): Trade? {
        if (entry.bar >= revealed) return null
        val closing = exit?.takeIf { it.bar < revealed }
        val visibleTabs = tabs.filter { page ->
            page.availableAt?.let { it < revealed } ?: (closing != null)
        }
        val protections = changes.takeWhile { it.bar < revealed }
        val flows = cashFlows.filter { it.bar < revealed }
        if (closing == exit && visibleTabs.size == tabs.size &&
            protections.size == changes.size && flows.size == cashFlows.size
        ) return this
        return copy(
            exit = closing, tabs = visibleTabs, changes = protections, cashFlows = flows,
            exitReason = exitReason.takeIf { closing != null }, reportedNet = reportedNet.takeIf { closing != null },
        )
    }

    internal inline fun levels(mark: Double, use: (Double) -> Unit) {
        use(entry.price)
        use(exit?.price ?: mark)
        stop?.let(use)
        target?.let(use)
        for (p in changes) { p.stop?.let(use); p.target?.let(use) }
    }
}

/**
 * Aggregate of trades that occupy a small horizontal area. Zooming in reveals individual boxes.
 * @property first First entry bar.
 * @property last Last exit bar.
 * @property low Lowest price, including risk levels.
 * @property high Highest price, including targets.
 * @property count Number of fully visible, closed positions.
 * @property net Sum of net outcomes.
 */
public data class TradeCluster(
    public val first: Int, public val last: Int,
    public val low: Double, public val high: Double, public val count: Int, public val net: Double,
)

/**
 * Indexed, immutable snapshot for efficient panning across long trade logs.
 * Orders entries by bar, tracks maximum end time for overlapping positions, and combines subpixel
 * trades into summaries. Construct once, outside composition, for large datasets.
 */
public class TradeBook(trades: List<Trade>) {
    private val sorted = trades.sortedBy { it.entry.bar }
    private val byId = sorted.associateBy(Trade::id)
    private val tree = arrayOfNulls<TradeCluster>(sorted.size * 4)

    init {
        require(byId.size == sorted.size) { "Duplicate trade identifier" }
        if (sorted.isNotEmpty()) build(1, 0, sorted.size)
    }

    /** Number of open and closed positions. */
    public val size: Int get() = sorted.size

    /** Find a single position at a replay cursor, without revealing future events. */
    public fun find(id: String, revealed: Int): Trade? = byId[id]?.asOf(revealed)

    private fun build(node: Int, from: Int, until: Int): TradeCluster {
        val summary = if (from + 1 == until) {
            val item = sorted[from]
            var lo = item.entry.price
            var hi = lo
            item.levels(lo) { lo = min(lo, it); hi = max(hi, it) }
            TradeCluster(item.entry.bar, item.exit?.bar ?: Int.MAX_VALUE, lo, hi, 1, item.net(item.entry.price))
        } else {
            val mid = (from + until) ushr 1
            val l = build(node * 2, from, mid)
            val r = build(node * 2 + 1, mid, until)
            TradeCluster(l.first, max(l.last, r.last), min(l.low, r.low), max(l.high, r.high), l.count + r.count, l.net + r.net)
        }
        tree[node] = summary
        return summary
    }

    /**
     * Visit only positions intersecting [viewport]. Closed trades inside [clusterPixels] may be
     * reported as one [cluster]. Set [clusterPixels] to zero to enumerate every position.
     * Each [single] trade is redacted using [Trade.asOf] before it is delivered.
     */
    public fun visit(
        viewport: Viewport,
        clusterPixels: Float = 3f,
        cluster: (TradeCluster) -> Unit = {},
        single: (Trade) -> Unit,
    ) {
        require(clusterPixels >= 0f)
        if (sorted.isEmpty() || viewport.start == viewport.endExclusive) return
        fun query(node: Int, from: Int, until: Int) {
            val range = tree[node] ?: return
            if (range.first >= viewport.endExclusive || range.last < viewport.start) return
            if (range.count == 1) {
                sorted[from].asOf(viewport.revealed)?.let(single)
            } else if (range.first >= viewport.start && range.last < viewport.endExclusive &&
                (range.last.toDouble() - range.first + 1) * viewport.spacing <= clusterPixels
            ) {
                cluster(range)
            } else {
                val mid = (from + until) ushr 1
                query(node * 2, from, mid)
                query(node * 2 + 1, mid, until)
            }
        }
        query(1, 0, sorted.size)
    }
}
