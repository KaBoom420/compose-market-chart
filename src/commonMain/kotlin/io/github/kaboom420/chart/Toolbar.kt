package io.github.kaboom420.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun Enum<*>.title(): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
internal fun UiText(value: String, color: Color, modifier: Modifier = Modifier, bold: Boolean = false, size: Int = 13) {
    BasicText(value, modifier, style = TextStyle(
        color = color, fontSize = size.sp, lineHeight = (size + 5).sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    ))
}

@Composable
internal fun Chip(name: String, colors: ChartColors, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = when { !enabled -> colors.muted.copy(alpha = 0.4f); active -> colors.selection; else -> colors.text }
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (active) colors.selection.copy(alpha = 0.15f) else colors.surface)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp)) {
        BasicText(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(
            color = ink, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp,
        ))
    }
}

@Composable
internal fun Input(value: String, name: String, colors: ChartColors, modifier: Modifier = Modifier, change: (String) -> Unit) {
    val field = rememberTextFieldState(value)
    val update by rememberUpdatedState(change)
    val last by rememberUpdatedState(value)
    LaunchedEffect(value) {
        if (field.text.toString() != value) field.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { if (last != it) update(it) }
    }
    BasicTextField(
        field,
        modifier.clip(RoundedCornerShape(6.dp)).background(colors.background)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
            .semantics { contentDescription = name }.padding(horizontal = 11.dp, vertical = 9.dp),
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.selection),
        textStyle = TextStyle(fontSize = 13.sp, color = colors.text),
        decorator = { inner ->
            Box { if (field.text.isEmpty()) UiText(name, colors.muted); inner() }
        },
    )
}

@Composable
internal fun Title(label: String, c: ChartColors) =
    UiText(label, c.muted, Modifier.padding(top = 8.dp), true, 12)

@Composable
internal fun Group(body: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        body()
    }
}

/**
 * Optional Compose controls. Use this independently with [ChartEditor] or pass the same
 * [controls] directly to [MarketChart] for automatic placement.
 *
 * @param state The chart being manipulated.
 * @param controls Shared settings and study list.
 * @param revealed Number of raw bars eligible for display.
 * @param modifier Place the toolbar in a row of your choice.
 */
@Composable
public fun ChartToolbar(
    state: ChartState,
    controls: ChartControls,
    revealed: Int,
    modifier: Modifier = Modifier,
) {
    val c = controls.options.colors
    Row(modifier.fillMaxWidth().background(c.background).horizontalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val symbol = controls.options.symbol
        if (symbol.isNotBlank()) UiText(symbol, c.text, Modifier.padding(horizontal = 6.dp), true, 14)
        Chip("Indicators" + if (controls.studies.isEmpty()) "" else "  ${controls.studies.size}", c,
            controls.menu == ChartMenu.STUDIES || controls.menu == ChartMenu.CATALOGUE) {
            if (controls.studies.isEmpty()) controls.edit() else controls.menu = ChartMenu.STUDIES
        }
        Chip("Settings", c, controls.menu == ChartMenu.APPEARANCE) { controls.menu = ChartMenu.APPEARANCE }
        Chip(if (state.tool == Tool.CURSOR) "Draw" else state.tool.title(), c, state.tool != Tool.CURSOR) {
            controls.menu = ChartMenu.DRAWINGS
        }
        Chip("Undo", c, enabled = state.canUndo, onClick = state::undo)
        Chip("Redo", c, enabled = state.canRedo, onClick = state::redo)
        state.selectionName?.let { label -> Chip("Delete $label", c, active = true) { state.deleteSelection() } }
        Chip("Fit", c, enabled = revealed > 0) { state.fit(revealed) }
        Chip("Reset", c, onClick = state::reset)
        Chip("Follow", c, state.following, onClick = state::follow)
    }
}

/**
 * Draw the active control panel inside a chart-sized Box. Has no content when [ChartControls.menu]
 * is null. Use the same [state] and [controls] as [ChartToolbar] and [MarketChart].
 */
@Composable
public fun ChartEditor(state: ChartState, controls: ChartControls, modifier: Modifier = Modifier) {
    val page = controls.menu ?: return
    val c = controls.options.colors
    val corner = RoundedCornerShape(15.dp)
    fun close() { controls.menu = null }
    Box(modifier.fillMaxSize().background(Color(0x67040910)).onPreviewKeyEvent {
        if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { close(); true } else false
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = ::close))
        Column(Modifier.padding(10.dp).widthIn(max = 540.dp).fillMaxWidth().heightIn(max = 600.dp)
            .testTag("chart:editor").shadow(18.dp, corner).clip(corner).background(c.panel)
            .border(1.dp, c.border, corner).padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val title = when (page) {
                    ChartMenu.APPEARANCE -> "Chart settings"
                    ChartMenu.STUDIES -> "On this chart"
                    ChartMenu.CATALOGUE -> if (controls.editing == null) "Indicators" else "Indicator settings"
                    ChartMenu.DRAWINGS -> "Drawing tools"
                }
                UiText(title, c.text, Modifier.weight(1f), true, 17)
                Chip("Done", c, active = true, onClick = ::close)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            key(page, controls.editing) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    when (page) {
                        ChartMenu.APPEARANCE -> Appearance(controls, state)
                        ChartMenu.DRAWINGS -> DrawingTools(controls, state)
                        ChartMenu.STUDIES -> ActiveStudies(controls, state)
                        ChartMenu.CATALOGUE -> Catalogue(controls, state)
                    }
                    Spacer(Modifier.size(2.dp))
                }
            }
        }
    }
}

@Composable
private fun Appearance(controls: ChartControls, state: ChartState) {
    val o = controls.options
    val c = o.colors
    Title("Chart type", c)
    Group {
        for (v in ChartType.entries) {
            val name = if (v == ChartType.OHLC || v == ChartType.HLC) v.name else v.title()
            Chip(name, c, o.type == v) { controls.options = o.copy(type = v) }
        }
    }
    Title("Price scale", c)
    Group {
        for (v in PriceScale.entries) Chip(v.title(), c, o.scale == v) {
            controls.options = o.copy(scale = v); state.resetPrice()
        }
        Chip("Invert", c, o.inverted) { controls.options = o.copy(inverted = !o.inverted) }
        Chip("Auto", c, state.priceZoom == 1.0 && o.priceRange == null) {
            state.resetPrice(); controls.options = o.copy(priceRange = null)
        }
    }
    Title("Display", c)
    Group {
        Chip("OHLC", c, o.showOhlc) { controls.options = o.copy(showOhlc = !o.showOhlc) }
        Chip("Legend", c, o.legend) { controls.options = o.copy(legend = !o.legend) }
        Chip("Volume", c, o.volume) { controls.options = o.copy(volume = !o.volume) }
        Chip("Last price", c, o.lastPrice) { controls.options = o.copy(lastPrice = !o.lastPrice) }
        Chip("Wicks", c, o.wicks) { controls.options = o.copy(wicks = !o.wicks) }
        Chip("Borders", c, o.borders) { controls.options = o.copy(borders = !o.borders) }
        Chip("Crosshair", c, o.crosshair) { controls.options = o.copy(crosshair = !o.crosshair) }
        Chip("Vertical grid", c, o.gridX) { controls.options = o.copy(gridX = !o.gridX) }
        Chip("Horizontal grid", c, o.gridY) { controls.options = o.copy(gridY = !o.gridY) }
        Chip("Trades", c, o.showTrades) { controls.options = o.copy(showTrades = !o.showTrades) }
        Chip("Fit trades", c, o.fitTrades) { controls.options = o.copy(fitTrades = !o.fitTrades) }
        Chip("Trade labels", c, o.tradeLabels) { controls.options = o.copy(tradeLabels = !o.tradeLabels) }
        Chip("Drawings", c, o.showDrawings) { controls.options = o.copy(showDrawings = !o.showDrawings) }
    }
    Title("Palette", c)
    Group {
        Chip("Dark", c, c == ChartColors.Dark) { controls.options = o.copy(colors = ChartColors.Dark) }
        Chip("Light", c, c == ChartColors.Light) { controls.options = o.copy(colors = ChartColors.Light) }
        Chip("Ocean", c) { controls.options = o.copy(colors = ChartColors.Dark.copy(up = chartPalette[6], down = chartPalette[2])) }
        Chip("High contrast", c) {
            controls.options = o.copy(colors = ChartColors.Dark.copy(background = Color.Black, up = Color(0xFF3DE6FF), down = Color(0xFFFFAB3D)))
        }
    }
    Title("Precision and spacing", c)
    Group {
        Chip("− decimals", c, enabled = o.decimals > 0) { controls.options = o.copy(decimals = o.decimals - 1) }
        UiText(decimal(1.0, o.decimals), c.text, Modifier.padding(6.dp))
        Chip("+ decimals", c, enabled = o.decimals < 10) { controls.options = o.copy(decimals = o.decimals + 1) }
        Chip("Narrower", c) { controls.options = o.copy(bodyFraction = maxOf(0.1f, o.bodyFraction - 0.08f)) }
        Chip("Wider", c) { controls.options = o.copy(bodyFraction = minOf(1f, o.bodyFraction + 0.08f)) }
    }
    Title("Fixed UTC offset in minutes", c)
    Group {
        Chip("−30", c, enabled = o.utcOffsetMinutes >= -1050) {
            controls.options = o.copy(utcOffsetMinutes = o.utcOffsetMinutes - 30)
        }
        Chip("UTC (${o.utcOffsetMinutes})", c, o.utcOffsetMinutes == 0) { controls.options = o.copy(utcOffsetMinutes = 0) }
        Chip("+30", c, enabled = o.utcOffsetMinutes <= 1050) {
            controls.options = o.copy(utcOffsetMinutes = o.utcOffsetMinutes + 30)
        }
    }
}

@Composable
private fun DrawingTools(controls: ChartControls, state: ChartState) {
    val c = controls.options.colors
    Title("Select a tool, then click or drag on the price pane", c)
    UiText("Select an object with the cursor, then press Delete or use the Delete button.", c.muted)
    Group {
        for (tool in Tool.entries) Chip(tool.title(), c, tool == state.tool) { state.tool = tool; controls.menu = null }
    }
    Title("Drawing style", c)
    Swatches(state.drawingColor) { state.drawingColor = it }
    Input(state.note, "Text for the next annotation", c, Modifier.fillMaxWidth()) { state.note = it.take(240) }
    Group {
        Chip("Magnet", c, state.magnet) { state.magnet = !state.magnet }
        Chip("Keep drawing", c, state.stayInTool) { state.stayInTool = !state.stayInTool }
        Chip("Undo", c, enabled = state.canUndo, onClick = state::undo)
        Chip("Redo", c, enabled = state.canRedo, onClick = state::redo)
        state.selectionName?.let { label -> Chip("Delete $label", c, active = true) { state.deleteSelection() } }
        Chip("Clear unlocked", c, enabled = state.drawings.any { !it.locked }) {
            state.replaceDrawings(state.drawings.filter(Drawing::locked))
        }
    }
    if (state.drawings.isNotEmpty()) Title("Objects", c)
    for ((i, drawing) in state.drawings.withIndex()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            UiText("${drawing.tool.title()} · ${drawing.start.bar}", drawing.color,
                Modifier.weight(1f).clickable(enabled = !drawing.locked, onClickLabel = "Select drawing") {
                    state.selectDrawing(i)
                    controls.menu = null
                }.padding(vertical = 8.dp), true)
            Chip(if (drawing.locked) "Unlock" else "Lock", c, drawing.locked) {
                state.edit(i, drawing.copy(locked = !drawing.locked))
            }
            Chip("Color", c, enabled = !drawing.locked) { state.edit(i, drawing.copy(color = state.drawingColor)) }
            Chip("Remove", c, enabled = !drawing.locked) { state.remove(i) }
        }
    }
}

@Composable
internal fun Swatches(selected: Color, onClick: (Color) -> Unit) {
    Group {
        for ((i, color) in chartPalette.withIndex()) {
            val border = if (selected == color) Modifier.border(2.dp, color, CircleShape) else Modifier
            Box(Modifier.size(30.dp).clip(CircleShape).clickable(onClickLabel = "Color ${i + 1}") { onClick(color) }
                .then(border).padding(5.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun ActiveStudies(controls: ChartControls, state: ChartState) {
    val c = controls.options.colors
    Group {
        Chip("Add indicator", c, true) { controls.edit() }
        if (controls.studies.isNotEmpty()) {
            val show = controls.studies.none { it.visible }
            Chip(if (show) "Show all" else "Hide all", c) {
                state.editStudies(controls) { studies.filter { it.visible != show }.forEach { toggle(it.key) } }
            }
        }
    }
    for ((i, study) in controls.studies.withIndex()) {
        val spec = controls.definition(study.id)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.background).padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            UiText("${i + 1}. ${spec?.name ?: study.id}", if (study.visible) c.text else c.muted, bold = true)
            if (spec != null) {
                val params = spec.parameters.map { parameter ->
                    val value = study.values[parameter.name] ?: parameter.default
                    "${parameter.name} ${value.toString().removeSuffix(".0")}"
                }
                val source = (study.source ?: spec.source)?.name ?: "OHLCV"
                val destination = if (study.overlay ?: spec.overlay) "Price" else "Pane"
                val tone = study.colors.firstOrNull() ?: chartPalette[i % chartPalette.size]
                UiText((params + source + destination).joinToString("   ·   "), if (study.visible) tone else c.muted, size = 12)
            }
            Group {
                Chip(if (study.visible) "Hide" else "Show", c, study.visible) { state.editStudies(controls) { toggle(study.key) } }
                Chip("Select", c, enabled = study.visible) {
                    state.selectStudy(controls, study.key)
                    controls.menu = null
                }
                Chip("Edit", c, enabled = spec != null) { controls.edit(study.key) }
                Chip("Up", c, enabled = i > 0) { state.editStudies(controls) { move(study.key, i - 1) } }
                Chip("Down", c, enabled = i < controls.studies.lastIndex) { state.editStudies(controls) { move(study.key, i + 1) } }
                Chip("Remove", c) { state.editStudies(controls) { remove(study.key) } }
            }
        }
    }
}

@Composable
private fun Catalogue(controls: ChartControls, state: ChartState) {
    val c = controls.options.colors
    val library = controls.library
    if (library == null) {
        UiText("Add KMP Market Indicators to use the built-in studies.", c.text, bold = true, size = 15)
        UiText("Install the GitHub release repository, then add this dependency to your source set.", c.muted)
        SelectionContainer {
            UiText("implementation(\"io.github.kaboom420:kmp-market-indicators:0.1.0\")", c.selection)
        }
        UiText("JVM and Android discover the provider automatically. On iOS and WebAssembly, pass library = Studies to rememberChartControls.", c.muted)
        return
    }
    val current = controls.studies.find { it.key == controls.editing }
    var selected by remember { mutableStateOf(current?.let { controls.definition(it.id) }) }
    val spec = selected
    if (spec != null) {
        StudyEditor(controls, state, spec, current) {
            if (current != null) controls.menu = ChartMenu.STUDIES else selected = null
        }
        return
    }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    Input(search, "Search by name or symbol", c, Modifier.fillMaxWidth().testTag("chart:search")) { search = it }
    Group {
        for (name in listOf("") + library.all.map { it.group }.distinct()) {
            Chip(name.ifEmpty { "All" }, c, filter == name) { filter = name }
        }
    }
    val matches = library.all.filter {
        (filter.isEmpty() || filter == it.group) && (it.id.contains(search.trim(), true) || it.name.contains(search.trim(), true))
    }
    Title("${matches.size} results", c)
    for (item in matches) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { selected = item }
            .padding(vertical = 8.dp, horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            UiText(item.id, c.selection, Modifier.widthIn(min = 70.dp), true)
            UiText(item.name, c.text, Modifier.weight(1f))
            Chip("Add", c) {
                state.editStudies(controls) { add(item.id) }
                controls.menu = null
            }
        }
    }
}
