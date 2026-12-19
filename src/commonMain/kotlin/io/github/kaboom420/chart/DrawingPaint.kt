package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun Frame.point(anchor: Anchor) = Offset(view.x(anchor.bar), main.y(anchor.price))

internal fun Frame.newDrawing(state: ChartState, start: Anchor, end: Anchor): Drawing = Drawing(
    state.tool, start, end, state.drawingColor, if (state.tool == Tool.TEXT) state.note else "",
    channelOffset = if (state.tool == Tool.CHANNEL) (main.price(main.top) - main.price(main.bottom)) * 0.1 else 0.0,
)

internal fun distance(p: Offset, a: Offset, b: Offset, tool: Tool): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val norm = dx * dx + dy * dy
    if (norm < 0.001f) return (a - p).getDistance()
    val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / norm
    val u = when (tool) {
        Tool.EXTENDED -> t
        Tool.RAY -> max(0f, t)
        else -> t.coerceIn(0f, 1f)
    }
    return hypot(a.x + u * dx - p.x, a.y + u * dy - p.y)
}

private val ZONES = intArrayOf(0, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89)
private val RETRACEMENT = doubleArrayOf(0.0, 0.236, 0.382, 0.5, 0.618, 0.786, 1.0)
private val PROJECTION = doubleArrayOf(0.0, 0.618, 1.0, 1.272, 1.618, 2.0, 2.618)

/**
 * Hit the same geometry that is painted. A direct hit on a line or handle wins
 * over a translucent interior, including when a larger drawing lies above it.
 * Dragging an unselected fill can still pan the chart.
 */
internal fun Frame.drawingAt(state: ChartState, point: Offset, drag: Boolean = false): Int? {
    if (!options.showDrawings || point.y !in main.top..main.bottom || point.x !in 0f..view.width) return null
    var interior: Int? = null
    for (i in state.drawings.indices.reversed()) {
        val shape = state.drawings[i]
        if (shape.locked || shape.availableAt >= view.revealed) continue
        val radius = max(7f, shape.width.value / 2f + 4f) * density
        val a = point(shape.start)
        val b = point(shape.end)
        val dx = abs(a.x - point.x)
        val dy = abs(a.y - point.y)
        if ((point - a).getDistance() <= radius || (point - b).getDistance() <= radius) return i
        val x0 = min(a.x, b.x)
        val x1 = max(a.x, b.x)
        val y0 = min(a.y, b.y)
        val y1 = max(a.y, b.y)
        val along = point.x in x0 - radius..x1 + radius
        val across = point.y in y0 - radius..y1 + radius
        val edgeX = dx <= radius || abs(b.x - point.x) <= radius
        val edgeY = dy <= radius || abs(b.y - point.y) <= radius
        var filled = false
        val hit = when (shape.tool) {
            Tool.TEXT -> dy <= 11f * density && point.x >= a.x && dx <= (shape.label.length * 8 + 14) * density
            Tool.HORIZONTAL -> dy <= radius
            Tool.HORIZONTAL_RAY -> dy <= radius && point.x >= a.x - radius
            Tool.VERTICAL -> dx <= radius
            Tool.CROSS -> dx <= radius || dy <= radius
            Tool.TIME_RANGE -> { filled = along; edgeX }
            Tool.PRICE_RANGE -> { filled = across; edgeY }
            Tool.ELLIPSE -> {
                val rx = (x1 - x0) / 2f
                val ry = (y1 - y0) / 2f
                val delta = point - (a + b) / 2f
                if (rx < 1f || ry < 1f) along && across else {
                    val r = hypot(delta.x / rx, delta.y / ry)
                    filled = r <= 1f
                    along && across && abs(r - 1f) * min(rx, ry) <= radius
                }
            }
            Tool.RECTANGLE, Tool.MEASURE -> {
                filled = along && across
                val measure = shape.tool == Tool.MEASURE
                val label = measure && abs(point.y - max(13f * density, y0 - 15f * density)) <= 10f * density &&
                    abs(point.x - (x0 + x1) / 2f) <= 91f * density
                label || filled && (edgeX || edgeY || measure && distance(point, a, b, Tool.TREND) <= radius)
            }
            Tool.FIBONACCI, Tool.EXTENSION -> {
                val span = shape.end.price - shape.start.price
                val retrace = shape.tool == Tool.FIBONACCI
                val ratios = if (retrace) RETRACEMENT else PROJECTION
                fun level(r: Double) = main.y(if (retrace) shape.end.price - span * r else shape.start.price + span * r)
                val end = level(ratios.last())
                filled = along && point.y in min(a.y, end)..max(a.y, end)
                if (retrace) filled = along && across
                along && (ratios.any { abs(level(it) - point.y) <= radius } ||
                    distance(point, a, b, Tool.TREND) <= radius)
            }
            Tool.TIME_ZONES -> ZONES.any { abs(a.x + it * (b.x - a.x) - point.x) <= radius }
            Tool.CHANNEL -> {
                val u = Offset(a.x, main.y(shape.start.price + shape.channelOffset))
                val v = Offset(b.x, main.y(shape.end.price + shape.channelOffset))
                distance(point, a, b, Tool.TREND) <= radius || distance(point, u, v, Tool.TREND) <= radius ||
                    distance(point, (u + a) / 2f, (v + b) / 2f, Tool.TREND) <= radius
            }
            else -> distance(point, a, b, shape.tool) <= radius
        }
        if (hit) return i
        if (filled && interior == null && (!drag || state.selectedDrawing == i)) interior = i
    }
    return interior
}

internal fun Frame.moveDrawing(value: Drawing, from: Offset, to: Offset, magnet: Boolean): Drawing {
    val snap = anchor(to, magnet) ?: return value
    if (value.tool.single()) return value.copy(start = snap, end = snap, availableAt = snap.bar)
    val hitStart = (point(value.start) - from).getDistance() <= 9 * density
    val hitEnd = (point(value.end) - from).getDistance() <= 9 * density
    if (hitStart) return value.copy(start = snap, availableAt = max(value.end.bar, snap.bar))
    if (hitEnd) return value.copy(end = snap, availableAt = max(value.start.bar, snap.bar))
    val delta = ((to.x - from.x) / view.spacing).roundToInt().coerceIn(
        -min(value.start.bar, value.end.bar), view.revealed - 1 - max(value.start.bar, value.end.bar),
    )
    val diff = main.price(to.y) - main.price(from.y)
    if (!diff.isFinite()) return value
    fun adjust(p: Anchor) = Anchor(p.bar + delta, p.price + diff)
    return value.copy(start = adjust(value.start), end = adjust(value.end), availableAt = max(value.start.bar, value.end.bar) + delta)
}

internal fun Paint.annotations(state: ChartState) {
    if (!style.showDrawings) return
    scope.clipRect(0f, frame.main.top, w, frame.main.bottom) {
        for ((i, stored) in state.drawings.withIndex()) {
            val shape = state.moving?.takeIf { it.first == i }?.second ?: stored
            if (shape.availableAt < view.revealed) annotation(shape, i == state.selectedDrawing)
        }
        val first = state.pending
        val end = state.pointer?.let { frame.anchor(it, state.magnet) }
        if (first != null && end != null && state.tool != Tool.CURSOR && state.tool != Tool.ERASER) {
            annotation(frame.newDrawing(state, first, end), true)
        }
    }
}

private fun Paint.annotation(shape: Drawing, selected: Boolean) = with(scope) {
    val a = frame.point(shape.start)
    val b = frame.point(shape.end)
    val c = shape.color
    val stroke = (shape.width.value + if (selected) 1.2f else 0f) * d
    val left = min(a.x, b.x)
    val right = max(a.x, b.x)
    val top = min(a.y, b.y)
    val bottom = max(a.y, b.y)
    val distance = b - a
    val origin = Offset(left, top)
    val bounds = Size(right - left, bottom - top)
    val span = shape.end.price - shape.start.price
    val delta = shape.end.bar - shape.start.bar
    val axis = frame.main
    val textColor = colors.text
    fun level(from: Float, y: Float, to: Float) = line(from, y, to, y, c, stroke)
    fun vertical(x: Float) = line(x, axis.top, x, axis.bottom, c, stroke)
    fun price(value: Double, y: Float) {
        if (y in axis.top..axis.bottom) label(axis.label(value), w - 4f * d, y, c, 1f, colors.surface)
    }
    fun box() {
        drawRect(c.copy(alpha = 0.10f), origin, bounds)
        drawRect(c, origin, bounds, style = Stroke(stroke))
    }
    when (shape.tool) {
        Tool.HORIZONTAL -> { level(0f, a.y, w); price(shape.start.price, a.y) }
        Tool.VERTICAL -> vertical(a.x)
        Tool.HORIZONTAL_RAY -> { level(a.x, a.y, w); price(shape.start.price, a.y) }
        Tool.CROSS -> { level(0f, a.y, w); vertical(a.x); price(shape.start.price, a.y) }
        Tool.TEXT -> label(shape.label, a.x, a.y, c, bg = colors.surface, bold = true, clamp = false)
        Tool.PRICE_RANGE -> {
            rect(0f, top, w, bottom, c.copy(alpha = 0.1f))
            level(0f, a.y, w); level(0f, b.y, w)
        }
        Tool.TIME_RANGE -> {
            rect(left, axis.top, right, axis.bottom, c.copy(alpha = 0.1f))
            vertical(a.x); vertical(b.x)
        }
        Tool.TREND -> drawLine(c, a, b, stroke)
        Tool.CHANNEL -> {
            drawLine(c, a, b, stroke)
            val u = Offset(a.x, axis.y(shape.start.price + shape.channelOffset))
            val v = Offset(b.x, axis.y(shape.end.price + shape.channelOffset))
            drawLine(c, u, v, stroke)
            drawLine(c, (u + a) / 2f, (v + b) / 2f, stroke, pathEffect = dashed)
        }
        Tool.ARROW, Tool.RAY, Tool.EXTENDED -> {
            val length = distance.getDistance()
            if (length > 0.5f) {
                val unit = distance / length
                val continuation = (w + axis.height + a.getDistance() + b.getDistance()) * 1.5f
                if (shape.tool == Tool.ARROW) {
                    drawLine(c, a, b, stroke)
                    val tip = b - unit * (9f * d)
                    val normal = Offset(unit.y, -unit.x) * (4f * d)
                    drawLine(c, tip + normal, b, stroke)
                    drawLine(c, tip - normal, b, stroke)
                } else {
                    val begin = if (shape.tool == Tool.EXTENDED) a - unit * continuation else a
                    drawLine(c, begin, b + unit * continuation, stroke)
                }
            }
        }
        Tool.RECTANGLE -> box()
        Tool.ELLIPSE -> {
            drawOval(c.copy(alpha = 0.12f), origin, bounds)
            drawOval(c, origin, bounds, style = Stroke(stroke))
        }
        Tool.FIBONACCI, Tool.EXTENSION -> {
            val retrace = shape.tool == Tool.FIBONACCI
            val stops = if (retrace) RETRACEMENT else PROJECTION
            var previous: Float? = null
            drawLine(c, a, b, d, pathEffect = dashed)
            for ((i, ratio) in stops.withIndex()) {
                val p = if (retrace) shape.end.price - ratio * span else shape.start.price + ratio * span
                val y = axis.y(p)
                val color = when (ratio) {
                    0.5 -> colors.text
                    0.618, 1.618 -> colors.up
                    else -> c
                }
                line(left, y, right, y, color, stroke)
                previous?.let { rect(left, y, right, it, color.copy(alpha = if (i % 2 == 0) 0.08f else 0.03f)) }
                if (right - left > 114f * d) label("$ratio  ${axis.label(p)}", left + 3f * d, y, color, bg = colors.panel)
                previous = y
            }
        }
        Tool.TIME_ZONES -> {
            for (multiple in ZONES) {
                val px = a.x + multiple * distance.x
                if (px in 0f..w) {
                    vertical(px)
                    label(multiple.toString(), px + 4f * d, axis.bottom - 15f * d, c)
                }
            }
        }
        Tool.MEASURE -> {
            box()
            drawLine(c, a, b, d, pathEffect = smallDash)
            val percent = if (shape.start.price == 0.0) "" else "  ${decimal(100 * span / abs(shape.start.price), 2, true)}%"
            val text = "${decimal(span, style.decimals, true)}$percent  ·  ${abs(delta)} bars"
            label(text, (left + right) / 2, max(13f * d, top - 15f * d), textColor, 0.5f, colors.surface, true)
        }
        Tool.CURSOR, Tool.ERASER -> Unit
    }
    if (selected) {
        for (pt in listOf(a, b)) {
            drawCircle(colors.panel, 4.5f * d, pt)
            drawCircle(c, 4f * d, pt, style = Stroke(1.6f * d))
        }
    }
}
