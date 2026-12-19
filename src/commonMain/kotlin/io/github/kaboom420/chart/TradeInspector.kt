package io.github.kaboom420.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Reusable, theme-independent position card. The first tab shows execution details, followed
 * by all [Trade.tabs] which the caller chooses to pass. When using this outside [MarketChart],
 * call [Trade.asOf] first if the dataset contains future events.
 *
 * @param trade Visible snapshot of a simulated or recorded position.
 * @param mark Last observed price for open-position valuation.
 * @param modifier Placement and constraints for the floating card.
 * @param options Palette, quote name, time zone and price precision.
 * @param timeAt Map raw indices to times. Null displays indices instead.
 * @param pinned Whether the card remains when the pointer leaves.
 * @param onPin Toggle pinned state. If null, hide the pin control.
 * @param onDismiss Close this card. If null, hide the close control.
 * @param footer Optional custom Compose content such as links to a backtest or decision journal.
 */
@Composable
public fun TradeInspector(
    trade: Trade,
    mark: Double,
    modifier: Modifier = Modifier,
    options: ChartOptions = ChartOptions(),
    timeAt: ((Int) -> Long?)? = null,
    pinned: Boolean = false,
    onPin: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    footer: (@Composable (Trade) -> Unit)? = null,
) {
    val colors = options.colors
    val shape = RoundedCornerShape(12.dp)
    val net = trade.net(mark)
    val direction = if (trade.side == Side.LONG) colors.up else colors.down
    val accent = if (net >= 0.0) colors.up else colors.down
    val units = if (options.quote.isBlank()) "" else " ${options.quote}"
    var tab by remember(trade.id) { mutableIntStateOf(0) }
    val page = tab.coerceIn(0, trade.tabs.size)
    val name = if (options.symbol.isBlank()) trade.id else options.symbol.substringBefore('·').trim() + "  ·  #" + trade.id
    fun price(x: Double): String = decimal(x, options.decimals)
    fun whenAt(bar: Int): String = timeAt?.invoke(bar)?.let { options.date(it, true) } ?: "Bar $bar"
    @Composable fun caption(value: String, color: Color = colors.muted, strong: Boolean = false, modifier: Modifier = Modifier) {
        BasicText(value, modifier, style = TextStyle(
            color = color, fontSize = 12.sp, lineHeight = 17.sp,
            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        ))
    }
    @Composable fun field(key: String, value: String, color: Color = colors.text) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(key, Modifier.weight(1f), style = TextStyle(color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp))
            BasicText(value, Modifier.weight(1.7f, fill = false), style = TextStyle(
                color = color, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = options.priceFont,
            ))
        }
    }
    Column(
        modifier.width(360.dp).heightIn(max = 470.dp).testTag("chart:trade")
            .shadow(12.dp, shape).clip(shape).background(colors.panel).border(1.dp, colors.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.clip(RoundedCornerShape(5.dp)).background(direction.copy(alpha = 0.14f)).padding(6.dp, 3.dp)) {
                caption(trade.side.name, direction, true)
            }
            BasicText(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
            if (onPin != null) caption(if (pinned) "Unpin" else "Pin", colors.selection, true,
                Modifier.testTag("chart:pin").clickable(role = Role.Button, onClick = onPin).padding(5.dp))
            if (onDismiss != null) caption("Close", modifier = Modifier.testTag("chart:dismiss")
                .clickable(role = Role.Button, onClick = onDismiss).padding(4.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText(decimal(net, 2, true) + units, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = accent, fontSize = 20.sp, fontFamily = options.priceFont, fontWeight = FontWeight.Bold))
            caption(if (trade.exit == null) "OPEN  ·  Mark to market" else "CLOSED  ·  Net", colors.muted, true)
        }
        if (trade.tabs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0..trade.tabs.size) {
                    val text = if (i == 0) "Trade" else trade.tabs[i - 1].title
                    val active = page == i
                    caption(text, if (active) colors.text else colors.muted, active,
                        Modifier.testTag("chart:tab:$i").semantics { selected = active }
                            .clip(RoundedCornerShape(6.dp)).background(if (active) colors.surface else Color.Transparent)
                            .clickable(role = Role.Tab) { tab = i }.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
        key(trade.id, page) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (page == 0) {
                    field("Entered", whenAt(trade.entry.bar))
                    field("Entry price", price(trade.entry.price))
                    field("Size", decimal(trade.size, 8).trimEnd('0').trimEnd('.'))
                    trade.activeStop?.let { field("Stop", price(it), colors.down) }
                    trade.activeTarget?.let { field("Target", price(it), colors.up) }
                    trade.rewardRisk?.let { field("Initial R:R", "1 ∶ ${decimal(it, 2)}") }
                    if (trade.exit != null) {
                        field("Exited", whenAt(trade.exit.bar))
                        field("Exit price", price(trade.exit.price))
                        trade.exitReason?.let { field("Reason", it) }
                    } else field("Mark", price(mark))
                    field("Fees", decimal(trade.fees, 4) + units)
                    if (trade.cashFlows.isNotEmpty()) field("Cash flow", decimal(trade.cashFlows.sumOf { it.value }, 4, true) + units)
                    val exposure = abs(trade.entry.price * trade.size)
                    if (exposure > 0) field("Net / entry value", decimal(net / exposure * 100, 2, true) + "%", accent)
                    if (trade.changes.isNotEmpty()) {
                        caption("Protection history", colors.text, true, Modifier.padding(top = 10.dp, bottom = 4.dp))
                        for (change in trade.changes) field("Bar ${change.bar}",
                            (change.stop?.let(::price) ?: "—") + " / " + (change.target?.let(::price) ?: "—"))
                    }
                } else {
                    val item = trade.tabs[page - 1]
                    for (f in item.fields) {
                        val ink = when { f.emphasis > 0 -> colors.up; f.emphasis < 0 -> colors.down; else -> colors.text }
                        field(f.label, f.value, ink)
                    }
                    if (item.note.isNotBlank()) {
                        BasicText(item.note, Modifier.padding(top = if (item.fields.isEmpty()) 0.dp else 8.dp),
                            style = TextStyle(color = colors.text, fontSize = 13.sp, lineHeight = 19.sp))
                    }
                }
            }
        }
        footer?.invoke(trade)
    }
}
