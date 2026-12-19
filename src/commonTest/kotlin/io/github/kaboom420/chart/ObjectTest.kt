package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import kotlin.test.*

/** Hit tests operate in the chart's physical coordinates on every target. */
class ObjectTest {
    private val source = PriceHistory(List(100) { Candle(it * 60_000L, 100.0, 110.0, 90.0, 100.0, 1.0) })
    private val style = ChartOptions(priceRange = 20.0..180.0)
    private val state = ChartState(initialBars = 100.0).apply { show(0.0, 100.0) }
    private val frame = frame(source, state, 1000f, 600f, 1f, style, 100, emptyList(), emptyList(), null)
    private val a = Anchor(20, 80.0)
    private val b = Anchor(60, 120.0)
    private fun p(bar: Int, price: Double) = frame.point(Anchor(bar, price))

    @Test fun everyDrawingCanBeSelectedDeletedAndRestored() {
        for (tool in Tool.entries.filter { it != Tool.CURSOR && it != Tool.ERASER }) {
            val item = Drawing(tool, a, if (tool.single()) a else b, channelOffset = 10.0, label = "Cap")
            state.add(item)
            val point = when (tool) {
                Tool.TIME_ZONES, Tool.VERTICAL -> p(20, 135.0)
                Tool.HORIZONTAL, Tool.HORIZONTAL_RAY, Tool.CROSS -> p(39, 80.0)
                Tool.TEXT -> frame.point(a) + Offset(16f, 0f)
                Tool.CHANNEL -> p(40, 110.0)
                Tool.EXTENSION -> p(40, 144.72)
                else -> p(40, 100.0)
            }
            assertEquals(0, frame.drawingAt(state, point), tool.name)
            state.selectDrawing(0)
            assertNotNull(state.selectionName)
            assertTrue(state.deleteSelection())
            assertFalse(state.deleteSelection())
            assertTrue(state.drawings.isEmpty())
            state.undo()
            assertEquals(listOf(item), state.drawings)
            state.redo()
            assertTrue(state.drawings.isEmpty())
        }
    }

    @Test fun areasYieldToInnerLinesAndNeverStealPanning() {
        state.add(Drawing(Tool.HORIZONTAL, Anchor(15, 105.0)))
        state.add(Drawing(Tool.RECTANGLE, a, b))
        assertEquals(0, frame.drawingAt(state, p(34, 105.0)))
        assertEquals(1, frame.drawingAt(state, p(33, 95.0)))
        assertNull(frame.drawingAt(state, p(33, 95.0), drag = true))
        state.selectDrawing(1)
        assertEquals(1, frame.drawingAt(state, p(33, 95.0), drag = true))
        state.clearSelection()
        assertFalse(state.deleteSelection())
    }

    @Test fun projectedAndSecondaryLinesAreAlsoInteractive() {
        state.add(Drawing(Tool.TIME_ZONES, Anchor(5, 95.0), Anchor(15, 115.0)))
        assertEquals(0, frame.drawingAt(state, p(85, 140.0)))
        assertNull(frame.drawingAt(state, p(10, 105.0)))
        state.add(Drawing(Tool.CHANNEL, a, b, channelOffset = 20.0))
        assertEquals(1, frame.drawingAt(state, p(40, 120.0)))
        assertEquals(1, frame.drawingAt(state, p(40, 110.0)))
        state.add(Drawing(Tool.EXTENSION, a, b))
        assertEquals(2, frame.drawingAt(state, p(40, 160.0)))
    }

    @Test fun protectedAndUnrevealedObjectsDoNotReceiveClicks() {
        state.add(Drawing(Tool.MEASURE, a, b, locked = true))
        assertNull(frame.drawingAt(state, p(36, 90.0)))
        assertFailsWith<IllegalArgumentException> { state.selectDrawing(0) }
        state.add(Drawing(Tool.MEASURE, a, b, availableAt = 100))
        assertNull(frame.drawingAt(state, p(36, 90.0)))
        state.clearHistory()
        assertFalse(state.canUndo)
        assertEquals(2, state.drawings.size)
    }

    @Test fun studyChangesAndShapesShareOneTimeline() {
        val x = ChartStudy("one", "RSI")
        val y = ChartStudy("two", "RSI")
        val owner = ChartControls(library = null, studies = listOf(x, y))
        state.editStudies(owner) { toggle(x.key); move(y.key, 0) }
        state.add(Drawing(Tool.MEASURE, a, b))
        state.selectStudy(owner, y.key)
        assertEquals(y, state.selectedStudy)
        assertTrue(state.deleteSelection())
        assertEquals(listOf(x.copy(visible = false)), owner.studies)
        state.undo()
        assertEquals(listOf(y, x.copy(visible = false)), owner.studies)
        state.undo()
        assertTrue(state.drawings.isEmpty())
        state.undo()
        assertEquals(listOf(x, y), owner.studies)
        assertFalse(state.canUndo)
        repeat(3) { state.redo() }
        assertEquals(listOf(x.copy(visible = false)), owner.studies)
        assertEquals(Tool.MEASURE, state.drawings.single().tool)
        state.undo()
        state.add(Drawing(Tool.TREND, a, b))
        assertFalse(state.canRedo)
    }

    @Test fun aFailedStudyEditRollsBackAndAnExternalChangeIsNeverUndone() {
        val owner = ChartControls(library = null, studies = listOf(ChartStudy("one", "X")))
        assertFailsWith<IllegalArgumentException> {
            state.editStudies(owner) { remove("one"); add("Unavailable") }
        }
        assertEquals(1, owner.studies.size)
        assertFalse(state.canUndo)
        state.editStudies(owner) { toggle("one") }
        owner.remove("one")
        state.undo()
        assertTrue(owner.studies.isEmpty())
    }
}
