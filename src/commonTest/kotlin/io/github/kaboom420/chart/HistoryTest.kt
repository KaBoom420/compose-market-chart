package io.github.kaboom420.chart

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HistoryTest {
    private fun candle(i: Int): Candle {
        val p = (i % 173).toDouble()
        return Candle(i.toLong() * 60000, p, p + 1, p - 2, p + 0.5, 0.5 * (i % 29))
    }

    @Test fun immutableStudySnapshotBorrowsColumnsWithoutReadingRows() = runTest {
        var reads = 0
        val source = immutableCandleSource(20_000) { i -> reads++; candle(i) }
        val history = PriceHistory(source)
        reads = 0
        val input = StudySnapshot(history)
        assertSame(source, input.bars())
        assertEquals(0, reads)
        assertEquals(candle(101), input.bars()[101])
        assertEquals(1, reads)
    }

    @Test fun studiesShareOneStableSnapshotOfMutableBars() = runTest {
        val rows = MutableList(8_200, ::candle)
        var reads = 0
        val history = PriceHistory(candleSource(rows.size) { i -> reads++; rows[i] })
        reads = 0
        val input = StudySnapshot(history)
        val a = async { input.bars() }
        val b = async { input.bars() }
        val captured = a.await()
        assertSame(captured, b.await())
        assertEquals(rows.size, reads)
        val old = rows.last()
        rows[rows.lastIndex] = candle(rows.size)
        history.refreshTail()
        assertEquals(old, captured[rows.lastIndex])
        assertFailsWith<CancellationException> { input.bars() }
        assertEquals(rows.last(), StudySnapshot(history).bars()[rows.lastIndex])
    }

    @Test fun refreshDuringCaptureCannotPublishAMixedSnapshot() = runTest {
        val rows = MutableList(5_000, ::candle)
        val history = PriceHistory(rows)
        val snapshot = StudySnapshot(history)
        val pending = async { snapshot.bars() }
        yield()
        rows.subList(12, rows.size).clear()
        history.refreshTail(12)
        assertFailsWith<CancellationException> { pending.await() }
        assertEquals(12, StudySnapshot(history).bars().size)
    }

    @Test fun outOfOrderTimeIsRejectedAtEveryIndexBoundary() {
        for (size in listOf(3, 7, 8, 9, 16, 63, 64, 65, 73)) {
            for (bad in 1 until size) {
                val rows = MutableList(size, ::candle)
                val original = rows[bad]
                rows[bad] = original.copy(time = rows[bad - 1].time - 1)
                assertFailsWith<IllegalArgumentException> { PriceHistory(rows) }
                rows[bad] = original.copy(time = rows[bad - 1].time)
                val index = PriceHistory(rows)
                assertEquals(bad - 1, index.lowerBound(rows[bad].time))
                rows[bad] = original.copy(time = rows[bad - 1].time - 1)
                assertFailsWith<IllegalArgumentException> { index.refreshTail(bad) }
            }
        }
    }

    @Test fun heikinAshiMatchesSequentialCandlesUnderPanningAndRevisions() {
        val rows = MutableList(5, ::candle)
        val history = PriceHistory(rows)
        val random = Random(213)
        fun validate() {
            var next = (rows.first().open + rows.first().close) / 2
            val expected = rows.map { b ->
                val open = next
                val close = (b.open + b.high + b.low + b.close) / 4
                next = (open + close) / 2
                b.copy(open = open, high = maxOf(b.high, open), low = minOf(b.low, open), close = close)
            }
            for (i in rows.indices) assertEquals(expected[i], history.heikinAshi(i))
            repeat(60) {
                val a = random.nextInt(rows.size)
                val z = random.nextInt(a + 1, rows.size + 1)
                val sample = expected.subList(a, z)
                assertEquals(PriceHistory(sample).aggregate(0, sample.size), history.heikinAshi(a, z))
            }
        }
        validate()
        rows.addAll(List(340) { candle(it + 5) })
        history.refreshTail(5)
        validate()
        rows[7] = rows[7].copy(high = 90.0)
        history.refreshTail(7)
        validate()
        rows.subList(19, rows.size).clear()
        history.refreshTail(19)
        validate()
    }

    @Test fun earliestChangeSurvivesSkippedRevisions() {
        val rows = MutableList(30, ::candle)
        val history = PriceHistory(rows)
        val seen = history.revision
        rows[29] = rows[29].copy(close = rows[29].low)
        history.refreshTail(29)
        rows.add(candle(30))
        history.refreshTail(30)
        // A reader that skipped both refreshes still learns that bar 29 changed.
        assertEquals(29, history.changedSince(seen))
        assertEquals(30, history.changedSince(seen + 1))
        repeat(70) { history.refreshTail(30) }
        assertNull(history.changedSince(seen))
    }

    @Test fun queriesAndClippedTilesMatchNaiveScans() {
        val bars = List(9913, ::candle)
        val history = PriceHistory(bars)
        val random = Random(31)
        repeat(150) {
            val a = random.nextInt(bars.size)
            val b = random.nextInt(a + 1, bars.size + 1)
            val expected = bars.subList(a, b)
            val c = history.aggregate(a, b)
            assertEquals(expected.first().open, c.open)
            assertEquals(expected.last().close, c.close)
            assertEquals(expected.maxOf(Candle::high), c.high)
            assertEquals(expected.minOf(Candle::low), c.low)
            assertEquals(expected.sumOf(Candle::volume), c.volume)
            val view = Viewport(a.toDouble(), b - a.toDouble(), 121f, b)
            var cursor = a
            history.visit(view) { lo, hi, tile ->
                assertEquals(cursor, lo)
                assertEquals(history.aggregate(lo, hi), tile)
                cursor = hi
            }
            assertEquals(b, cursor)
        }
    }

    @Test fun replayNeverShowsLaterExtremesOrEarlierVolume() {
        val data = List(4100) { i ->
            val extreme = i == 4095 || i < 10
            Candle(i.toLong(), 1.0, if (extreme) 1e9 else 2.0, 0.0, 2.0, if (extreme) 1e6 else 1.0)
        }
        val view = Viewport(10.0, 5000.0, 10f, 4095)
        val candles = PriceHistory(data)
        val indicator = Samples(data.size) { data[it].high }
        var volume = 0.0
        candles.visit(view) { _, end, bar ->
            assertTrue(end <= 4095)
            assertEquals(2.0, bar.high)
            volume += bar.volume
        }
        assertEquals(4085.0, volume)
        assertEquals(2.0..2.0, indicator.range(view))
        assertEquals(4095, candles.lowerBound(4096, 4095))
        assertEquals(0, candles.lowerBound(-1))
        assertEquals(4100, candles.lowerBound(4100))
        assertEquals(33, candles.lowerBound(33))
    }

    @Test fun liveReplaceAppendAndTruncateTouchOnlyChangedRows() {
        var calls = 0
        val rows = MutableList(8192, ::candle)
        val source = object : CandleSource {
            override val size: Int get() = rows.size
            override fun get(index: Int): Candle = rows[index].also { calls++ }
        }
        val index = PriceHistory(source)
        val indicator = Samples(rows.size) { rows[it].high }
        val view = Viewport(0.0, rows.size.toDouble(), 61f, rows.size)
        rows[8191] = rows[8191].copy(high = 1e6)
        calls = 0
        index.refreshTail()
        indicator.refreshTail(8191)
        assertTrue(calls <= 12, "reads = $calls")
        assertEquals(1e6, index.aggregate(0, rows.size).high)
        assertEquals(1e6, indicator.range(view)?.endInclusive)
        rows.add(candle(rows.size))
        index.refreshTail(8192)
        assertEquals(8193, index.size)
        rows.subList(4, rows.size).clear()
        index.refreshTail(4)
        indicator.refreshTail(4, rows.size)
        assertEquals(4, index.size)
        assertEquals(4.0, index.aggregate(0, 4).high)
        assertEquals(4.0, indicator.range(view)?.endInclusive)
        assertFailsWith<IllegalArgumentException> { index.refreshTail(5) }
    }

    @Test fun samplesKeepExtremaAndGaps() {
        val values = DoubleArray(10003) {
            when {
                it < 2113 -> Double.NaN
                it == 4901 -> -99.0
                it == 4909 -> 500.0
                else -> (it % 29).toDouble()
            }
        }
        val s = Samples(values)
        assertNull(s.range(Viewport(50.0, 1900.0, 77f, values.size)))
        val view = Viewport(1000.0, 9050.0, 150f, values.size)
        assertEquals(-99.0..500.0, s.range(view))
        var previous = 1000
        var maxAt = -1
        s.visit(view) { start, end, t ->
            assertEquals(start, previous)
            previous = end
            val subset = values.slice(start until end).filter(Double::isFinite)
            assertEquals(subset.minOrNull() ?: Double.NaN, t.low)
            assertEquals(subset.maxOrNull() ?: Double.NaN, t.high)
            assertEquals(subset.size < end - start, t.hasGap)
            if (t.high == 500.0) maxAt = t.highIndex
        }
        assertEquals(4909, maxAt)
        assertEquals(values.size, previous)
    }

    @Test fun zoomKeepsCursorOverSameTimeAndAllowsPreciseSelection() {
        val view = Viewport(2099999.124, 177.25, 1440f, 2103840)
        val z = view.zoom(1.7, 733f)
        assertTrue(abs(view.x(2100089) - 733f - (z.x(2100089) - 733f) / 1.7) < 0.001)
        assertEquals(view.indexAt(733f), z.indexAt(733f))
        val moved = z.drag(2f)
        assertEquals(z.x(2100010) + 2f, moved.x(2100010), 0.001f)
        assertNull(view.indexAt(-1f))
        assertNull(view.indexAt(1440f))
        assertNull(Viewport(0.0, 12.0, 90f, 0).nearest(10f))
        assertEquals(0.0, view.drag(1e9f).bounded().left)
        val home = view.drag(-1e9f).bounded()
        assertEquals(2103840.0, home.left + home.bars)
    }

    @Test fun emptyDataCanBeDrawn() {
        val source = PriceHistory(emptyList())
        val view = Viewport(0.0, 20.0, 120f, 0)
        source.visit(view) { _, _, _ -> error("empty") }
        assertNull(Samples(DoubleArray(0)).range(view))
        assertEquals(0, source.lowerBound(123))
    }
}
