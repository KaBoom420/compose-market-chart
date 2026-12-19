package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal fun ChartColors.result(net: Double): Color = when {
    net > 0.0 -> up
    net < 0.0 -> down
    else -> muted
}

// Distinct hues keep same-direction candles readable. Preserve custom palettes.
private fun ChartColors.realized(net: Double): Color = when {
    net > 0.0 && up == ChartColors.Dark.up -> Color(0xFF00B960)
    net < 0.0 && down == ChartColors.Dark.down -> Color(0xFFEA344B)
    else -> result(net)
}

internal fun Paint.positions() = with(scope) {
    val axis = frame.main
    clipRect(0f, axis.top, w, axis.bottom) {
        for (cluster in frame.clusters) {
            val x0 = x(cluster.first)
            val x1 = x(cluster.last)
            val px = (x0 + x1) / 2
            val c = colors.result(cluster.net)
            line(px, axis.y(cluster.high), px, axis.y(cluster.low), c.copy(alpha = 0.70f), max(1.0f, x1 - x0))
        }
        for (area in frame.positions) {
            val t = area.trade
            val left = area.bounds.left
            val right = area.bounds.right
            val entry = area.entryY
            val end = area.endY
            val net = t.net(frame.mark)
            val closed = t.exit != null
            val outcome = colors.result(net)

            // The original bracket remains a ruler for the whole position. A later protection
            // change is a line, never a new fill or a second realized amount.
            fun bracket(level: Double?, color: Color) {
                if (level == null) return
                val py = axis.y(level)
                rect(left, entry, right, py, color.copy(alpha = 0.065f))
                line(left, py, right, py, color.copy(alpha = 0.85f), max(1f, 1.1f * d))
                line(left, py, left, entry, color.copy(alpha = 0.54f))
                line(right, py, right, entry, color.copy(alpha = 0.54f))
            }
            bracket(t.stop, colors.down)
            bracket(t.target, colors.up)
            // Geometry is the observed price difference. The sign includes fees and cash flows.
            // Until the exit is revealed only a light, dashed mark-to-market band is permitted.
            val ink = if (closed) colors.realized(net).copy(alpha = 0.88f) else outcome.copy(alpha = 0.20f)
            rect(left, entry, right, end, ink)
            for ((i, change) in t.changes.withIndex()) {
                fun edge(bar: Int) = (x(bar) - view.spacing.toFloat() / 2).coerceIn(left, right)
                val from = edge(change.bar)
                val until = t.changes.getOrNull(i + 1)?.let { edge(it.bar) } ?: right
                if (until <= from) continue
                fun trail(level: Double?, initial: Double?, color: Color) {
                    if (level == null || level == initial) return
                    val py = axis.y(level)
                    line(from, py, until, py, colors.background.copy(alpha = 0.72f), 3f * d, dashed)
                    line(from, py, until, py, color, 1.5f * d, dashed)
                }
                trail(change.stop, t.stop, colors.down)
                trail(change.target, t.target, colors.up)
            }
            line(left, entry, right, entry, colors.text.copy(alpha = 0.86f), max(1f, d), smallDash)
            // A fee-only loss and an exactly flat exit still have a visible result.
            line(left, end, right, end, outcome, if (!closed) max(1f, d)
                else if (abs(end - entry) < 3f * d) 3f * d else 1.6f * d, if (closed) null else dashed)
            if (right - left >= 8f * d) {
                val a = x(t.entry.bar)
                val b = x(t.exit?.bar ?: view.revealed - 1)
                if (a in 0f..w) drawCircle(colors.text, 2.7f * d, Offset(a, entry))
                if (b in 0f..w) drawCircle(outcome, 3f * d, Offset(b, end))
            }
            if (style.tradeLabels && right - left > 64f * d) {
                val badge = if (t.exit == null) "OPEN" else decimal(net, 2, true)
                val text = when {
                    right - left > (badge.length * 6.5f + 54f) * d -> "${t.side.name}  $badge"
                    closed && right - left > (badge.length * 6.5f + 14f) * d -> badge
                    else -> t.side.name
                }
                val start = max(view.start, t.entry.bar)
                val until = min(view.endExclusive, (t.exit?.bar ?: view.revealed - 1) + 1)
                val prices = frame.history.aggregate(start, until)
                val top = min(area.bounds.top, min(axis.y(prices.high), axis.y(prices.low)))
                val bottom = max(area.bounds.bottom, max(axis.y(prices.high), axis.y(prices.low)))
                val y = if (top > 66f * d) top - 15f * d else bottom + 15f * d
                if (y > 8 * d && y < axis.bottom - 8 * d) {
                    label(text, (left + right) * 0.5f, y, outcome, 0.5f, colors.surface.copy(alpha = 0.95f), true, 10.5f)
                }
            }
        }
    }
}

internal fun Paint.tradeFocus(state: ChartState, draggable: Boolean) = with(scope) {
    val standalone = state.pinnedTrade ?: state.hoverTrade
    val moving = state.stopPreview
    val active = moving?.first ?: standalone ?: return@with
    val area = frame.positions.find { it.trade.id == active } ?: return@with
    val a = area.bounds
    clipRect(0f, frame.main.top, w, frame.main.bottom) {
        drawRect(colors.selection.copy(alpha = 0.8f), a.topLeft, Size(a.width, max(a.height, d)), style = Stroke(d))
        val tx = area.trade
        val prices = listOf(
            Triple("Entry", tx.entry.price, colors.text),
            Triple("Exit", tx.exit?.price, colors.result(tx.net(frame.mark))),
            Triple("TP", tx.target, colors.up),
            Triple("SL", moving?.second ?: tx.stop, colors.down),
        )
        var lastY = -100f * d
        for ((key, price, color) in prices.filter { it.second != null }.sortedBy { frame.main.y(it.second!!) }) {
            val py = frame.main.y(price!!)
            val px = (if (a.right < w - 136 * d) a.right + 4f * d else max(4f * d, a.left - 120f * d))
            val y = max(py, lastY + 22f * d)
            label("$key ${decimal(price, style.decimals)}", px, y, color, bg = colors.surface, bold = true)
            lastY = y
        }
        if (draggable && tx.stop != null) {
            val py = frame.main.y(moving?.second ?: tx.stop)
            val px = (a.left + a.right) / 2
            if (moving != null && abs(py - area.entryY) > d) {
                rect(a.left, area.entryY, a.right, py, colors.down.copy(alpha = 0.13f))
                line(a.left, py, a.right, py, colors.down, 2f * d, dashed)
            }
            drawCircle(colors.background, 5f * d, Offset(px, py))
            drawCircle(colors.down, 4f * d, Offset(px, py), style = Stroke(2 * d))
        }
    }
}

internal fun Frame.initialStopHit(pos: Offset): TradeRect? {
    if (pos.x !in 0f..view.width || pos.y !in main.top..main.bottom) return null
    return stopAt(pos)?.takeIf {
        val change = it.trade.changes.firstOrNull()
        change == null || pos.x <= min(view.width, view.x(change.bar) - view.spacing.toFloat() / 2 + 3f * density)
    }
}
