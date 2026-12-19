package io.github.kaboom420.chart.binance

import io.github.kaboom420.binance.Candle
import io.github.kaboom420.binance.Decimal
import io.github.kaboom420.binance.Interval
import io.github.kaboom420.indicators.Studies
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FeedTest {
    private fun row(i: Long, count: Long = 1, close: String = "100") =
        Candle(i * 60_000, (i + 1) * 60_000 - 1, Decimal("100"), Decimal("110"), Decimal("90"), Decimal(close),
            Decimal("11.2"), Decimal("1120.54"), count, Decimal("4.1"), Decimal("410"))

    @Test fun noSettingsRequired() {
        assertEquals("BTCUSDT", MarketRequest().symbol)
        assertEquals(Interval.M15, MarketRequest().interval)
        assertTrue(Studies.all.size >= 100)
    }

    @Test fun replacementAndFinalizationDoNotDoubleCount() {
        val join = Stitch()
        val data = LiveHistory()
        val history = data.accept(join.snapshot(listOf(row(1), row(2))))
        val update = assertNotNull(join.tick(row(2, 4, "102"), 20, false))
        assertSame(history, data.accept(update))
        assertEquals(2, history.size)
        assertEquals(102.0, history[1].close)
        assertEquals(11.2, history[1].volume)
        assertEquals(1120.54, history[1].turnover)
        assertEquals(4.1, history[1].buyVolume)
        assertEquals(1, history.tickDirection)
        assertNull(join.tick(row(2, 3), 22, false))
        assertNull(join.tick(row(2, 5), 19, false))
        data.accept(assertNotNull(join.tick(row(2, 6, "101"), 23, true)))
        assertEquals(-1, history.tickDirection)
        assertNull(join.tick(row(2, 7), 24, true))
        data.accept(assertNotNull(join.tick(row(3, 1, "101"), 25, false)))
        assertEquals(3, history.size)
        assertEquals(-1, history.tickDirection)
    }

    @Test fun gapsTriggerResynchronizationBeforeNewData() {
        val s = Stitch()
        assertFailsWith<IllegalArgumentException> { s.snapshot(listOf(row(1), row(3))) }
        s.snapshot(listOf(row(2)))
        assertFailsWith<IllegalStateException> { s.tick(row(3), 3, false) }
        s.tick(row(2), 4, true)
        assertFailsWith<IllegalStateException> { s.tick(row(4), 5, false) }
        s.snapshot(listOf(row(3), row(4)))
        assertNotNull(s.tick(row(4), 7, false))
    }

    @Test fun aMissedFinalFrameNeedsOnlyThatCandle() {
        val s = Stitch()
        s.snapshot(listOf(row(1), row(2, 3)))
        assertTrue(s.missingClose(row(3)))
        assertFalse(s.missingClose(row(4)))
        assertNotNull(s.tick(row(2, 5), 10, true))
        assertFalse(s.missingClose(row(3)))
        assertNotNull(s.tick(row(3), 10, false))
    }

    @Test fun badSnapshotLeavesTheCurrentStreamUsable() {
        val join = Stitch()
        val data = LiveHistory()
        val current = data.accept(join.snapshot(listOf(row(1), row(2))))
        val rejected = QuoteUpdate.Snapshot(listOf(row(6), row(5)).map { it.toChartCandle() })
        assertFailsWith<IllegalArgumentException> { data.accept(rejected) }
        val tick = assertNotNull(join.tick(row(2, 4, "102"), 20, false))
        assertSame(current, data.accept(tick))
        assertEquals(102.0, current[1].close)
    }

    @Test fun evictionProducesANewIndex() {
        val data = LiveHistory(2)
        val initial = data.accept(QuoteUpdate.Snapshot(listOf(row(1), row(2)).map { it.toChartCandle() }))
        val current = data.accept(QuoteUpdate.Tick(row(3).toChartCandle(), true))
        assertEquals(60_000L, initial[0].time)
        assertEquals(120_000L, current[0].time)
        assertEquals(2, current.size)
    }
}
