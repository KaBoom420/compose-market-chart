package io.github.kaboom420.chart.binance

import io.github.kaboom420.chart.Candle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BackoffTest {
    private val tick = QuoteUpdate.Tick(Candle(0, 1.0, 1.0, 1.0, 1.0, 1.0), false)

    @Test fun consecutiveFailuresGrowTheDelay() = runTest {
        val waits = flow<QuoteUpdate> { error("No recent updates") }
            .retryWithBackoff(testScheduler.timeSource)
            .filterIsInstance<QuoteUpdate.Retrying>()
            .map { it.seconds }
            .take(7)
            .toList()
        assertEquals(listOf(1, 2, 4, 8, 16, 30, 30), waits)
    }

    @Test fun stableConnectionRestartsTheBackoff() = runTest {
        var connection = 0
        val waits = flow {
            connection++
            if (connection == 3) {
                emit(tick)
                delay(STABLE_FEED)
                emit(tick)
            }
            error("No recent updates")
        }
            .retryWithBackoff(testScheduler.timeSource)
            .filterIsInstance<QuoteUpdate.Retrying>()
            .map { it.seconds }
            .take(4)
            .toList()
        assertEquals(listOf(1, 2, 1, 2), waits)
    }
}
