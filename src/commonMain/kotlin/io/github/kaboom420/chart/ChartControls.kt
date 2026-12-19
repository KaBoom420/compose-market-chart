package io.github.kaboom420.chart

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kaboom420.indicators.Bar
import io.github.kaboom420.indicators.Source
import io.github.kaboom420.indicators.StudyLibrary
import io.github.kaboom420.indicators.StudyRunner
import io.github.kaboom420.indicators.StudySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext

/**
 * Discover the installed study library on JVM and Android. Native and Wasm callers can pass
 * their library explicitly to [ChartControls]. No calculation code is bundled in the chart core.
 */
public expect fun installedStudies(): StudyLibrary?

internal data class StudyRef(val owner: ChartControls, val key: String) {
    val value: ChartStudy? get() = owner.studies.find { it.key == key }
}

/** Available pages in the optional toolbar. */
public enum class ChartMenu {
    /** Chart, appearance and price-scale settings. */
    APPEARANCE,
    /** Manage the studies on this chart. */
    STUDIES,
    /** Drawing tools, magnet and history. */
    DRAWINGS,
    /** Search and edit studies. */
    CATALOGUE,
}

/**
 * Parameters and display style of one study instance.
 * @property key Unique local key. Several instances can use the same [id].
 * @property id Catalogue study identifier.
 * @property values Named numeric parameters. Omitted values use the catalogue defaults.
 * @property source Source for scalar studies, or null to use the catalogue default.
 * @property visible Hidden instances do not participate in drawing or scaling.
 * @property overlay Override the definition's target pane.
 * @property colors Line colors, cycled if shorter than the number of outputs.
 * @property width Line thickness.
 * @property style Optional shared plot-style override.
 * @property hiddenOutputs Indices of individually muted lines.
 * @property levels Optional replacement for the default horizontal guides.
 * @property fill Show channel fills for studies with a defined upper and lower boundary.
 */
public data class ChartStudy(
    public val key: String,
    public val id: String,
    public val values: Map<String, Double> = emptyMap(),
    public val source: Source? = null,
    public val visible: Boolean = true,
    public val overlay: Boolean? = null,
    public val colors: List<Color> = emptyList(),
    public val width: Dp = 1.6.dp,
    public val style: PlotType? = null,
    public val hiddenOutputs: Set<Int> = emptySet(),
    public val levels: List<Double>? = null,
    public val fill: Boolean = true,
) {
    init {
        require(key.isNotBlank() && id.isNotBlank() && width.value.isFinite() && width.value > 0)
        require(values.values.all { it.isFinite() } && levels.orEmpty().all { it.isFinite() })
    }
}

/**
 * State for the optional built-in controls. This class owns no price data or UI nodes.
 * @property library Optional study provider. Set explicitly on platforms without service discovery.
 * @param options Initial style.
 * @param studies Initial indicator list. Each instance needs its own stable key.
 */
public class ChartControls(
    public val library: StudyLibrary? = installedStudies(),
    options: ChartOptions = ChartOptions(),
    studies: List<ChartStudy> = emptyList(),
) {
    /** Effective display options. They take precedence over the chart's standalone options. */
    public var options: ChartOptions by mutableStateOf(options)

    /** Current configuration in drawing order. */
    public var studies: List<ChartStudy> by mutableStateOf(studies.toList())
        private set

    internal fun restore(snapshot: List<ChartStudy>) {
        studies = snapshot
        if (snapshot.none { it.key == editing }) editing = null
    }

    /** Current built-in editor or null when closed. */
    public var menu: ChartMenu? by mutableStateOf(null)

    /** Study instance currently being edited. */
    public var editing: String? by mutableStateOf(null)
        private set

    private var nextKey = 1L
    init { require(studies.map(ChartStudy::key).distinct().size == studies.size) }

    /** Find a study by identifier, independent of case. */
    public fun definition(id: String): StudySpec? = library?.all?.firstOrNull { it.id.equals(id, true) }

    /** Add an instance with a generated key. Returns a snapshot of the installed study. */
    public fun add(id: String, parameters: Map<String, Double> = emptyMap(), source: Source? = null): ChartStudy {
        var key: String
        do { key = "$id-${nextKey++}" } while (studies.any { it.key == key })
        val entry = ChartStudy(key, id, parameters, source)
        put(entry)
        return entry
    }

    /** Add or replace one instance, validating all inputs first. */
    public fun put(value: ChartStudy) {
        val spec = requireNotNull(definition(value.id)) { "Study ${value.id} is not installed" }
        require(value.hiddenOutputs.all { it in spec.outputs.indices })
        spec.open(value.values, value.source ?: spec.source)
        val index = studies.indexOfFirst { it.key == value.key }
        studies = if (index < 0) studies + value else studies.toMutableList().apply { set(index, value) }
    }

    /** Show or hide a single instance without deleting its parameters. */
    public fun toggle(key: String) {
        studies = studies.map { if (it.key == key) it.copy(visible = !it.visible) else it }
    }

    /** Remove one instance. */
    public fun remove(key: String) {
        studies = studies.filterNot { it.key == key }
        if (editing == key) editing = null
    }

    /** Move a study to [index], updating its order within the relevant pane or overlay stack. */
    public fun move(key: String, index: Int) {
        val from = studies.indexOfFirst { it.key == key }
        require(from >= 0 && index in studies.indices)
        studies = studies.toMutableList().apply { add(index, removeAt(from)) }
    }

    /** Open the parameter editor. Pass null to browse the catalogue. */
    public fun edit(key: String? = null) {
        require(key == null || studies.any { it.key == key })
        editing = key
        menu = ChartMenu.CATALOGUE
    }
}

/** Remember initial settings and an optional study provider for the current chart. */
@Composable
public fun rememberChartControls(
    options: ChartOptions = ChartOptions(),
    studies: List<ChartStudy> = emptyList(),
    library: StudyLibrary? = installedStudies(),
): ChartControls = remember(library) { ChartControls(library, options, studies) }

/**
 * Rendered study outputs. Use these with [MarketChart] directly when building a custom toolbar.
 * @property plots Lines on the price chart.
 * @property panes Independent indicator scales.
 * @property ribbons Channel fills.
 * @property errors Errors by study key, including missing source data.
 * @property pending Keys of studies being calculated.
 */
public data class StudyLayers(
    public val plots: List<Plot>,
    public val panes: List<Pane>,
    public val ribbons: List<Ribbon>,
    public val errors: Map<String, String>,
    public val pending: Set<String>,
)

internal val chartPalette = listOf(
    Color(0xFF61A1FF), Color(0xFFFFB752), Color(0xFFB88CFF), Color(0xFF22C4AB),
    Color(0xFFF06787), Color(0xFFE2DB7D), Color(0xFF6ACDF0), Color(0xFFB9C9DB),
)

internal class StudyBuffer(val runner: StudyRunner, val arrays: List<DoubleArray>) {
    var count: Int = 0
    var revision: Long = -1
    val plots = arrays.map { Samples(0, it::get) }
    fun hasCapacity(n: Int): Boolean = arrays.isNotEmpty() && n <= arrays[0].size
    fun accept(i: Int, x: Candle, final: Boolean) {
        val row = runner.update(Bar(x.time, x.open, x.high, x.low, x.close, x.volume, x.turnover, x.buyVolume), final)
        require(row == null || row.size == arrays.size) { "Incorrect output count" }
        for (k in arrays.indices) arrays[k][i] = row?.get(k) ?: Double.NaN
    }
    fun finish(from: Int, n: Int, version: Long) {
        plots.forEach { it.refreshTail(from, n) }
        count = n
        revision = version
    }

    fun incremental(history: PriceHistory): Boolean {
        val n = history.size
        val version = history.revision
        if (version == revision && n == count) return true
        val first = maxOf(0, count - 1)
        // Several ticks may arrive between two runs. Only the earliest change since our revision matters.
        val changed = if (version > revision) history.changedSince(revision) else null
        if (!hasCapacity(n) || n < count || changed == null || changed < first || n - count > 2048) return false
        for (i in first until n) accept(i, history[i], i < n - 1)
        finish(first, n, version)
        return true
    }
}

// Shared by every study for this revision. Capture mutable input on its owning dispatcher.
// Never move a reference to a caller's mutable list or index to the calculation dispatcher.
internal class StudySnapshot(private val history: PriceHistory) {
    val version = history.revision
    private val lock = Mutex()
    private var ready: CandleSource? = null

    private fun checkVersion() {
        if (version != history.revision) throw CancellationException("Price series changed during capture")
    }

    suspend fun bars(): CandleSource = lock.withLock {
        checkVersion()
        val source = history.source
        if (source is ImmutableCandleSource) return@withLock source
        ready?.let { return@withLock it }
        val copy = ArrayList<Candle>(history.size)
        for (i in 0 until history.size) {
            if (i > 0 && i % 2048 == 0) {
                yield()
                checkVersion()
            }
            copy.add(history[i])
        }
        checkVersion()
        candleSource(copy).also { ready = it }
    }
}

internal suspend fun calculateStudy(
    bars: CandleSource, spec: StudySpec, params: Map<String, Double>, source: Source?, version: Long,
): StudyBuffer {
    val n = bars.size
    val runner = spec.open(params, source ?: spec.source)
    val storage = StudyBuffer(runner, List(spec.outputs.size) { DoubleArray(n + minOf(8192, maxOf(32, n / 8))) })
    var available = false
    for (i in 0 until n) {
        if (i % 8192 == 0) {
            coroutineContext.ensureActive()
            yield()
        }
        storage.accept(i, bars[i], i < n - 1)
        if (!available && storage.arrays.any { it[i].isFinite() }) available = true
    }
    if (!available && n > 0 && (spec.id == "DELTA" || spec.id == "CVD")) {
        throw IllegalArgumentException("Requires taker buy volume")
    }
    storage.finish(0, n, version)
    return storage
}

@Composable
private fun StudyOutput(
    history: PriceHistory, snapshot: StudySnapshot, spec: StudySpec, item: ChartStudy,
): Pair<StudyBuffer?, String?> {
    val version = snapshot.version
    var result by remember(history, spec, item.values, item.source) { mutableStateOf<StudyBuffer?>(null) }
    var error by remember(history, spec, item.values, item.source) { mutableStateOf<String?>(null) }
    LaunchedEffect(history, version, spec, item.values, item.source) {
        try {
            error = null
            val old = result
            if (old == null || !old.incremental(history)) {
                val bars = snapshot.bars()
                val calculated = withContext(Dispatchers.Default) {
                    calculateStudy(bars, spec, item.values, item.source, version)
                }
                if (version == history.revision) result = calculated
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (version == history.revision) {
                result = null
                error = e.message ?: "Study calculation failed"
            }
        }
    }
    return result to error
}

/**
 * Compute all enabled studies without blocking the main composition on long histories.
 * A replacement of the most recent bar reuses the existing runner and the indexed outputs.
 * Full calculations read [ImmutableCandleSource] directly. For a live source they share
 * a snapshot captured in chunks on its owning thread, once per revision when needed.
 */
@Composable
public fun rememberStudyLayers(history: PriceHistory, controls: ChartControls): StudyLayers {
    val price = mutableListOf<Plot>()
    val panes = mutableListOf<Pane>()
    val ribbons = mutableListOf<Ribbon>()
    val errors = mutableMapOf<String, String>()
    val pending = mutableSetOf<String>()
    val snapshot = remember(history, history.revision) { StudySnapshot(history) }
    for ((number, item) in controls.studies.withIndex()) {
        if (!item.visible) continue
        val spec = controls.definition(item.id)
        if (spec == null) {
            errors[item.key] = "Install KMP Market Indicators for ${item.id}"
            continue
        }
        val (output, error) = key(item.key) { StudyOutput(history, snapshot, spec, item) }
        if (error != null) errors[item.key] = error
        else if (output == null) pending.add(item.key)
        if (output == null) continue
        val values = spec.parameters.map { item.values[it.name] ?: it.default }
        val label = listOf(item.id, values.joinToString("/") { it.toString().removeSuffix(".0") })
            .filter { it.isNotBlank() }.joinToString(" ")
        val colors = controls.options.colors
        val overlay = item.overlay ?: spec.overlay
        val samples = output.plots
        val lines = samples.mapIndexed { i, data ->
            val kind = item.style ?: when (i) {
                in spec.histogram -> PlotType.HISTOGRAM
                in spec.dots -> PlotType.DOTS
                else -> PlotType.LINE
            }
            val color = when {
                item.colors.isNotEmpty() -> item.colors[i % item.colors.size]
                kind == PlotType.HISTOGRAM -> colors.up
                spec.id == "SUPERTREND" || spec.id == "PSAR" -> if (i == 0) colors.up else colors.down
                else -> chartPalette[(i + number) % chartPalette.size]
            }
            val name = if (overlay && i == 0 || samples.size == 1) label else spec.outputs[i]
            Plot(if (!overlay && samples.size == 1) "" else name, data, color, kind, item.width,
                i !in item.hiddenOutputs, if (kind == PlotType.HISTOGRAM) colors.down else color).also { it.study = StudyRef(controls, item.key) }
        }
        val channel = if (!item.fill) emptyList() else when {
            spec.id == "ICHIMOKU" && lines.size == 4 && lines[2].visible && lines[3].visible ->
                listOf(Ribbon(samples[2], samples[3], lines[2].color.copy(alpha = 0.13f)))
            lines.size >= 3 && spec.outputs[1] == "Upper" && spec.outputs[2] == "Lower" && lines[1].visible && lines[2].visible ->
                listOf(Ribbon(samples[1], samples[2], lines[0].color.copy(alpha = 0.09f)))
            else -> emptyList()
        }
        if (overlay) {
            price.addAll(lines)
            ribbons.addAll(channel)
        } else {
            val levels = (item.levels ?: spec.levels).map { Guide(it, colors.muted.copy(alpha = 0.5f)) }
            panes.add(Pane(label, lines, levels, channel))
        }
    }
    return StudyLayers(price, panes, ribbons, errors, pending)
}
