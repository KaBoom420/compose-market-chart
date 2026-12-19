package io.github.kaboom420.chart

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FootprintTest {
    @Test fun profileAndFootprintMatchRevealedPrints() {
        val rng = Random(78)
        val cells = List(4809) {
            VolumeCell(rng.nextInt(346), rng.nextInt(101, 140).toDouble(), rng.nextInt(17).toDouble(), rng.nextInt(1, 23).toDouble())
        }
        val index = VolumeAtPrice(cells, 1.0)
        repeat(40) {
            val revealed = rng.nextInt(0, 360)
            val view = Viewport(rng.nextDouble(0.0, 240.0), rng.nextDouble(8.0, 188.0), 800f, revealed)
            val visible = cells.filter { it.bar in view.start until view.endExclusive && it.price in 109.0..132.0 }
            fun expected(group: List<VolumeCell>) =
                VolumeLevel(group.first().price, group.sumOf { it.buy }, group.sumOf { it.sell })
            val rows = visible.groupBy { it.price }.values.map(::expected).sortedBy { it.price }
            assertEquals(rows, index.profile(view, 109.0, 132.0))
            val byBar = visible.groupBy { it.bar to it.price }.mapValues { expected(it.value) }.toMutableMap()
            index.forEachCell(view, 109.0, 132.0) { bar, level ->
                assertEquals(byBar.remove(bar to level.price), level)
                assertTrue(bar < revealed)
            }
            assertTrue(byBar.isEmpty())
        }
    }

    @Test fun binningAndOutOfBounds() {
        val index = VolumeAtPrice(listOf(
            VolumeCell(5, 1.24, 1.5, 0.0), VolumeCell(5, 1.25, 0.0, 2.25),
            VolumeCell(6, 1.26, 6.0, 2.0), VolumeCell(7, 1.5, 1e9, 0.0),
        ), 0.5)
        val view = Viewport(0.0, 100.0, 300f, 7)
        val profile = index.profile(view)
        assertEquals(listOf(VolumeLevel(1.0, 1.5, 2.25), VolumeLevel(1.5, 6.0, 2.0)), profile)
        assertEquals(-0.75, profile[0].delta)
        assertEquals(8.0, profile[1].total)
        assertFailsWith<IllegalArgumentException> { VolumeAtPrice(emptyList(), 0.0) }
        assertFailsWith<IllegalArgumentException> { VolumeCell(0, 10.0, 0.0, -1.0) }
        assertFailsWith<IllegalArgumentException> { index.profile(view, 100.0, 50.0) }
    }
}
