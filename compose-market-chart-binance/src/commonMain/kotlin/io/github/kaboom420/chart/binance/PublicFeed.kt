package io.github.kaboom420.chart.binance

import io.github.kaboom420.binance.BinanceClient
import io.github.kaboom420.binance.Candle as ExchangeCandle
import io.github.kaboom420.binance.Interval
import io.github.kaboom420.binance.Symbol
import io.github.kaboom420.chart.Candle
import io.github.kaboom420.chart.PriceHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Initial REST window and subsequent candlestick subscription.
 * @property symbol Binance USDⓈ-M symbol, for example BTCUSDT.
 * @property interval Exchange candlestick interval.
 * @property limit Requested initial number of bars, from 1 through 1500.
 */
public data class MarketRequest(
    public val symbol: String = "BTCUSDT",
    public val interval: Interval = Interval.M15,
    public val limit: Int = 499,
) {
    init { require(limit in 1..1500); Symbol(symbol) }
}

/** Price feed messages. Updates use the complete cumulative candle, never a volume increment. */
public sealed interface QuoteUpdate {
    /**
     * Replace the local series, normally after initial load or gap recovery.
     * @property bars Ordered, contiguous, nonempty candles.
     */
    public data class Snapshot(public val bars: List<Candle>) : QuoteUpdate {
        init { require(bars.isNotEmpty()) }
    }

    /**
     * Append a new interval or replace the most recent candle in place.
     * @property bar Complete OHLCV values as of the exchange event.
     * @property closed True on the exchange's final update for this interval.
     */
    public data class Tick(public val bar: Candle, public val closed: Boolean) : QuoteUpdate

    /**
     * Connection is not fresh. The last visible price may be stale.
     * @property seconds Retry delay, in whole seconds.
     * @property reason Display-safe reason without response bodies, credentials or URLs.
     */
    public data class Retrying(public val seconds: Int, public val reason: String) : QuoteUpdate
}

/** Replace the default exchange with a replay, a database or any independent market source. */
public fun interface MarketFeed {
    /** Open a cold stream and release resources when the collector is cancelled. */
    public fun observe(request: MarketRequest): Flow<QuoteUpdate>
}

/**
 * Convert exchange decimals to visualization doubles. Preserve exchange decimals for
 * order calculations in the calling application. Expects base volume and quote turnover.
 */
public fun ExchangeCandle.toChartCandle(): Candle = Candle(
    openTime, open.text.toDouble(), high.text.toDouble(), low.text.toDouble(),
    close.text.toDouble(), volume.text.toDouble(), turnover.text.toDouble(), takerBuyVolume.text.toDouble(),
)

internal class Stitch {
    private var last: ExchangeCandle? = null
    private var closed = false
    private var event = Long.MIN_VALUE

    fun snapshot(bars: List<ExchangeCandle>): QuoteUpdate.Snapshot {
        require(bars.isNotEmpty()) { "Empty price history" }
        for (i in bars.indices) {
            require(bars[i].closeTime >= bars[i].openTime)
            if (i > 0) require(bars[i - 1].closeTime + 1 == bars[i].openTime) { "Gap in price history" }
        }
        last = bars.last()
        closed = false
        event = Long.MIN_VALUE
        return QuoteUpdate.Snapshot(bars.map(ExchangeCandle::toChartCandle))
    }

    /** True when [next] opens the following candle and the final frame of the current one was never seen. */
    fun missingClose(next: ExchangeCandle): Boolean {
        val old = last ?: return false
        return !closed && old.closeTime + 1 == next.openTime
    }

    fun tick(next: ExchangeCandle, at: Long, final: Boolean): QuoteUpdate.Tick? {
        val old = checkNotNull(last)
        if (at < event || next.openTime < old.openTime) return null
        if (next.openTime == old.openTime) {
            if (closed || next.trades < old.trades) return null
            require(next.closeTime == old.closeTime) { "Inconsistent candle duration" }
        } else {
            check(closed && old.closeTime + 1 == next.openTime) { "Resnapshot required" }
        }
        last = next
        closed = final
        event = at
        return QuoteUpdate.Tick(next.toChartCandle(), final)
    }
}

/**
 * Keyless, public USDⓈ-M REST and WebSocket feed. One missing close triggers a two-bar
 * [REST request](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data#kline-candlestick-data).
 * A longer gap or a stalled socket requires a fresh snapshot. No account access or orders.
 *
 * [Binance public market data](https://developers.binance.com/en/docs/products/derivatives-trading-usds-futures/general-info)
 *
 * @param staleMillis Time without a stream message before resynchronization.
 */
public class BinancePublicFeed(private val staleMillis: Long = 30_000L) : MarketFeed {
    init { require(staleMillis >= 1_000L) }

    /** Subscribe to public candles with capped retries and explicit stale status. */
    override fun observe(request: MarketRequest): Flow<QuoteUpdate> = flow<QuoteUpdate> {
        BinanceClient().use { client ->
            val futures = client.usdFutures
            val symbol = Symbol(request.symbol.uppercase())
            val stitch = Stitch()
            val bars = futures.market.candles(symbol, request.interval, request.limit).data
            emit(stitch.snapshot(bars))
            coroutineScope {
                val updates = futures.streams.candles(symbol, request.interval).produceIn(this)
                try {
                    while (true) {
                        val update = withTimeoutOrNull(staleMillis) { updates.receiveCatching().getOrThrow() }
                            ?: error("No recent updates")
                        if (stitch.missingClose(update.candle)) {
                            // The snapshot ended on a candle whose final frame we never received, for example
                            // at a candle boundary. Fetch that one candle instead of a full resynchronization.
                            futures.market.candles(symbol, request.interval, 2).data
                                .firstOrNull { it.closeTime + 1 == update.candle.openTime }
                                ?.let { stitch.tick(it, update.eventTime, true)?.let { tick -> emit(tick) } }
                        }
                        stitch.tick(update.candle, update.eventTime, update.closed)?.let { emit(it) }
                    }
                } finally {
                    updates.cancel()
                }
            }
        }
    }.retryWithBackoff()
}

// A subscription that has delivered ticks for this long is treated as healthy again.
internal val STABLE_FEED: Duration = 60.seconds

/**
 * Retry with exponential backoff capped at 30 seconds. The step counts consecutive failures
 * and starts again from one second once a connection has stayed up for [STABLE_FEED].
 */
internal fun Flow<QuoteUpdate>.retryWithBackoff(clock: TimeSource = TimeSource.Monotonic): Flow<QuoteUpdate> = flow {
    var failures = 0
    var connected = clock.markNow()
    val attempts = onStart { connected = clock.markNow() }
        .onEach { if (failures > 0 && it is QuoteUpdate.Tick && connected.elapsedNow() >= STABLE_FEED) failures = 0 }
        .retryWhen { failure, _ ->
            if (failure is CancellationException || failure !is Exception) return@retryWhen false
            val seconds = minOf(30, 1 shl minOf(failures, 5))
            failures++
            emit(QuoteUpdate.Retrying(seconds, if (failure is IllegalStateException) "Resynchronizing" else "Data unavailable"))
            delay(seconds * 1_000L)
            true
        }
    emitAll(attempts)
}

/**
 * Single-owner rolling chart buffer for a live feed. Snapshot replacement and capacity eviction
 * produce a new [history]. Existing historical indices stay immutable on those transitions.
 *
 * @param capacity Maximum bars retained by the live buffer. Historical [PriceHistory] has no such limit.
 */
public class LiveHistory(private val capacity: Int = 20_000) {
    init { require(capacity >= 1) }
    private var rows = mutableListOf<Candle>()

    /** Current indexed chart source. */
    public var history: PriceHistory = PriceHistory(rows)
        private set

    /** Apply a snapshot or an incremental update and return the current index. */
    public fun accept(update: QuoteUpdate): PriceHistory {
        when (update) {
            is QuoteUpdate.Snapshot -> {
                val replacement = update.bars.takeLast(capacity).toMutableList()
                for (i in 1 until replacement.size) require(replacement[i].time > replacement[i - 1].time)
                val indexed = PriceHistory(replacement)
                rows = replacement
                history = indexed
            }
            is QuoteUpdate.Tick -> {
                val b = update.bar
                val last = rows.lastOrNull()
                when {
                    last != null && b.time < last.time -> return history
                    last != null && b.time == last.time -> {
                        rows[rows.lastIndex] = b
                        history.refreshTail()
                    }
                    rows.size >= capacity -> {
                        rows = rows.drop(maxOf(1, capacity / 8)).toMutableList()
                        rows.add(b)
                        history = PriceHistory(rows)
                    }
                    else -> {
                        rows.add(b)
                        history.refreshTail(rows.lastIndex)
                    }
                }
            }
            is QuoteUpdate.Retrying -> Unit
        }
        return history
    }
}
