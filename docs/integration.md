# Integrating Compose Market Chart

[Home](../README.md) · [Gallery](gallery.md) · [Replay](trades.md) · [Tests](testing.md)

## Install the artifacts

Download and [verify](testing.md#verify-a-download) the [starter](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.3.0/compose-market-chart-0.3.0-starter.zip). Extract it, enter the directory and run `python3 tools/bootstrap.py`. It checks two independent companion releases against pinned SHA-256 digests, then installs their Maven repositories into `.market-deps`. To use files you already downloaded, run `python3 tools/bootstrap.py --archives /path/to/archives` with the original starter filenames in that directory.

Copy the following directories into your application root. The directory you copy should contain `io/github/kaboom420` as its first package path.

| From the extracted starter | Destination in your application | Used by |
| --- | --- | --- |
| `build/staging` | `vendor/compose-market-chart` | All charts |
| `.market-deps/kmp-market-indicators` | `vendor/kmp-market-indicators` | Study interfaces and optional calculations |
| `.market-deps/binance-kmp-connector` | `vendor/binance-kmp-connector` | Optional Binance component only |

Add the repositories under `dependencyResolutionManagement` in your existing `settings.gradle.kts`. Merge the blocks if your application already has them. Omit the connector entry when you do not need it.

```kotlin
dependencyResolutionManagement {
    repositories {
        listOf("compose-market-chart", "kmp-market-indicators", "binance-kmp-connector").forEach { artifact ->
            exclusiveContent {
                forRepository { maven { url = uri("vendor/$artifact") } }
                filter { includeModuleByRegex("io\\.github\\.kaboom420", "$artifact(-.*)?") }
            }
        }
        google()
        mavenCentral()
    }
}
```

In a Compose Multiplatform project, choose a dependency set in `build.gradle.kts`.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.kaboom420:compose-market-chart:0.3.0")
            // Optional. Remove this line for a renderer and the study interfaces alone.
            implementation("io.github.kaboom420:kmp-market-indicators:0.3.0")
        }
    }
}
```

For the live shortcut use `implementation("io.github.kaboom420:compose-market-chart-binance:0.3.0")` instead. It brings in the chart, the indicator engine and Binance KMP Connector 0.3.0. Use the root coordinates and allow Gradle to select the target variant. The [example](../examples) uses only staged artifacts, so it doubles as an independent consumer test.

The releases use Kotlin 2.5.0, Compose Multiplatform 1.13.0 and Java 17 bytecode on the JVM. Android requires API 26 or higher. Include the relevant Compose platform runtime in the application, such as `compose.desktop.currentOs` on desktop. For network access Android needs `<uses-permission android:name="android.permission.INTERNET" />` in the application manifest. Apple targets are Arm64.

## Choose a starting point

| Requirement | Component |
| --- | --- |
| First chart with public futures data | `BinanceChart()` |
| Same visual controls and another data source | `MarketChart(history, controls = rememberChartControls())` |
| Just the drawing surface | `MarketChart(history)` |
| A configured chart with no toolbar | `MarketChart(history, controls = controls, toolbar = false)` |
| Build your own shell | `ChartToolbar`, `ChartEditor`, `rememberStudyLayers` and `MarketChart` |

Unless specified otherwise, examples assume these imports and a bounded Compose container.

```kotlin
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import io.github.kaboom420.chart.*
```

### Change a public market

```kotlin
import io.github.kaboom420.binance.Interval
import io.github.kaboom420.chart.binance.BinanceChart

@Composable
fun EtherPrice() {
    BinanceChart(symbol = "ETHUSDT", interval = Interval.M5, initialBars = 499)
}
```

The default adapter uses public [USDⓈ-M candles](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data#kline-candlestick-data) and a [candlestick stream](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/ws-streams/market#kline-candlestick-streams). A cumulative update replaces the last bar. A single missing close triggers a two-candle REST request. A larger gap, an unsuccessful repair or a stalled feed triggers a fresh snapshot. While reconnecting, the last price may be stale. `status = false` hides the status row. `toolbar = false` hides the independent chart controls.

Every mounted shortcut owns a subscription. For many views of one symbol, share a single feed upstream or keep one chart mounted and switch its active history. The supplied adapter neither authenticates nor submits trades. Web requests run under the browser's network rules. Do not put private credentials into a web app.

## Supply your own data

Make a `PriceHistory` once when loading history, off the UI thread for large datasets. Both a list and a random-access source are supported.

```kotlin
val history = PriceHistory(immutableCandleSource(rowCount) { i ->
    Candle(time[i], open[i], high[i], low[i], close[i], volume[i])
})
```

Use `immutableCandleSource` or implement `ImmutableCandleSource` when the underlying columns and size never change and concurrent reads are safe. Chart studies can read them directly on a worker. For a live list, use `PriceHistory(list)` or `candleSource`. Full calculations share one snapshot per revision and yield during capture. Ordinary tail updates reuse the previous calculations.

Times are UTC epoch milliseconds in nondecreasing order. Non-time charts can repeat times. High and low must contain open and close. Supply `turnover` for actual quote volume and `buyVolume` for the aggressor buy quantity when available. Do not enter zeros to represent missing data.

For a changing feed, keep the same reference for ordinary tail updates. Mutate the list and call `refreshTail` together on the owner thread. For a history being read by other threads, keep the published part immutable and synchronize changes or switch to a new snapshot.

```kotlin
class Tail {
    private val rows = mutableListOf<Candle>()
    val history = PriceHistory(rows)

    fun accept(bar: Candle) {
        val last = rows.lastOrNull()
        require(last == null || bar.time >= last.time)
        if (last != null && bar.time == last.time) {
            rows[rows.lastIndex] = bar
            history.refreshTail(rows.lastIndex)
        } else {
            rows.add(bar)
            history.refreshTail(rows.lastIndex)
        }
    }
}
```

Use `history.refreshTail(firstChanged)` for a correction or truncation. `firstChanged` cannot exceed the smaller of the old and new sizes. For a rolling history with unique timestamps use `state.rebase(previous, next)` to move drawing anchors and navigation to the new origin. Re-index any externally provided trades and overlays yourself. The built-in `LiveHistory` handles snapshots and rolling eviction for the optional feed.

## Configure studies

The built-in editor can discover a study provider on JVM and Android. Pass one explicitly for iOS, Wasm, code shrinking, or deterministic selection. The shortcut includes the provider on all targets.

```kotlin
import io.github.kaboom420.indicators.Studies

@Composable
fun WithStudies(history: PriceHistory) {
    val controls = rememberChartControls(
        options = ChartOptions(symbol = "SIM / USD", scale = PriceScale.LINEAR),
        studies = listOf(
            ChartStudy("fast", "EMA", mapOf("Length" to 9.0)),
            ChartStudy("slow", "EMA", mapOf("Length" to 21.0)),
            ChartStudy("strength", "RSI", colors = listOf(Color(0xFFA991FF))),
        ),
        library = Studies,
    )
    MarketChart(history, controls = controls)
}
```

A key identifies a particular instance. Use `controls.add`, `toggle`, `put`, `remove` or `move` for custom controls. Options supplied to `rememberChartControls` initialize the instance. After composition, update `controls.options` directly. With controls present they own display options. The [indicator catalogue](https://github.com/KaBoom420/kmp-market-indicators/blob/v0.3.0/docs/catalogue.md) lists identifiers, parameter spelling and outputs.

For independent overlays, use `Plot("Model", Samples(values))`. A NaN breaks the line. Supply `Pane` for its own scale and guides. Plot values share the raw index axis. Reuse `Samples` until its input changes. Call `refreshTail(firstChanged, newSize)` after updating a backing array. Indicators are evaluated from the source, including while price bodies show Heikin-Ashi values.

## Selection and edit history

Keep a separate `ChartState` and `ChartControls` for each editable chart. With the cursor active, click or tap an annotation, a toolbar indicator line, or its label. An outline or indicator stroke thickens on selection. A measurement also accepts a click inside its shaded rectangle. Grab a handle to move it. Dragging over an unselected fill can still pan the chart.

Press Delete or Backspace with the chart focused. The toolbar also offers a contextual Delete button and Undo and Redo for touch devices. Ctrl or Cmd with Z undoes an edit. Add Shift to redo. Escape cancels the selection. Locked annotations, application-supplied plots and trade history cannot be deleted with these actions.

For a custom toolbar, bind the enabled state of your buttons to `state.selectionName != null`, `state.canUndo` and `state.canRedo`. Call `state.deleteSelection()`, `state.undo()` and `state.redo()`. A custom object list can call `state.selectDrawing(index)`, `state.selectStudy(controls, key)` or `state.clearSelection()`.

The built-in editor records drawing and indicator edits together. Wrap direct changes to an indicator list in `editStudies` to make them a single undo step. The example requires a study provider.

```kotlin
state.editStudies(controls) {
    add("EMA", mapOf("Length" to 9.0))
    add("EMA", mapOf("Length" to 21.0))
}
state.undo() // Remove both
state.redo() // Restore both with their original keys and parameters
```

Calls made directly to `controls` remain under the control of the host. A new edit discards redo history. The history contains up to 100 edits in memory. Use `state.clearHistory()` to discard the edit stacks while keeping the current objects.

## Draw and replace layers

```kotlin
val extremes = ChartLayer(Stage.OVERLAY) {
    forEachTile { start, until, candle ->
        val px = viewport.x(start, until)
        drawCircle(options.colors.selection, 2f, Offset(px, y(candle.high)))
    }
}
val replayStamp = ChartLayer(Stage.FOREGROUND) {
    label("REPLAY", at = Offset(12f, bottom - 20f), background = options.colors.surface)
}
MarketChart(history, layers = listOf(extremes, replayStamp))
```

Stage order is `BACKGROUND`, `AXES`, `UNDERLAY`, `TRADES`, `PRICE`, `OVERLAY`, `PANE` for each lower pane, `LAST_PRICE`, `DRAWINGS`, `LEGEND`, `CURSOR`, `FOREGROUND`. Pass `replace = true` to suppress the built-in painter at that stage. Multiple user layers keep their list order. Use `pane = 0` with `Stage.PANE` to customize only the first lower panel. `clip` overrides default clipping.

The draw scope provides `point(index, price)`, `x(index)`, `y(price)`, `valueAt(y)`, `viewport.indexAt(x)`, `candleAt(index)`, the active theme and cached label measurement. `candleAt` cannot see unrevealed prices. The fast path is `forEachTile`. Avoid full-history scans or network calls inside a canvas callback.

## Compare series without using the future

```kotlin
val comparison = listOf(
    Observation(60_000L, 10.0),
    Observation(180_000L, 12.0),
).alignTo(size = 4, maxAgeMillis = 60_000L) { i -> (i + 1L) * 60_000L }
val indexed = comparison.rebased(anchor = 0) // 100, 100, 120, 120
val pane = Pane("Peer", listOf(Plot("Index", indexed)))
```

Supply the actual availability time on each feed. For example, a 1h close becomes known at the hour end. `alignTo` takes the newest eligible observation and leaves gaps once the allowed age is exceeded. `rebased` hides everything before the anchor. To link independent chart cursors, forward `onCursor` to the other `ChartState.linkedBar`. Map by timestamp when timelines differ and check the lower-bound timestamp before accepting it.

## Monitor a level

```kotlin
val alert = LevelAlert(120.0, Crossing.UP)
val guide = alert.guide("Watch")
val event = alert.observe(119.0) // null
val crossing = alert.observe(120.0) // Crossing.UP
```

Keep the alert outside the draw loop and feed it ticks or confirmed bars, according to your rule. Reset after a gap or replay seek. Alerts are in-process events. Notifications, storage and background services are application responsibilities.
