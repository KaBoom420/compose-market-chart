# Trade cards, decisions and replay

[Home](../README.md) · [Integration](integration.md) · [Gallery](gallery.md)

![An open trade and a closed trade alongside the pinned inspector](assets/trades.png)

## Two lines to add a position

```kotlin
val position = Trade("paper-1", Side.LONG, Fill(5, 100.0), stop = 98.0, target = 106.0)
MarketChart(history, trades = listOf(position))
```

The fill index is zero-based on the original timeline. Positions retain their original indices at every zoom level. A position without an exit stays open and uses the latest **revealed** close as its mark. The three regions show initial risk, potential reward and the actual or current outcome. Original protection remains visible in faint bands. Later stop and target adjustments have dashed lines starting on their effective bars.

![Two longs, two shorts and an open position on generated candles](assets/outcomes.png)

On the default dark theme, a closed trade has a green fill for a gain and a red fill for a loss. A flat result uses the muted color. The vertical distance is the move between the two fills. The color follows the net after fees and cash flows, or `reportedNet` when supplied. A fee-only loss therefore shows a red exit line even at a flat price. Candle outlines preserve contrast. Rewinding before the exit restores a translucent live mark without disclosing the future result.

## Describe the full life of a trade

```kotlin
val position = Trade(
    id = "alpha",
    side = Side.SHORT,
    entry = Fill(bar = 5, price = 100.0, fee = 0.10),
    exit = Fill(bar = 11, price = 92.0, fee = 0.09),
    size = 2.0,
    stop = 104.0,
    target = 92.0,
    changes = listOf(Protection(7, 100.0, 92.0), Protection(10, 98.0, 92.0)),
    cashFlows = listOf(CashFlow(8, 1.0), CashFlow(11, -0.5)),
    exitReason = "Take profit",
    tabs = listOf(
        TradeTab("Decision", "Entered after the previous bar confirmed.", availableAt = 5),
        TradeTab("Market", fields = listOf(TradeField("Spread", "0.02")), availableAt = 5),
        TradeTab("Review", "Profit target reached after tightening the stop."),
    ),
)
```

For a linear position, gross P/L is the signed price difference times `size`. Fees at both fills are subtracted. Credits and debits use their own signs. The example has a gross gain of 16, fees of 0.19 and net cash credits of 0.5, resulting in **16.31**. Use `reportedNet` for the final net value of a contract with other settlement rules. It is hidden before exit. Supply authoritative results from your ledger and use proper decimal arithmetic for accounting. Chart coordinates use doubles.

## Control what replay can see

| `revealed` | Available to the card for the trade above |
| ---: | --- |
| 5 | No position yet |
| 6 | Open short, entry fee, initial protection, Decision and Market |
| 8 | First stop change |
| 9 | First cash credit |
| 11 | Second stop change, still open |
| 12 | Exit, exit fee, second cash flow and Review |

Pass `revealed` as an exclusive end. The same cutoff applies to price tiles, study display, trade hit testing, custom layer reads and the inspector. Use `position.asOf(revealed)` to request the same view in another screen. Tabs without `availableAt` are hidden by default until the exit. A host-supplied layer or callback can read its own external data, so keep external calculations causal. A visibility mask cannot fix a strategy that already knows the future.

```kotlin
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.kaboom420.chart.*

@Composable
fun Review(history: PriceHistory, positions: TradeBook) {
    val player = remember(history) { BarReplay(history.size, start = minOf(history.size, 6)) }
    val chart = rememberChartState()
    Column {
        MarketChart(history, Modifier.fillMaxWidth().weight(1f), chart,
            tradeBook = positions, revealed = player.revealed)
        ReplayBar(player)
    }
}
```

One `ReplayBar` drives one `BarReplay`. Share its cursor across views with identical bar timelines. For a custom controller, omit the built-in bar and call `play`, `tick`, `step` and `seek`. A seek or manual step pauses playback. The clock stops at the last bar. To follow the moving edge after panning, call `chart.follow()`.

## Supply application-specific explanations

Passing `tradeTabs` defers page construction until a position is inspected. It receives a redacted trade. Its output follows the same visibility rules as static tabs. Pass summaries, model identifiers and the inputs that supported the decision. Avoid secrets and never attach hidden future outcomes to the entry page.

```kotlin
MarketChart(
    history,
    trades = trades,
    tradeTabs = { trade ->
        listOf(TradeTab("Evidence", "Observed before the fill", availableAt = trade.entry.bar))
    },
    onTradeSelected = { selected -> println(selected.id) },
    onStopChange = { selected, suggestedPrice ->
        // Preview the alternative in a separate simulation.
        println("Proposed stop for " + selected.id + " at " + suggestedPrice)
    },
)
```

An initial stop is draggable only when `onStopChange` is supplied. The callback proposes a price. It does not change the supplied position, the strategy source or any order. Recompute the scenario in the host, then supply a new immutable list or `TradeBook`. A historical adjustment to protection should be recorded as a `Protection` event.

## Inspect without leaving the plot

- Hover a position, move onto its card and switch tabs. Click or tap the position to pin it. Use `ChartState.pin(id)` to select it from a trade log.
- Supply `tradeFooter` for a button or extra actions. Supply `inspector` for a completely custom card. Use `TradeCard.modifier` on the outer element to retain positioning and pointer behavior.
- For large trade logs, construct `TradeBook` once on a worker. It uses a sorted interval index to include long-running positions which opened before the left edge. Subpixel groups combine fully visible, closed trades. Zoom in to inspect an individual member.
- Entry, exit and protection indices belong to the same chart dataset. Remap them if you evict history, switch symbols or change resolution.
