package io.github.kaboom420.chart.binance

import io.github.kaboom420.binance.BinanceClient
import io.github.kaboom420.binance.Interval
import io.github.kaboom420.binance.Symbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Opt in with RUN_PUBLIC_FEED=true. These calls use the browser's real cross-origin policy. */
class PublicBrowserTest {
    @Test fun publicRest() = runTest(timeout = 35.seconds) {
        withContext(Dispatchers.Default) {
            val client = BinanceClient()
            try {
                val bars = withTimeout(25_000) {
                    client.usdFutures.market.candles(Symbol("BTCUSDT"), Interval.M15, 5).data
                }
                assertEquals(5, bars.size)
                println("Browser REST: ${bars.size} bars")
            } finally { client.close() }
        }
    }

    @Test fun publicWebSocket() = runTest(timeout = 35.seconds) {
        withContext(Dispatchers.Default) {
            val client = BinanceClient()
            try {
                val update = withTimeout(25_000) {
                    client.usdFutures.streams.candles(Symbol("BTCUSDT"), Interval.M15).first()
                }
                assertTrue(update.candle.close.text.toDouble() > 0.0)
                println("Browser WS: ${update.eventTime}")
            } finally { client.close() }
        }
    }

    @Test fun completeLiveChartFeed() = runTest(timeout = 40.seconds) {
        withContext(Dispatchers.Default) {
            val data = LiveHistory()
            val latest = withTimeout(30_000) {
                BinancePublicFeed().observe(MarketRequest()).first { event ->
                    data.accept(event)
                    event !is QuoteUpdate.Snapshot
                }
            }
            assertTrue(latest is QuoteUpdate.Tick, "Expected a tick, got $latest")
            assertEquals(latest.bar, data.history[data.history.size - 1])
            println("Browser feed: ${data.history.size} bars, end ${latest.bar.time}")
        }
    }
}
