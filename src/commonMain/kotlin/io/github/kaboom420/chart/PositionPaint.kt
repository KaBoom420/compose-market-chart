package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal fun Paint.positions() = with(scope) {
    val axis = frame.main
    clipRect(0f, axis.top, w, axis.bottom) {
        for (cluster in frame.clusters) {
            val x0 = x(cluster.first)
            val x1 = x(cluster.last)
            val px = (x0 + x1) / 2
            val c = if (cluster.net >= 0.0) colors.up else colors.down
            line(px, axis.y(cluster.high), px, axis.y(cluster.low), c.copy(alpha = 0.38f), max(1.0f, x1 - x0))
        }
        for (area in frame.positions) {
            val t = area.trade
            val left = area.bounds.left
            val right = area.bounds.right
            val entry = area.entryY
            val end = area.endY
            val net = t.net(frame.mark)
            val outcome = if (net >= 0.0) colors.up else colors.down
            fun band(start: Float, finish: Float, level: Double?, color: Color) {
                if (level == null || finish <= start) return
                val py = axis.y(level)
                rect(start, entry, finish, py, color.copy(alpha = 0.105f))
                line(start, py, finish, py, color.copy(alpha = 0.9f), max(1f, 1.15f * d))
                line(start, py, start, entry, color.copy(alpha = 0.42f))
                line(finish, py, finish, entry, color.copy(alpha = 0.42f))
            }
            var bound = left
            var stop = t.stop
            var take = t.target
            for (p in t.changes) {
                val next = (x(p.bar) - view.spacing.toFloat() / 2).coerceIn(left, right)
                band(bound, next, stop, colors.down)
                band(bound, next, take, colors.up)
                stop = p.stop
                take = p.target
                bound = next
            }
            band(bound, right, stop, colors.down)
            band(bound, right, take, colors.up)
            rect(left, entry, right, end, outcome.copy(alpha = if (t.exit == null) 0.24f else 0.20f))
            line(left, entry, right, entry, colors.text.copy(alpha = 0.71f), max(1f, d), smallDash)
            line(left, end, right, end, outcome.copy(alpha = 0.82f), max(1f, d), if (t.exit == null) dashed else null)
            if (right - left >= 8f * d) {
                val a = x(t.entry.bar)
                val b = x(t.exit?.bar ?: view.revealed - 1)
                if (a in 0f..w) drawCircle(colors.text, 2.7f * d, Offset(a, entry))
                if (b in 0f..w) drawCircle(outcome, 3f * d, Offset(b, end))
            }
            if (style.tradeLabels && right - left > 64f * d) {
                val badge = if (t.exit == null) "OPEN" else decimal(net, 2, true)
                val text = if (right - left > (badge.length * 7f + 62f) * d) "${t.side.name}  $badge" else t.side.name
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
