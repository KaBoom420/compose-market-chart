package io.github.kaboom420.chart

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Canvas drawing helpers. All frame coordinates are physical pixels. */
internal class Paint(val scope: DrawScope, val frame: Frame, private val text: TextMeasurer) {
    val style = frame.options
    val colors = style.colors
    val d = frame.density
    val w = frame.view.width
    val h = frame.height
    val view = frame.view
    val dashed = PathEffect.dashPathEffect(floatArrayOf(4f * d, 4f * d))
    val smallDash = PathEffect.dashPathEffect(floatArrayOf(2f * d, 3f * d))
    val lineStyle = TextStyle(fontFamily = style.priceFont, fontSize = 11.sp)
    fun x(i: Int) = view.x(i)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, color: Color, width: Float = 1f, dash: PathEffect? = null) {
        scope.drawLine(color, Offset(x0, y0), Offset(x1, y1), width, pathEffect = dash)
    }
    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, color: Color) {
        scope.drawRect(color, Offset(min(x0, x1), min(y0, y1)), Size(abs(x1 - x0), abs(y1 - y0)))
    }
    fun label(
        value: String, x: Float, y: Float, color: Color = colors.muted, align: Float = 0f,
        bg: Color? = null, bold: Boolean = false, size: Float = 11f, clamp: Boolean = true,
    ): Float {
        val layout = text.measure(
            value,
            if (!bold && size == 11f) lineStyle else lineStyle.copy(
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, fontSize = size.sp,
            ),
            softWrap = false, maxLines = 1,
        )
        val tw = layout.size.width.toFloat()
        val th = layout.size.height.toFloat()
        val padding = if (bg == null) 0f else 6f * d
        val desired = x - align * (tw + 2 * padding)
        val left = if (!clamp) desired else desired.coerceIn(0f, max(0f, scope.size.width - tw - 2 * padding))
        val top = (y - th / 2).coerceIn(0f, max(0f, scope.size.height - th))
        if (bg != null) {
            scope.drawRoundRect(bg, Offset(left, top - 3f * d), Size(tw + padding * 2, th + 6f * d), CornerRadius(3f * d))
        }
        scope.drawText(layout, color = color, topLeft = Offset(left + padding, top))
        return tw + padding * 2
    }
    fun axes() {
        val main = frame.main
        val rightAxis = scope.size.width - w > 2f
        val all = listOf(main) + frame.panes.map(PaneFrame::axis)
        if (rightAxis) line(w, 0f, w, h, colors.border)
        for (axis in all) {
            if (axis != main) line(0f, axis.top, scope.size.width, axis.top, colors.border)
            val ticks = axis.ticks(max(1, (axis.height / ((if (axis == main) 60f else 34f) * d)).toInt()))
            for ((y, value) in ticks) {
                if (y < axis.top + 10 * d || y > axis.bottom - 10 * d) continue
                if (style.gridY) line(0f, round(y) + 0.5f, w, round(y) + 0.5f, colors.grid)
                if (rightAxis) label(value, w + 9f * d, y)
            }
        }
        line(0f, h, scope.size.width, h, colors.border)
        if (view.start == view.endExclusive) return
        val step = niceStep(114 * d / view.spacing)
        var at = (view.start.toLong() + step - 1) / step * step
        while (at < view.endExclusive) {
            val pos = round(x(at.toInt())) + 0.5f
            if (style.gridX) line(pos, 0f, pos, h, colors.grid)
            if (scope.size.height > h + 8 * d && pos >= 22 * d && pos < w - 24 * d) {
                val time = frame.history[at.toInt()].time
                label(style.date(time, false, frame.duration), pos, (scope.size.height + h) * 0.5f, align = 0.5f)
            }
            at += step
        }
    }

    private fun niceStep(desired: Double): Long {
        if (desired <= 1) return 1
        var unit = 1L
        while (unit < Int.MAX_VALUE && unit * 10.0 < desired) unit *= 10
        return unit * when {
            desired <= unit -> 1
            desired <= 2 * unit -> 2
            desired <= 3 * unit -> 3
            desired <= 5 * unit -> 5
            else -> 10
        }
    }

    fun candles() = with(scope) {
        val axis = frame.main
        val mode = style.type
        val mainBottom = axis.bottom
        val volume = style.volume && frame.maxVolume > 0.0
        val center = axis.y(frame.baseline)
        val isLine = when (mode) {
            ChartType.LINE, ChartType.LINE_POINTS, ChartType.STEP, ChartType.AREA,
            ChartType.HLC_AREA, ChartType.BASELINE -> true
            else -> false
        }
        val closePath = Path()
        val fillPath = Path()
        var lastClose = Float.NaN
        var lastX = Float.NaN
        val firstX = frame.tiles.firstOrNull()?.let { view.x(it.first, it.last + 1) } ?: 0f
        val wick = max(1f, d)
        val tiny = view.spacing < 0.9 * d
        // TradeBook emits intervals in entry order. A single sweep also handles overlap.
        var positionIndex = 0
        var filledThrough = Float.NEGATIVE_INFINITY
        clipRect(0f, axis.top, w, mainBottom) {
            for ((first, last, _, b) in frame.tiles) {
                val px = view.x(first, last + 1)
                while (positionIndex < frame.positions.size && frame.positions[positionIndex].bounds.left <= px) {
                    val area = frame.positions[positionIndex++]
                    if (area.trade.exit != null) filledThrough = max(filledThrough, area.bounds.right)
                }
                val accent = px <= filledThrough && !tiny
                val open = axis.y(b.open)
                val high = axis.y(b.high)
                val low = axis.y(b.low)
                val close = axis.y(b.close)
                val up = b.close >= b.open
                val color = if (up) colors.up else colors.down
                val slot = (view.spacing * (last + 1 - first)).toFloat()
                val baseWidth = max(1f, slot * style.bodyFraction)
                val ratio = if (volume || (mode == ChartType.VOLUME_CANDLES && frame.maxVolume > 0))
                    (b.volume / frame.maxVolume).toFloat() else 0f
                val bodyWidth = if (mode == ChartType.VOLUME_CANDLES) max(1f, baseWidth * (0.18f + 0.82f * ratio)) else baseWidth
                val left = px - bodyWidth / 2
                val right = px + bodyWidth / 2
                if (volume && ratio > 0f) {
                    rect(px - baseWidth / 2, mainBottom, px + baseWidth / 2, mainBottom - max(1f, axis.height * 0.153f * ratio),
                        color.copy(alpha = 0.31f))
                }
                if (isLine) {
                    if (mode == ChartType.HLC_AREA || tiny) line(px, high, px, low, colors.line.copy(alpha = 0.46f), baseWidth)
                    fun point(x: Float, y: Float) {
                        if (lastClose.isNaN()) { closePath.moveTo(x, y); fillPath.moveTo(x, y) }
                        else {
                            if (mode == ChartType.STEP) { closePath.lineTo(x, lastClose); fillPath.lineTo(x, lastClose) }
                            closePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        lastClose = y
                        lastX = x
                    }
                    point(px, close)
                    if ((mode == ChartType.LINE_POINTS && slot >= 4 * d) || frame.tiles.size == 1) {
                        drawCircle(colors.line, 2.5f * d, Offset(px, close))
                    }
                } else if (mode == ChartType.COLUMNS) {
                    rect(left, mainBottom, right, close, color.copy(alpha = 0.85f))
                } else if (mode == ChartType.OHLC || mode == ChartType.HLC || mode == ChartType.HIGH_LOW) {
                    val stroke = if (mode == ChartType.HIGH_LOW) bodyWidth else max(1f, 1.4f * d)
                    line(px, high, px, if (low == high) low + 1 else low, color, stroke)
                    if (mode != ChartType.HLC) line(left, open, px, open, if (mode == ChartType.HIGH_LOW) colors.background else color, wick)
                    line(px, close, right, close, if (mode == ChartType.HIGH_LOW) colors.background else color, wick)
                } else {
                    val hollow = mode == ChartType.HOLLOW && up && bodyWidth > 2 * d
                    val top = min(open, close)
                    val bottom = max(top + wick, max(open, close))
                    if (accent) {
                        // Keep a candle readable even when its color matches a realized trade.
                        val rim = colors.background.copy(alpha = 0.88f)
                        if (style.wicks) {
                            line(px, high, px, top, rim, wick + 1.8f * d)
                            line(px, bottom, px, low, rim, wick + 1.8f * d)
                        }
                        if (bodyWidth > 1.5f * d) {
                            drawRect(rim, Offset(left, top), Size(bodyWidth, bottom - top), style = Stroke(1.9f * d))
                        }
                    }
                    if (style.wicks || tiny) {
                        if (hollow) {
                            line(px, high, px, top, color, wick)
                            line(px, bottom, px, low, color, wick)
                        } else line(px, high, px, low, color, wick)
                    }
                    if (!hollow) rect(left, top, right, bottom, color)
                    if (hollow || style.borders && bodyWidth > 2 * d) {
                        drawRect(if (hollow) color else color.copy(alpha = 0.85f), Offset(left, top),
                            Size(bodyWidth, bottom - top), style = Stroke(wick))
                    }
                }
            }
            if (isLine && !lastX.isNaN()) {
                val stroke = Stroke(width = 1.85f * d, cap = StrokeCap.Round)
                if (mode == ChartType.AREA || mode == ChartType.BASELINE) {
                    val y = if (mode == ChartType.BASELINE) center else mainBottom
                    fillPath.lineTo(lastX, y)
                    fillPath.lineTo(firstX, y)
                    fillPath.close()
                }
                if (mode == ChartType.BASELINE) {
                    val split = center.coerceIn(axis.top, mainBottom)
                    val topColor = if (axis.inverted) colors.down else colors.up
                    val bottomColor = if (axis.inverted) colors.up else colors.down
                    clipRect(0f, axis.top, w, split) {
                        drawPath(fillPath, topColor.copy(alpha = 0.17f))
                        drawPath(closePath, topColor, style = stroke)
                    }
                    clipRect(0f, split, w, mainBottom) {
                        drawPath(fillPath, bottomColor.copy(alpha = 0.17f))
                        drawPath(closePath, bottomColor, style = stroke)
                    }
                    line(0f, center, w, center, colors.muted, dash = dashed)
                } else {
                    if (mode == ChartType.AREA) drawPath(fillPath, Brush.verticalGradient(
                        listOf(colors.line.copy(alpha = 0.38f), colors.line.copy(alpha = 0.015f)),
                        startY = axis.top, endY = mainBottom,
                    ))
                    drawPath(closePath, colors.line, style = stroke)
                }
            }
        }
    }

    fun currentPrice() {
        if (view.revealed == 0 || !style.lastPrice) return
        val y = frame.main.y(frame.mark)
        if (y !in frame.main.top..frame.main.bottom) return
        val index = view.revealed - 1
        val dir = if (view.revealed == frame.history.size) frame.history.tickDirection else {
            val current = frame.history[index]
            current.close.compareTo(if (index > 0) frame.history[index - 1].close else current.open)
        }
        val c = if (dir >= 0) colors.up else colors.down
        line(0f, y, w, y, c.copy(alpha = 0.85f), max(1f, d), smallDash)
        if (scope.size.width > w + 8 * d) {
            label(frame.main.label(frame.mark), w + 1 * d, y, colors.onAccent, bg = c, bold = true, size = 11.5f)
        }
    }
}
