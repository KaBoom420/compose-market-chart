package io.github.kaboom420.chart

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/** Interactive pointer mode. Select a tool and supply one or two points on the plot. */
public enum class Tool {
    /** Select a position, pan or inspect the raw price at a bar. */
    CURSOR,
    /** Finite line between anchors. */
    TREND,
    /** Line extending along the second anchor and beyond. */
    RAY,
    /** Infinite extension in both directions. */
    EXTENDED,
    /** Horizontal price line. */
    HORIZONTAL,
    /** Horizontal ray starting at a selected bar. */
    HORIZONTAL_RAY,
    /** Vertical time line. */
    VERTICAL,
    /** Intersecting price and time guides. */
    CROSS,
    /** Two opposing corners. */
    RECTANGLE,
    /** Ellipse within the selected bounds. */
    ELLIPSE,
    /** Percentage, absolute price change and bar count. */
    MEASURE,
    /** Fibonacci retracement. */
    FIBONACCI,
    /** Fibonacci projection beyond the endpoint. */
    EXTENSION,
    /** Fibonacci time zones. */
    TIME_ZONES,
    /** A pair of trend lines with the second shifted by a fraction of the displayed range. */
    CHANNEL,
    /** Directed line. */
    ARROW,
    /** A plain text annotation with [ChartState.note] as its label. */
    TEXT,
    /** Shade a time interval. */
    TIME_RANGE,
    /** Shade a price interval. */
    PRICE_RANGE,
    /** Delete the nearest drawing. */
    ERASER,
}

/**
 * Coordinate on the original raw bar axis.
 * @property bar Zero-based raw bar index.
 * @property price Price in absolute, untransformed units.
 */
public data class Anchor(public val bar: Int, public val price: Double) {
    init { require(bar >= 0 && price.isFinite()) }
}

/**
 * A saved drawing. Coordinates are independent of zoom, scale and device density.
 * @property tool Kind of drawing.
 * @property start First anchor.
 * @property end Second anchor. A single-point tool only uses [start].
 * @property color Stroke and fill hue.
 * @property label Plain text for a note or caption.
 * @property width Width of the stroke.
 * @property locked Prevents deletion and dragging by the pointer.
 * @property channelOffset Signed price separation for parallel channels.
 * @property availableAt Earliest observed bar on which to display the drawing.
 */
public data class Drawing(
    public val tool: Tool,
    public val start: Anchor,
    public val end: Anchor = start,
    public val color: Color = Color(0xFF75A9FF),
    public val label: String = "",
    public val width: Dp = 1.5.dp,
    public val locked: Boolean = false,
    public val channelOffset: Double = 0.0,
    public val availableAt: Int = max(start.bar, end.bar),
) {
    init {
        require(tool != Tool.CURSOR && tool != Tool.ERASER)
        require(width.value > 0 && width.value.isFinite() && channelOffset.isFinite() && availableAt >= 0)
    }
}

internal fun Tool.single(): Boolean = this in setOf(
    Tool.HORIZONTAL, Tool.VERTICAL, Tool.HORIZONTAL_RAY, Tool.CROSS, Tool.TEXT,
)

/**
 * Local interaction state. Keep one instance per instrument and timeframe when switching
 * data sources inside a single [MarketChart]. A stored state does not own candles or UI nodes.
 *
 * @param initialBars Preferred width in bars at first display and after [reset].
 * @param initialDrawings Restored data-coordinate annotations.
 */
@Stable
public class ChartState(
    public val initialBars: Double = 126.0,
    initialDrawings: List<Drawing> = emptyList(),
) {
    init { require(initialBars >= 1 && initialBars.isFinite()) }

    /** Desired width in raw bars. */
    public var bars: Double by mutableDoubleStateOf(initialBars)
        private set

    /** Fractional scroll offset when detached. Null keeps the latest data in view. */
    public var left: Double? by mutableStateOf(null)
        private set

    /** True when the end of the dataset stays attached to the right side. */
    public val following: Boolean get() = left == null

    /** Vertical magnification, independent of [bars]. */
    public var priceZoom: Double by mutableDoubleStateOf(1.0)
        private set

    /** Vertical offset as a fraction of visible plot height. */
    public var priceOffset: Double by mutableDoubleStateOf(0.0)
        private set

    /** Current interaction mode. Switching tools cancels unfinished annotations. */
    public var tool: Tool
        get() = mode
        set(value) {
            mode = value
            pending = null
            clearSelection()
        }
    private var mode by mutableStateOf(Tool.CURSOR)

    /** Current drawing hue. */
    public var drawingColor: Color by mutableStateOf(Color(0xFF72A6FF))

    /** Default text for the next text annotation. */
    public var note: String by mutableStateOf("Note")

    /** Snap anchors to the nearest open, high, low or close of the raw bar. */
    public var magnet: Boolean by mutableStateOf(false)

    /** Keep drawing after a shape is completed. */
    public var stayInTool: Boolean by mutableStateOf(false)

    /** Immutable snapshots of the current annotations. */
    public var drawings: List<Drawing> by mutableStateOf(initialDrawings.toList())
        private set

    /** Selected drawing index. Only one drawing or toolbar indicator can be selected. */
    public var selectedDrawing: Int? by mutableStateOf(null)
        internal set

    internal var studySelection: StudyRef? by mutableStateOf(null)
        private set

    /** Current toolbar indicator, or null when the user has not selected an indicator. */
    public val selectedStudy: ChartStudy? get() = studySelection?.value

    /** Name of the selected, editable object. Strategy plots and trades are never editable. */
    public val selectionName: String? get() = selectedDrawing?.let { drawings.getOrNull(it) }
        ?.takeUnless { it.locked }?.tool?.title() ?: selectedStudy?.id

    private sealed interface Edit
    private data class Shapes(val items: List<Drawing>) : Edit
    private data class Studies(
        val owner: ChartControls, val previous: List<ChartStudy>, val current: List<ChartStudy>,
    ) : Edit

    private val undoStack = ArrayDeque<Edit>()
    private val redoStack = ArrayDeque<Edit>()

    /** Whether an edit can be undone. */
    public var canUndo: Boolean by mutableStateOf(false)
        private set
    /** Whether an undone edit can be reapplied. */
    public var canRedo: Boolean by mutableStateOf(false)
        private set

    /** Identifier of the trade pinned in the built-in inspector. */
    public var pinnedTrade: String? by mutableStateOf(null)
        private set

    /** Raw bar under the pointer. Used to link inspection across panes or charts. */
    public var cursorBar: Int? by mutableStateOf(null)
        internal set

    /** External crosshair to display when another chart is being inspected. */
    public var linkedBar: Int? by mutableStateOf(null)

    internal var pointer by mutableStateOf<Offset?>(null)
    internal var overCard by mutableStateOf(false)
    internal var hoverTrade by mutableStateOf<String?>(null)
    internal var suppressHover by mutableStateOf<String?>(null)
    internal var hoverOrigin by mutableStateOf(Offset.Zero)
    internal var pending by mutableStateOf<Anchor?>(null)
    internal var moving by mutableStateOf<Pair<Int, Drawing>?>(null)
    internal var stopPreview by mutableStateOf<Pair<String, Double>?>(null)

    /** Calculate the exact window for the current number of available bars and [width] in pixels. */
    public fun viewport(revealed: Int, width: Float, rightPadding: Double = 6.0): Viewport {
        require(revealed >= 0 && rightPadding >= 0 && rightPadding.isFinite())
        val count = min(bars, max(4.0, revealed.toDouble() + rightPadding))
        val padding = min(rightPadding, count * 0.25)
        val begin = left ?: (revealed - count + padding)
        return Viewport(begin, count, width, revealed).bounded(padding)
    }

    /** Display [count] bar slots starting at a fractional [first] raw index. */
    public fun show(first: Double, count: Double) {
        require(first.isFinite() && count >= 1 && count.isFinite())
        left = max(0.0, first)
        bars = count
    }

    /** Center one raw bar with a chosen zoom. Also restores automatic price fitting. */
    public fun focus(bar: Int, count: Double = bars) {
        require(bar >= 0)
        show(bar + 0.5 - count / 2, count)
        resetPrice()
    }

    /** Show the entire revealed period. */
    public fun fit(revealed: Int) {
        require(revealed >= 0)
        show(0.0, max(1.0, revealed.toDouble()))
        resetPrice()
    }

    /** Resume following live or replay data at the current zoom. */
    public fun follow() { left = null }

    /** Return to the initial zoom and follow the end, preserving drawings. */
    public fun reset() {
        bars = initialBars
        follow()
        resetPrice()
    }

    /** Multiply vertical zoom and offset the view by [delta] plot heights. */
    public fun adjustPrice(factor: Double = 1.0, delta: Double = 0.0) {
        require(factor > 0 && factor.isFinite() && delta.isFinite())
        priceZoom = (priceZoom * factor).coerceIn(0.02, 100.0)
        priceOffset = (priceOffset + delta).coerceIn(-100.0, 100.0)
    }

    /** Restore the automatic price scale. */
    public fun resetPrice() {
        priceZoom = 1.0
        priceOffset = 0.0
    }

    /** Keep the inspector open. Pass null to dismiss it. */
    public fun pin(id: String?) {
        if (id != null) clearSelection()
        pinnedTrade = id
        if (id == null) {
            suppressHover = hoverTrade
            hoverTrade = null
            overCard = false
        }
    }

    /** Close transient overlays and cancel an uncommitted interaction. */
    public fun dismiss() {
        pin(null)
        moving = null
        stopPreview = null
        tool = Tool.CURSOR
    }

    /** Clear selection without removing any user objects or changing the viewport. */
    public fun clearSelection() {
        selectedDrawing = null
        studySelection = null
    }

    /** Choose an unlocked annotation in a custom object list. */
    public fun selectDrawing(index: Int) {
        require(index in drawings.indices && !drawings[index].locked)
        dismiss()
        selectedDrawing = index
    }

    /** Choose a user-added indicator by its stable [key], even if multiple instances use the same study. */
    public fun selectStudy(controls: ChartControls, key: String) {
        require(controls.studies.any { it.key == key })
        dismiss()
        studySelection = StudyRef(controls, key)
    }

    /** Remove the selected user object. Returns false if nothing editable was selected. */
    public fun deleteSelection(): Boolean {
        val index = selectedDrawing
        val study = studySelection
        when {
            index != null && drawings.getOrNull(index)?.locked == false -> remove(index)
            study != null && study.value != null -> editStudies(study.owner) { remove(study.key) }
            else -> return false
        }
        return true
    }

    /**
     * Group edits to the [controls] indicator list into one undo step. The built-in
     * indicator editor already does this. Direct edits on ChartControls stay host-owned.
     * Each independently editable chart should have its own ChartControls instance.
     */
    public fun editStudies(controls: ChartControls, edit: ChartControls.() -> Unit) {
        val before = controls.studies
        try {
            edit(controls)
        } catch (e: Throwable) {
            controls.restore(before)
            throw e
        }
        if (before == controls.studies) return
        push(Studies(controls, before, controls.studies))
        clearTransient()
    }

    /** Discard undo and redo steps without changing current studies or drawings. */
    public fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        clearTransient()
    }

    private fun push(edit: Edit) {
        if (undoStack.size >= 100) undoStack.removeFirst()
        undoStack.addLast(edit)
        redoStack.clear()
    }

    /** Add one annotation and record an undo step. */
    public fun add(drawing: Drawing) { replaceDrawings(drawings + drawing) }

    /** Edit one drawing, retaining the original value for undo. */
    public fun edit(index: Int, drawing: Drawing) {
        replaceDrawings(drawings.toMutableList().apply { set(index, drawing) })
    }

    /** Remove an annotation by its index. */
    public fun remove(index: Int) { replaceDrawings(drawings.toMutableList().apply { removeAt(index) }) }

    /** Replace all annotations in one undoable edit. */
    public fun replaceDrawings(value: List<Drawing>) {
        if (drawings == value) return
        push(Shapes(drawings))
        drawings = value.toList()
        clearTransient()
    }

    /**
     * Re-map annotations, undo history and the left edge after a rolling history is replaced.
     * [previous] and [next] must represent the same instrument and interval with unique times.
     * Missing anchors are dropped. A host should also re-index its external plots and trades.
     */
    public fun rebase(previous: PriceHistory, next: PriceHistory) {
        if (previous === next) return
        fun locate(bar: Int): Int? {
            if (bar !in 0 until previous.size) return null
            val time = previous[bar].time
            val mapped = next.lowerBound(time)
            return mapped.takeIf { it < next.size && next[it].time == time }
        }
        fun project(set: List<Drawing>) = set.mapNotNull { item ->
            val start = locate(item.start.bar) ?: return@mapNotNull null
            val end = locate(item.end.bar) ?: return@mapNotNull null
            val time = locate(item.availableAt) ?: return@mapNotNull null
            item.copy(start = item.start.copy(bar = start), end = item.end.copy(bar = end), availableAt = time)
        }
        val visible = project(drawings)
        for (stack in listOf(undoStack, redoStack)) {
            var last = visible
            for (i in stack.indices.reversed()) {
                val shapes = stack[i] as? Shapes ?: continue
                val mapped = project(shapes.items)
                if (mapped == last) stack.removeAt(i) else {
                    stack[i] = Shapes(mapped)
                    last = mapped
                }
            }
        }
        drawings = visible
        clearTransient()
        left?.let { offset ->
            val bar = offset.toInt()
            left = locate(bar)?.let { it + (offset - bar) } ?: 0.0
        }
        pointer = null
        cursorBar = null
        linkedBar = linkedBar?.let(::locate)
        pin(null)
        suppressHover = null
        stopPreview = null
    }

    /** Undo the latest drawing or indicator edit, including removal and bulk replacement. */
    public fun undo() { applyLast(undoStack, redoStack) }

    /** Restore an undone edit. */
    public fun redo() { applyLast(redoStack, undoStack) }

    private fun applyLast(from: ArrayDeque<Edit>, to: ArrayDeque<Edit>) {
        while (from.isNotEmpty()) {
            when (val edit = from.removeLast()) {
                is Shapes -> {
                    to.addLast(Shapes(drawings))
                    drawings = edit.items
                }
                is Studies -> {
                    // A host might have replaced the list independently. Never undo over it.
                    if (edit.owner.studies != edit.current) continue
                    to.addLast(Studies(edit.owner, edit.current, edit.previous))
                    edit.owner.restore(edit.previous)
                }
            }
            break
        }
        clearTransient()
    }

    private fun clearTransient() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
        clearSelection()
        pending = null
        moving = null
    }
}

/** Remember an independent chart state at the current composition position. */
@Composable
public fun rememberChartState(initialBars: Double = 126.0): ChartState =
    remember(initialBars) { ChartState(initialBars) }
