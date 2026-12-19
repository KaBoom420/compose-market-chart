package io.github.kaboom420.chart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LongHistoryTest {
    @Test fun fourYearsMinuteSeriesOnlyDispatchVisibleTiles() {
        val size = 2_103_840
        var reads = 0
        val history = PriceHistory(candleSource(size) { i ->
            reads++
            val p = 100.0 + i % 20
            Candle(i * 60000L, p, p + 0.5, p - 0.5, p, 1.0)
        })
        reads = 0
        var visible = 0
        history.visit(Viewport(998103.125, 140.3, 1440f, size)) { _, _, _ -> visible++ }
        assertEquals(141, visible)
        assertEquals(141, reads)
        for (width in listOf(300, 1440, 3840)) {
            reads = 0
            var count = 0
            var volume = 0.0
            history.visit(Viewport(0.0, size.toDouble(), width.toFloat(), size)) { _, _, b ->
                count++
                volume += b.volume
            }
            assertTrue(count < width * 1.25 + 64, "tiles = $count")
            assertEquals(size.toDouble(), volume)
            assertTrue(reads < 16)
        }
    }
}
