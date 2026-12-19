package io.github.kaboom420.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.kaboom420.indicators.Source
import io.github.kaboom420.indicators.StudySpec

@Composable
internal fun StudyEditor(
    controls: ChartControls, state: ChartState, spec: StudySpec, current: ChartStudy?, back: () -> Unit,
) {
    val c = controls.options.colors
    fun base(value: Double) = value.toString().removeSuffix(".0")
    var draft by remember(spec, current) { mutableStateOf(current ?: ChartStudy("new", spec.id)) }
    var params by remember(spec, current) {
        mutableStateOf((spec.defaults + draft.values).mapValues { base(it.value) })
    }
    var levels by remember(spec, current) { mutableStateOf((draft.levels ?: spec.levels).joinToString(", ", transform = ::base)) }
    var error by remember { mutableStateOf("") }
    UiText(spec.name, c.text, bold = true, size = 16)
    if (spec.parameters.isNotEmpty()) Title("Inputs", c)
    for (p in spec.parameters) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            UiText(p.name, c.text, Modifier.weight(1f))
            Input(params[p.name].orEmpty(), p.name, c, Modifier.weight(1f).testTag("chart:input:${p.name}")) {
                params = params + (p.name to it.trim().take(24))
            }
        }
    }
    if (spec.source != null) {
        Title("Source", c)
        Group {
            for (field in Source.entries) {
                Chip(field.name, c, field == (draft.source ?: spec.source)) { draft = draft.copy(source = field) }
            }
        }
    }
    Title("Display", c)
    val overlay = draft.overlay ?: spec.overlay
    Group {
        Chip("Price", c, overlay) { draft = draft.copy(overlay = true) }
        Chip("Separate pane", c, !overlay) { draft = draft.copy(overlay = false) }
        Chip("Channel fill", c, draft.fill) { draft = draft.copy(fill = !draft.fill) }
        for (dp in listOf(1f, 1.6f, 2f, 3f, 4f)) {
            Chip("${base(dp.toString().toDouble())} dp", c, draft.width == dp.dp) { draft = draft.copy(width = dp.dp) }
        }
    }
    if (!overlay) {
        Input(levels, "Guide levels, comma separated", c, Modifier.fillMaxWidth()) { levels = it.take(128) }
    }
    Group {
        Chip("Default style", c, draft.style == null) { draft = draft.copy(style = null) }
        for (kind in PlotType.entries) Chip(kind.title(), c, draft.style == kind) { draft = draft.copy(style = kind) }
    }
    for ((i, name) in spec.outputs.withIndex()) {
        val visible = i !in draft.hiddenOutputs
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            UiText(name, c.text, Modifier.weight(1f).padding(vertical = 5.dp), true)
            Chip(if (visible) "Hide line" else "Show line", c, visible) {
                draft = draft.copy(hiddenOutputs = if (visible) draft.hiddenOutputs + i else draft.hiddenOutputs - i)
            }
        }
        val ink = List(spec.outputs.size) { j -> draft.colors.getOrNull(j) ?: chartPalette[j % chartPalette.size] }
        Swatches(ink[i]) { color -> draft = draft.copy(colors = ink.toMutableList().apply { set(i, color) }) }
    }
    if (error.isNotBlank()) UiText(error, c.down)
    Group {
        Chip(if (current == null) "Add to chart" else "Apply", c, true) {
            try {
                val numbers = params.mapValues { (key, value) ->
                    val n = value.replace(',', '.').toDoubleOrNull()
                    require(n != null && spec.parameters.first { it.name == key }.accepts(n)) { "Check $key" }
                    n
                }
                val lines = if (levels.isBlank()) emptyList() else levels.split(",").map { part ->
                    requireNotNull(part.trim().toDoubleOrNull()?.takeIf(Double::isFinite)) { "Check guide levels" }
                }
                val next = draft.copy(values = numbers, levels = lines)
                require(next.hiddenOutputs.size < spec.outputs.size) { "Show at least one line" }
                spec.open(numbers, next.source ?: spec.source)
                state.editStudies(controls) {
                    val entry = current ?: add(spec.id, numbers, next.source)
                    put(next.copy(key = entry.key))
                }
                controls.menu = null
            } catch (failure: IllegalArgumentException) {
                error = failure.message ?: "Check input values"
            }
        }
        Chip("Defaults", c) {
            draft = ChartStudy(draft.key, spec.id)
            params = spec.defaults.mapValues { base(it.value) }
            levels = spec.levels.joinToString(", ", transform = ::base)
            error = ""
        }
        Chip("Back", c, onClick = back)
    }
}
