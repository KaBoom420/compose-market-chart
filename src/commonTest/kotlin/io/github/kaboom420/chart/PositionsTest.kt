package io.github.kaboom420.chart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionsTest {
    private val trade = Trade("alpha", Side.SHORT, Fill(5, 100.0, 0.1), Fill(11, 92.0, 0.09),
        size = 2.0, stop = 104.0, target = 92.0, exitReason = "Take profit",
        tabs = listOf(TradeTab("Entry", "Snapshot", availableAt = 5), TradeTab("Result", "Won")),
        changes = listOf(Protection(7, 100.0, 92.0), Protection(10, 98.0, 92.0)),
        cashFlows = listOf(CashFlow(8, 1.0), CashFlow(11, -0.5)))

    @Test fun noFutureDetailsInPositionInspector() {
        val book = TradeBook(listOf(trade))
        assertNull(book.find("alpha", 5))
        val atEntry = book.find("alpha", 6)!!
        assertEquals(1, atEntry.tabs.size)
        assertEquals(104.0, atEntry.activeStop)
        assertEquals(2.0, atEntry.rewardRisk)
        assertNull(atEntry.exit)
        assertNull(atEntry.exitReason)
        assertEquals(-0.1, atEntry.net(100.0))
        val middle = book.find("alpha", 9)!!
        assertEquals(100.0, middle.activeStop)
        assertEquals(10.9, middle.net(95.0), 1e-10)
        val closed = book.find("alpha", 12)!!
        assertEquals(2, closed.tabs.size)
        assertEquals(16.31, closed.net(1111.0), 1e-10)
        assertEquals("Take profit", closed.exitReason)
        assertNull(trade.copy(reportedNet = -15.0).asOf(6)?.reportedNet)
    }

    @Test fun longOpenPositionSpansWindowAndPartialTradeIsRedacted() {
        val open = Trade("beta", Side.LONG, Fill(1, 200.0))
        val book = TradeBook(listOf(trade, open))
        val result = mutableListOf<Trade>()
        book.visit(Viewport(6.0, 2000.0, 200f, 9), single = result::add)
        assertEquals(listOf("beta", "alpha"), result.map(Trade::id))
        assertTrue(result.all { it.exit == null })
        result.clear()
        book.visit(Viewport(12.0, 20.0, 400f, 22), single = result::add)
        assertEquals(listOf(open), result)
        assertFailsWith<IllegalArgumentException> { TradeBook(listOf(open, open)) }
    }

    @Test fun compressedTradesAreCountedExactlyOnce() {
        val count = 2048
        val book = TradeBook(List(count) {
            Trade(it.toString(), Side.LONG, Fill(it * 8, 2.0), Fill(it * 8 + 5, 4.0))
        })
        var calls = 0
        var total = 0
        var net = 0.0
        book.visit(Viewport(0.0, 16500.0, 150f, 16500), cluster = {
            calls++
            total += it.count
            net += it.net
        }) { calls++; total++; net += it.net(0.0) }
        assertEquals(count, total)
        assertEquals(count * 2.0, net)
        assertTrue(calls < 150)
        var singles = 0
        book.visit(Viewport(8000.0, 160.0, 1500f, 16500)) { singles++ }
        assertEquals(20, singles)
    }
}
