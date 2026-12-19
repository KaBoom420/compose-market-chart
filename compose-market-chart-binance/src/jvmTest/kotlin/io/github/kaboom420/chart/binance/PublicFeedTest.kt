package io.github.kaboom420.chart.binance

import io.github.kaboom420.chart.installedStudies
import io.github.kaboom420.indicators.Studies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PublicFeedTest {
    @Test fun discoversProvider() {
        assertEquals(Studies.all, installedStudies()?.all)
    }

    /** Opt in with RUN_PUBLIC_FEED=true. No exchange keys are used. */
    @Test fun snapshotThenPublicWebSocket() {
        assumeTrue(System.getenv("RUN_PUBLIC_FEED") == "true")
        val data = LiveHistory()
        var received = 0
        runBlocking {
            withTimeout(60_000) {
                BinancePublicFeed().observe(MarketRequest()).first { update ->
                    val series = data.accept(update)
                    when (update) {
                        is QuoteUpdate.Snapshot -> {
                            assertTrue(series.size >= 450)
                            println("Snapshot ${series.size} bars")
                        }
                        is QuoteUpdate.Tick -> {
                            assertEquals(series[series.size - 1], update.bar)
                            received++
                        }
                        is QuoteUpdate.Retrying -> println("Retry ${update.seconds}")
                    }
                    received == 3
                }
            }
        }
        assertEquals(3, received)
        println("Received $received live public updates")
    }
}
