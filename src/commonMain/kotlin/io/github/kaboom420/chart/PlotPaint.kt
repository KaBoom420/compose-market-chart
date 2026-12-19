package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.max
import kotlin.math.min

internal fun Paint.guides(axis: Axis, list: List<Guide>) {
    for (level in list) {
        val y = axis.y(level.value)
        if (y !in axis.top..axis.bottom) continue
        line(0f, y, w, y, level.color, max(1f, d), if (level.dashed) dashed else null)
        if (level.label.isNotBlank()) label(level.label, w - 4f * d, y, level.color, 1f, colors.background)
    }
}

internal fun Paint.ribbons(axis: Axis, list: List<Ribbon>) = with(scope) {
    if (list.isEmpty()) return@with
    clipRect(0f, axis.top, w, axis.bottom) {
        for (r in list) {
            var lastA = Float.NaN
            var lastB = Float.NaN
            var lastX = 0f
            val fill = Path()
            for ((first, last) in frame.tiles) {
                val a = r.top[last]
                val b = r.bottom[last]
                val px = view.x(first, last + 1)
                if (a.isFinite() && b.isFinite()) {
                    val y1 = axis.y(a)
                    val y2 = axis.y(b)
                    if (lastA.isFinite()) {
                        fill.reset()
                        fill.moveTo(lastX, lastA)
                        fill.lineTo(px, y1)
                        fill.lineTo(px, y2)
                        fill.lineTo(lastX, lastB)
                        fill.close()
                        drawPath(fill, if (a >= b) r.color else r.inverted)
                    }
                    lastA = y1
                    lastB = y2
                    lastX = px
                } else lastA = Float.NaN
            }
        }
    }
}

internal fun Paint.plots(axis: Axis, list: List<Plot>, selected: StudyRef?) = with(scope) {
    clipRect(0f, axis.top, w, axis.bottom) {
        for (p in list) {
            if (!p.visible) continue
            val active = selected != null && selected == p.study
            val stroke = (p.width.value + if (active) 1.8f else 0f) * d
            val hits = p.study?.let { StudyHits.Stroke(it, axis, 5f * d + stroke / 2f) }
            if (hits != null) frame.studyHits.strokes += hits
            val histogram = p.type == PlotType.HISTOGRAM
            val base = axis.y(p.baseline)
            val path = Path()
            val fill = Path()
            val area = p.type == PlotType.AREA
            val dense = view.stride > 1 && !p.dash
            var previousX = 0f
            var previousY = Float.NaN
            fun disconnect() {
                if (area && previousY.isFinite()) {
                    fill.lineTo(previousX, base)
                    fill.close()
                }
                previousY = Float.NaN
            }
            fun point(at: Int, value: Double) {
                if (!value.isFinite()) { disconnect(); return }
                val xx = x(at)
                val yy = axis.y(value)
                if (hits != null) {
                    when {
                        p.type == PlotType.CROSSES || p.type == PlotType.DOTS -> hits.add(xx, yy)
                        previousY.isFinite() && p.type == PlotType.STEP -> {
                            hits.add(previousX, previousY, xx, previousY)
                            hits.add(xx, previousY, xx, yy)
                        }
                        previousY.isFinite() -> hits.add(previousX, previousY, xx, yy)
                    }
                }
                when (p.type) {
                    PlotType.CROSSES -> {
                        line(xx - stroke, yy, xx + stroke, yy, p.color, max(1f, d))
                        line(xx, yy - stroke, xx, yy + stroke, p.color, max(1f, d))
                    }
                    PlotType.DOTS -> drawCircle(p.color, stroke, Offset(xx, yy))
                    else -> {
                        if (previousY.isFinite()) {
                            if (dense) {
                                if (p.type == PlotType.STEP) {
                                    line(previousX, previousY, xx, previousY, p.color, stroke)
                                    line(xx, previousY, xx, yy, p.color, stroke)
                                } else line(previousX, previousY, xx, yy, p.color, stroke)
                            } else {
                                if (p.type == PlotType.STEP) path.lineTo(xx, previousY)
                                path.lineTo(xx, yy)
                            }
                            if (area) fill.lineTo(xx, yy)
                        } else {
                            path.moveTo(xx, yy)
                            if (area) { fill.moveTo(xx, base); fill.lineTo(xx, yy) }
                        }
                    }
                }
                previousY = yy
                previousX = xx
            }
            p.samples.visit(view) { first, until, b ->
                if (b.highIndex == -1) { disconnect(); return@visit }
                if (histogram) {
                    val px = view.x(first, until)
                    val thickness = max(1f, ((until - first) * view.spacing * style.bodyFraction).toFloat())
                    val lo = axis.y(min(p.baseline, b.low))
                    val hi = axis.y(max(p.baseline, b.high))
                    if (lo != hi) hits?.add(px, lo, px, hi, thickness / 2f)
                    if (active) line(px, lo, px, hi, colors.selection, thickness + 2f * d)
                    if (b.low < p.baseline) line(px, base, px, axis.y(b.low), p.negative, thickness)
                    if (b.high > p.baseline) line(px, base, px, axis.y(b.high), p.color, thickness)
                } else if (until == first + 1) {
                    point(first, b.first)
                } else if (dense && (p.type == PlotType.LINE || p.type == PlotType.STEP) &&
                    kotlin.math.abs(axis.y(b.high) - axis.y(b.low)) > 12f * d
                ) {
                    // When a single column spans many rows, a min/max envelope preserves both
                    // extremes without tessellating a self-overlapping, nearly vertical polyline.
                    val px = view.x(first, until)
                    val half = max(0.5f, stroke * 0.5f)
                    val top = axis.y(b.high)
                    val bottom = axis.y(b.low)
                    if (b.hasGap) disconnect()
                    if (previousY.isFinite()) {
                        val open = axis.y(b.first)
                        if (previousY < min(top, bottom) || previousY > max(top, bottom)) {
                            hits?.add(previousX, previousY, x(first), open)
                            line(previousX, previousY, x(first), open, p.color, stroke)
                        }
                    }
                    hits?.add(px, top, px, bottom)
                    rect(px - half, top, px + half, bottom, p.color.copy(alpha = p.color.alpha * 0.72f))
                    if (!b.hasGap) {
                        previousX = x(until - 1)
                        previousY = axis.y(b.last)
                    }
                } else {
                    if (b.hasGap) {
                        disconnect()
                        line(view.x(first, until), axis.y(b.high), view.x(first, until), axis.y(b.low), p.color, stroke)
                    } else {
                        point(first, b.first)
                        val lowFirst = b.lowIndex < b.highIndex
                        val a = min(b.highIndex, b.lowIndex)
                        val z = max(b.highIndex, b.lowIndex)
                        if (a > first && a < until - 1) point(a, if (lowFirst) b.low else b.high)
                        if (z > first && z < until - 1 && z != a) point(z, if (lowFirst) b.high else b.low)
                        point(until - 1, b.last)
                    }
                }
            }
            disconnect()
            if (area) drawPath(fill, p.color.copy(alpha = 0.13f))
            if (!histogram && !dense) drawPath(path, p.color, style = Stroke(
                width = stroke, join = StrokeJoin.Round, pathEffect = if (p.dash) dashed else null,
            ))
        }
    }
}

internal fun Paint.labels(plots: List<Plot>, cursor: Int?) {
    if (view.start == view.endExclusive) return
    val current = cursor?.takeIf { it in view.start until view.endExclusive } ?: (view.endExclusive - 1)
    val b = frame.history[current]
    val color = if (b.close >= b.open) colors.up else colors.down
    val indent = 12f * d
    var y = 16f * d
    fun metric(name: String, value: String, tint: Color, px: Float): Float {
        val a = label(name, px, y, colors.muted)
        val z = label(value, px + a + 5 * d, y, tint, bold = true)
        return px + a + z + 15 * d
    }
    scope.clipRect(0f, 0f, w, h) {
        if (style.showOhlc) {
            var xx = indent
            if (style.type == ChartType.HEIKIN_ASHI) {
                xx += label("HA  ·  Raw", xx, y, colors.selection, bold = true) + 10f * d
            }
            val first = decimal(b.close, style.decimals)
            val field = (first.length * 7f + 32f) * d
            if (field * 4 + xx < w) {
                xx = metric("O", decimal(b.open, style.decimals), color, xx)
                xx = metric("H", decimal(b.high, style.decimals), color, xx)
                xx = metric("L", decimal(b.low, style.decimals), color, xx)
            }
            xx = metric("C", first, color, xx)
            if (xx + 98f * d < w && b.open != 0.0) {
                val change = decimal((b.close / b.open - 1.0) * 100.0, 2, true) + "%"
                xx += label(change, xx, y, color, bold = true) + 18f * d
            }
            if (style.volume && xx + 115f * d < w) metric("Vol", compact(b.volume), colors.text, xx)
            y += 20f * d
        }
        if (!style.legend) return@clipRect
        fun row(title: String?, list: List<Plot>, digits: Int) {
            var xx = indent
            if (!title.isNullOrBlank()) {
                xx += label(title, xx, y, colors.text, bold = true) + 14f * d
                list.firstOrNull { it.visible }?.study?.let {
                    frame.studyHits.labels += Rect(indent, y - 10 * d, xx, y + 10 * d) to it
                }
            }
            val visible = list.filter(Plot::visible)
            for ((i, p) in visible.withIndex()) {
                val value = p.samples[current]
                val str = if (!value.isFinite()) "—" else decimal(value, digits)
                val name = p.name.ifBlank { "•" }
                if (xx + (name.length + str.length + 3) * 7f * d > w - 8f * d) {
                    if (xx + 24f * d < w) label("+${visible.size - i}", xx, y)
                    break
                }
                val ink = if (p.type == PlotType.HISTOGRAM && value < p.baseline) p.negative else p.color
                val left = xx
                xx += label(name, xx, y, ink) + 6f * d
                xx += label(str, xx, y, ink, bold = true) + 18f * d
                p.study?.let { frame.studyHits.labels += Rect(left, y - 10 * d, xx - 6 * d, y + 10 * d) to it }
            }
        }
        if (frame.main.height > y + 10f * d) row(null, plots, style.decimals)
        for ((pane, axis) in frame.panes) {
            y = axis.top + 15f * d
            if (axis.height > 25f * d) row(pane.title, pane.plots, pane.decimals)
        }
    }
}

internal fun Paint.crosshair(state: ChartState) {
    if (!style.crosshair || view.start >= view.endExclusive) return
    val pos = state.pointer
    val i = (state.cursorBar ?: state.linkedBar)?.takeIf { it in view.start until view.endExclusive }
    if (i != null) {
        val px = x(i)
        line(px, 0f, px, h, colors.cursor, 1f, dashed)
        if (scope.size.height > h + 8f * d) {
            val resolution = if (i > 0) frame.history[i].time - frame.history[i - 1].time else 0L
            val text = style.date(frame.history[i].time, true, resolution)
            label(text, px, (h + scope.size.height) / 2, colors.text, 0.5f, colors.surface)
        }
    }
    if (pos != null && pos.y in 0f..h && pos.x in 0f..w) {
        val axis = frame.axisAt(pos.y)
        var py = pos.y
        if (axis == frame.main && state.magnet && i != null) {
            frame.anchor(pos, true)?.let { py = axis.y(it.price) }
        }
        line(0f, py, w, py, colors.cursor, 1f, dashed)
        if (scope.size.width > w + 4f * d) label(axis.label(axis.price(py)), w + d, py, colors.text, bg = colors.surface)
        if (i != null && axis == frame.main) {
            val close = axis.y(frame.history[i].close)
            if (close in axis.top..axis.bottom) {
                scope.drawCircle(colors.background, 4.5f * d, Offset(x(i), close))
                scope.drawCircle(colors.selection, 3f * d, Offset(x(i), close))
            }
        }
    }
}
