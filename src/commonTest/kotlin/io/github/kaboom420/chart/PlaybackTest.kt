package io.github.kaboom420.chart

import kotlin.test.*

class PlaybackTest {
    @Test fun noWrapAtEitherEdge() {
        val p = BarReplay(17, 15, 350)
        p.play()
        p.tick()
        assertTrue(p.playing)
        p.tick()
        assertFalse(p.playing)
        p.tick()
        assertEquals(17, p.revealed)
        p.step(Int.MAX_VALUE)
        assertEquals(17, p.revealed)
        p.step(Int.MIN_VALUE)
        assertEquals(0, p.revealed)
        p.play()
        p.step(3)
        p.tick()
        assertEquals(3, p.revealed)
        p.speed(500)
        assertEquals(500, p.intervalMillis)
        assertFailsWith<IllegalArgumentException> { p.speed(0) }
        assertFailsWith<IllegalArgumentException> { p.seek(30) }
    }

    @Test fun staleAndFutureDataStayHidden() {
        val info = listOf(Observation(2, 10.0), Observation(2, 11.0), Observation(5, 99.0), Observation(50, 1e6))
        val exact = info.alignTo(8) { it.toLong() }
        val next = info.alignTo(8, 1) { it.toLong() }
        assertTrue(next[1].isNaN())
        assertEquals(11.0, exact[2])
        assertTrue(exact[3].isNaN())
        assertEquals(11.0, next[3])
        assertTrue(next[4].isNaN())
        assertEquals(99.0, next[6])
        val rebased = next.rebased(5)
        assertTrue(rebased[2].isNaN())
        assertEquals(100.0, rebased[6])
        assertTrue(rebased[7].isNaN())
        assertFailsWith<IllegalArgumentException> { info.reversed().alignTo(3) { 100L } }
        assertFailsWith<IllegalArgumentException> { info.alignTo(5) { -it.toLong() } }
        assertFailsWith<IllegalArgumentException> { next.rebased(4) }
    }

    @Test fun rolloverAlsoProjectsUndoAndRedo() {
        val bars = List(12) { Candle(it * 15L, 10.0, 12.0, 8.0, 11.0) }
        val state = ChartState()
        state.add(Drawing(Tool.HORIZONTAL, Anchor(0, 8.0)))
        state.add(Drawing(Tool.TREND, Anchor(4, 8.0), Anchor(7, 10.0)))
        state.add(Drawing(Tool.VERTICAL, Anchor(6, 9.0)))
        state.undo()
        state.show(3.75, 4.0)
        state.pin("18")
        state.rebase(PriceHistory(bars.take(9)), PriceHistory(bars.drop(3)))
        assertNull(state.pinnedTrade)
        assertEquals(0.75, state.left)
        assertEquals(1, state.drawings.single().start.bar)
        assertEquals(4, state.drawings.single().availableAt)
        state.redo()
        assertEquals(3, state.drawings.last().start.bar)
        state.undo()
        state.undo()
        assertTrue(state.drawings.isEmpty())
        assertFalse(state.canUndo)
    }

    @Test fun alertOnlyOnCrossing() {
        val p = LevelAlert(10.0)
        assertNull(p.observe(8.0))
        assertEquals(Crossing.UP, p.observe(10.0))
        assertNull(p.observe(10.0))
        assertNull(p.observe(11.0))
        assertEquals(Crossing.DOWN, p.observe(7.0))
        assertNull(p.observe(Double.NaN))
        assertNull(p.observe(11.0))
        p.reset()
        assertNull(p.observe(9.0))
        assertEquals(10.0, p.guide().value)
    }
}
