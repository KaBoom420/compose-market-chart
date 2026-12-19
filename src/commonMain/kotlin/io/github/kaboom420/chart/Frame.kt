package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.Instant

internal fun decimal(value: Double, digits: Int, signed: Boolean = false): String {
    if (!value.isFinite()) return "—"
    val unit = 10.0.pow(digits)
    if (abs(value) * unit >= Long.MAX_VALUE.toDouble()) return value.toString()
    val scaled = (abs(value) * unit).roundToLong()
    val sign = if (scaled == 0L) "" else if (value < 0) "−" else if (signed) "+" else ""
    if (digits == 0) return sign + scaled
    val padded = scaled.toString().padStart(digits + 1, '0')
    return sign + padded.dropLast(digits) + "." + padded.takeLast(digits)
}

internal fun compact(value: Double, decimals: Int = 2): String = when {
    abs(value) >= 1e12 -> decimal(value / 1e12, 2) + "T"
    abs(value) >= 1e9 -> decimal(value / 1e9, 2) + "B"
    abs(value) >= 1e6 -> decimal(value / 1e6, 2) + "M"
    abs(value) >= 1e4 -> decimal(value / 1e3, 2) + "K"
    else -> decimal(value, decimals)
}

private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal fun ChartOptions.date(time: Long, detailed: Boolean, duration: Long = 0): String {
    timeLabel?.let { return it(time, detailed) }
    val shifted = time + utcOffsetMinutes * 60_000L
    val iso = Instant.fromEpochMilliseconds(shifted).toString()
    if (iso.getOrNull(4) != '-' || iso.length < 19) return iso
    val month = months[iso.substring(5, 7).toInt() - 1]
    val day = iso.substring(8, 10)
    val year = iso.substring(0, 4)
    val minute = iso.substring(11, 16)
    return when {
        detailed -> "$day $month $year  $minute" + if (duration in 1..59_999) iso.substring(16, 19) else ""
        duration > 400L * 86_400_000 -> "$month $year"
        duration > 7L * 86_400_000 || minute == "00:00" -> "$day $month"
        duration > 86_400_000 -> "$day $month  $minute"
        duration > 0 && duration < 600_000 -> iso.substring(11, 19)
        else -> minute
    }
}

internal class Extent {
    var low = Double.POSITIVE_INFINITY
    var high = Double.NEGATIVE_INFINITY
    fun include(x: Double) {
        if (x.isFinite()) { low = min(low, x); high = max(high, x) }
    }
    fun include(range: ClosedFloatingPointRange<Double>?) {
        if (range == null) return
        include(range.start)
        include(range.endInclusive)
    }
    fun include(plots: List<Plot>, window: Viewport) {
        for (p in plots) {
            if (!p.visible || !p.includeInScale) continue
            include(p.samples.range(window))
            if (p.type == PlotType.HISTOGRAM || p.type == PlotType.AREA) include(p.baseline)
        }
    }
}

internal class Axis(
    val top: Float, val bottom: Float, minPrice: Double, maxPrice: Double,
    private val precision: Int,
    scale: PriceScale = PriceScale.LINEAR, private val reference: Double = 0.0, val inverted: Boolean = false,
    zoom: Double = 1.0, offset: Double = 0.0, marginTop: Double = 0.0, marginBottom: Double = 0.0,
) {
    val height = max(0.01f, bottom - top)
    val mode = when {
        scale == PriceScale.LOGARITHMIC && minPrice <= 0.0 -> PriceScale.LINEAR
        (scale == PriceScale.PERCENT || scale == PriceScale.INDEXED) && reference <= 0.0 -> PriceScale.LINEAR
        else -> scale
    }
    private fun transform(value: Double): Double = if (mode == PriceScale.LOGARITHMIC) ln(max(value, 1e-300)) else value
    private fun inverse(x: Double): Double = if (mode == PriceScale.LOGARITHMIC) exp(x) else x
    private val base = transform(minPrice)
    private val roof = transform(maxPrice)
    private val padding = if (mode == PriceScale.LOGARITHMIC) 0.001 else max(abs(minPrice) * 0.001, 10.0.pow(-precision))
    private val raw = if (roof > base) roof - base else padding * 2
    private val span = raw / (1.0 - marginTop - marginBottom) / zoom
    private val mid = (base + roof) * 0.5 + span * ((marginTop - marginBottom) / 2.0 + offset) * (if (inverted) -1 else 1)
    private val lo = mid - span * 0.5

    fun y(value: Double): Float {
        val fraction = ((transform(value) - lo) / span).coerceIn(-100.0, 101.0)
        return if (inverted) top + (fraction * height).toFloat() else bottom - (fraction * height).toFloat()
    }
    fun price(y: Float): Double {
        val fraction = if (inverted) (y - top) / height else (bottom - y) / height
        return inverse(lo + fraction * span)
    }
    fun label(value: Double, digits: Int = precision): String = when (mode) {
        PriceScale.PERCENT -> decimal(100 * (value / reference - 1), 2, true) + "%"
        PriceScale.INDEXED -> decimal(100 * value / reference, 2)
        else -> decimal(value, digits)
    }

    fun ticks(count: Int): List<Pair<Float, String>> {
        if (mode == PriceScale.LOGARITHMIC) {
            return (0 until count).map {
                val y = top + height * (it + 0.5f) / count
                y to label(price(y))
            }
        }
        val exact = span / max(1, count)
        val power = 10.0.pow(floor(log10(exact)))
        val rough = exact / power
        val step = power * when { rough <= 1.2 -> 1.0; rough <= 2.4 -> 2.0; rough <= 3.2 -> 2.5; rough <= 6.0 -> 5.0; else -> 10.0 }
        if (step <= 0.0 || !step.isFinite()) return emptyList()
        val decimals = max(precision, ceil(-log10(step)).toInt() + if (rough > 2.4 && rough <= 3.2) 1 else 0).coerceAtMost(10)
        val first = ceil(lo / step)
        val out = ArrayList<Pair<Float, String>>()
        for (i in 0..(2 * count + 1)) {
            val value = step * (first + i)
            if (value > lo + span) break
            val label = label(value, decimals)
            if (out.lastOrNull()?.second != label) out.add(y(value) to label)
        }
        return out
    }
}

internal data class PaneFrame(val config: Pane, val axis: Axis)
internal data class BarTile(val first: Int, val last: Int, val candle: Candle, val body: Candle)
internal data class TradeRect(val trade: Trade, val bounds: Rect, val stopY: Float?, val entryY: Float, val endY: Float)
internal class Frame(
    val history: PriceHistory,
    val view: Viewport,
    val main: Axis,
    val panes: List<PaneFrame>,
    val tiles: List<BarTile>,
    val maxVolume: Double,
    val mark: Double,
    val baseline: Double,
    val duration: Long,
    val positions: List<TradeRect>,
    val clusters: List<TradeCluster>,
    val options: ChartOptions,
    val density: Float,
) {
    val studyHits = StudyHits()
    val height: Float get() = panes.lastOrNull()?.axis?.bottom ?: main.bottom
    fun axisAt(y: Float): Axis = if (y < main.bottom) main else panes.firstOrNull { it.axis.bottom >= y }?.axis ?: main
    fun anchor(pos: Offset, magnet: Boolean): Anchor? {
        val i = view.nearest(pos.x) ?: return null
        val p = main.price(pos.y.coerceIn(main.top, main.bottom))
        if (!p.isFinite()) return null
        if (!magnet) return Anchor(i, p)
        val b = history[i]
        val near = listOf(b.open, b.high, b.low, b.close).minBy { abs(main.y(it) - pos.y) }
        return Anchor(i, near)
    }
    fun tradeAt(pos: Offset): TradeRect? {
        if (pos.x !in 0f..view.width || pos.y !in main.top..main.bottom) return null
        return positions.lastOrNull { it.bounds.inflate(density * 3f).contains(pos) }
    }
    fun stopAt(pos: Offset): TradeRect? = positions.lastOrNull {
        val stop = it.stopY
        stop != null && pos.x in it.bounds.left..it.bounds.right && abs(stop - pos.y) < 6f * density
    }
}

internal fun frame(
    history: PriceHistory, state: ChartState, width: Float, height: Float, density: Float,
    options: ChartOptions, revealed: Int, plots: List<Plot>, panes: List<Pane>, book: TradeBook?,
): Frame {
    val view = state.viewport(revealed, max(1f, width), options.rightPadding)
    val active = panes.filter(Pane::visible)
    val totalWeight = active.sumOf { it.weight.toDouble() }.toFloat()
    val sub = min(0.68f, totalWeight * options.paneFraction)
    val bottom = height * (1f - sub)
    val tiles = ArrayList<BarTile>()
    var volume = 0.0
    val extent = Extent()
    history.visit(view) { start, until, b ->
        val body = if (options.type == ChartType.HEIKIN_ASHI) history.project(start, until, b) else b
        extent.include(body.low)
        extent.include(body.high)
        volume = max(volume, b.volume)
        tiles.add(BarTile(start, until - 1, b, body))
    }
    val reference = options.reference ?: tiles.firstOrNull()?.candle?.let { history[view.start].close } ?: 0.0
    val mark = if (revealed == 0) 0.0 else history[revealed - 1].close
    extent.include(plots, view)
    val positions = mutableListOf<Trade>()
    val clusters = mutableListOf<TradeCluster>()
    if (options.showTrades && book != null) {
        book.visit(view, 4 * density, { cluster ->
            clusters.add(cluster)
            if (options.fitTrades) { extent.include(cluster.low); extent.include(cluster.high) }
        }) { t ->
            positions.add(t)
            if (options.fitTrades) t.levels(mark, extent::include)
        }
    }
    if (!extent.low.isFinite()) { extent.include(0.0); extent.include(1.0) }
    val range = options.priceRange
    val main = Axis(
        0f, bottom, range?.start ?: extent.low, range?.endInclusive ?: extent.high,
        options.decimals, options.scale, reference, options.inverted, state.priceZoom, state.priceOffset,
        if (range != null) 0.0 else if (options.showOhlc) 0.14 else 0.08,
        if (range != null) 0.0 else if (options.volume) 0.21 else 0.08,
    )
    var top = bottom
    val lower = active.map { p ->
        val h = height * sub * p.weight / totalWeight
        val limits = Extent()
        limits.include(p.plots, view)
        p.guides.forEach { limits.include(it.value) }
        if (!limits.low.isFinite()) { limits.include(0.0); limits.include(1.0) }
        val axis = Axis(
            top, top + h, p.range?.start ?: limits.low, p.range?.endInclusive ?: limits.high, p.decimals,
            marginTop = if (p.range == null) 0.22 else 0.0, marginBottom = if (p.range == null) 0.09 else 0.0,
        )
        top += h
        PaneFrame(p, axis)
    }
    val boxes = positions.map { t ->
        var lo = t.entry.price
        var hi = lo
        t.levels(mark) { lo = min(lo, it); hi = max(hi, it) }
        val x0 = (view.x(t.entry.bar) - view.spacing.toFloat() / 2).coerceAtLeast(-1f)
        val end = t.exit?.bar ?: (revealed - 1)
        val x1 = (view.x(end) + view.spacing.toFloat() / 2).coerceAtMost(view.width + 1f)
        val bounds = Rect(x0, min(main.y(lo), main.y(hi)), max(x0 + 2f, x1), max(main.y(lo), main.y(hi)))
        TradeRect(t, bounds, t.stop?.let(main::y), main.y(t.entry.price), main.y(t.exit?.price ?: mark))
    }
    val duration = if (view.endExclusive > view.start) history[view.endExclusive - 1].time - history[view.start].time else 0L
    return Frame(history, view, main, lower, tiles, volume, mark, reference, duration, boxes, clusters, options, density)
}
