<h1 align="center">
  <img src="docs/assets/cover.svg" alt="Compose Market Chart" width="100%">
</h1>

<p align="center">
  <a href="https://github.com/KaBoom420/compose-market-chart/releases/latest"><img src="https://img.shields.io/github/v/release/KaBoom420/compose-market-chart?display_name=tag&amp;label=latest%20release&amp;labelColor=111e33&amp;color=b99bff&amp;style=for-the-badge" alt="Latest GitHub release"></a>
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> &nbsp;·&nbsp;
  <a href="#show-a-trade">Trade cards</a> &nbsp;·&nbsp;
  <a href="docs/gallery.md">Chart gallery</a> &nbsp;·&nbsp;
  <a href="docs/integration.md">API guide</a> &nbsp;·&nbsp;
  <a href="docs/testing.md#four-years-in-one-frame">Benchmarks</a> &nbsp;·&nbsp;
  <a href="#support-the-project">Support</a>
</p>

**Interactive financial charts for Compose Multiplatform.** Drop a live BTCUSDT chart into a screen, plug in an independent data source, or draw your own layers. Inspect a position from entry to exit and rewind it one bar at a time. The same Kotlin code runs on desktop, Android, iOS and the web.

**[v0.1.1](https://github.com/KaBoom420/compose-market-chart/releases/tag/v0.1.1)** &nbsp; · &nbsp; [Starter ZIP](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.1.1/compose-market-chart-0.1.1-starter.zip) &nbsp; · &nbsp; [API reference](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.1.1/compose-market-chart-0.1.1-dokka.zip) &nbsp; · &nbsp; [SHA-256](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.1.1/SHA256SUMS) &nbsp; · &nbsp; [Apache 2.0](LICENSE)

<p align="center">
  <img src="docs/assets/trades.png" width="100%" alt="A synthetic 15-minute chart with two EMAs, RSI, an open position and a closed position with a detailed inspection card">
  <br>
  <sub>Captured from the <a href="examples/src/main/kotlin/Main.kt">runnable example</a> using synthetic prices and simulated trades.</sub>
</p>

| Price styles | Optional indicators | Drawing tools | Drawing stages | Exchange keys |
| ---: | ---: | ---: | ---: | ---: |
| **14** | **102** | **18** | **12** | **0** |

## Quick start

Inside a Compose screen, the optional Binance integration gives you a working chart in a single call.

```kotlin
import androidx.compose.runtime.Composable
import io.github.kaboom420.chart.binance.BinanceChart

@Composable
fun Prices() {
    BinanceChart()
}
```

Defaults are BTCUSDT perpetual futures, 15 minutes, up to 499 bars, a live WebSocket and a toolbar. No exchange account is needed. The chart never sends orders.

### Try it on your desktop

Download the **[starter ZIP](https://github.com/KaBoom420/compose-market-chart/releases/download/v0.1.1/compose-market-chart-0.1.1-starter.zip)**, [check its digest](docs/testing.md#verify-a-download) and unpack it. Use JDK 21 and Python 3.9 or later. On Windows, substitute `gradlew.bat` for `./gradlew`.

```sh
cd compose-market-chart-0.1.1
python3 tools/bootstrap.py
./gradlew -p examples run
```

The starter contains a prebuilt Maven repository for the chart. The bootstrap script installs the two pinned companion releases from public GitHub downloads and verifies SHA-256. Gradle also downloads its own tools and dependencies on first use. The default sample uses local synthetic bars, with no network calls to an exchange.

| Try this | Argument to `./gradlew -p examples run` |
| --- | --- |
| Inspect a position before it closes | `--args=--replay` |
| See which prices attracted the most volume | `--args=--profile` |
| Compare aggressive sellers and buyers within a candle | `--args=--footprint` |
| Open a public Binance market feed | `--args=--live` |
| Render the gallery without a desktop window | `--args=--render` |

### Use in your app

Install the local Maven repositories as shown in the [dependency guide](docs/integration.md#install-the-artifacts). Add **one** of the following options to `commonMain.dependencies`.

```kotlin
// Local history, custom data, price plots, drawings and trade cards
implementation("io.github.kaboom420:compose-market-chart:0.1.1")

// Or the full component, with indicators and a public market feed
implementation("io.github.kaboom420:compose-market-chart-binance:0.1.1")
```

These coordinates resolve from the release archives. Maven Central publication is pending. The core depends on a small study interface and Compose. You can use the entire chart without Binance or the calculations library.

## Bring your own history

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.kaboom420.chart.*

@Composable
fun HistoryPanel(history: PriceHistory, modifier: Modifier = Modifier) {
    val controls = rememberChartControls(ChartOptions(symbol = "SIM / USD"))
    MarketChart(history, modifier, controls = controls)
}
```

Click inside a measurement or select a drawing or indicator line. Press **Delete** or use the toolbar. **Undo** restores the object with its settings. See [selection and edit history](docs/integration.md#selection-and-edit-history) to wire your own buttons.

Omit `controls` for an uncluttered canvas. To keep the configured studies while hiding buttons, pass `toolbar = false`. The editor supports adding multiple instances of an indicator, changing inputs, styling individual lines, moving them to a pane, hiding and removing them.

<p align="center">
  <a href="docs/assets/studies.png"><img src="docs/assets/studies.png" width="49%" alt="Study controls showing different EMA periods"></a>
  <a href="docs/assets/light.png"><img src="docs/assets/light.png" width="49%" alt="Heikin-Ashi chart using the light theme"></a>
</p>

## Show a trade

With an indexed `history`, a position needs only an entry and a side. For an open position, omit the exit.

```kotlin
val trade = Trade("42", Side.LONG, Fill(12, 100.0), Fill(30, 106.0), stop = 98.0, target = 106.0)
MarketChart(history, trades = listOf(trade))
```

The faint bands show the original target and stop. A stronger fill spans the executed entry and exit. On the dark theme green means a net gain and red means a net loss, including on short positions. An open trade stays translucent.

![Winning and losing long and short trades, then an open position](docs/assets/outcomes.png)

The card shows fills, fees, risk and net P/L. Hover, tap or pin it. Use `tradeTabs` for custom pages loaded on demand, `tradeFooter` for buttons or `inspector` for your own card.

```kotlin
MarketChart(history, trades = listOf(trade), tradeTabs = { position ->
    listOf(TradeTab(
        title = "Decision",
        note = "The prior bar closed above the entry threshold.",
        fields = listOf(TradeField("Rule", "Breakout"), TradeField("Stop", "98.00")),
        availableAt = position.entry.bar,
    ))
})
```

[Replay and trade guide](docs/trades.md) · [Position model](src/commonMain/kotlin/io/github/kaboom420/chart/Trades.kt) · [Tested sample](examples/src/main/kotlin/Main.kt)

## Draw on any layer

```kotlin
val badge = ChartLayer(Stage.FOREGROUND) {
    label("REPLAY", at = androidx.compose.ui.geometry.Offset(12f, bottom - 20f))
}
MarketChart(history, layers = listOf(badge))
```

Each stage exposes a Compose `DrawScope` with price and bar projections. Decorate or replace the grid, candles, positions, indicators, annotations, cursor and more. The [layer guide](docs/integration.md#draw-and-replace-layers) includes coordinate conversions and synchronized charts.

<p align="center">
  <a href="docs/assets/profile.png"><img src="docs/assets/profile.png" width="49%" alt="Volume profile and point of control"></a>
  <a href="docs/assets/footprint.png"><img src="docs/assets/footprint.png" width="49%" alt="Sell and buy quantities by price and time"></a>
</p>

Volume profiles and footprints use supplied executions. Candle totals alone cannot recover the order flow inside a bar.

## Long histories

The chart stores raw bars once in the caller's data source. It indexes groups of eight, draws only visible tiles, preserves highs and lows and resolves the cursor to the original bar. Trade intervals have their own index. The crosshair redraws separately from the price layer.

An opt-in [software-rendering benchmark](docs/testing.md#four-years-in-one-frame) pans **2,103,840 one-minute bars** with five plotted series and 100,000 positions. See the test data, timings, limitations and commands to repeat it on your hardware.

## Explore the project

| Guide | What it covers |
| --- | --- |
| [Gallery and feature matrix](docs/gallery.md) | Styles, tools, gestures, order flow and limits |
| [Integration](docs/integration.md) | Artifacts, one-line chart, custom feeds, layers and live updates |
| [Trade cards and replay](docs/trades.md) | Entry and exit, protection, funding, cursor visibility and callbacks |
| [Verification](docs/testing.md) | Source builds, platforms, offline checks, public smoke tests and benchmarks |
| [Changes](CHANGELOG.md) | Release history and constraints |
| [Contributing](CONTRIBUTING.md) | Reporting issues and contributing patches |

### Companion libraries

- [KMP Market Indicators](https://github.com/KaBoom420/kmp-market-indicators) supplies 102 configurable studies, a streaming API and optional exchange adapters.
- [Binance KMP Connector](https://github.com/KaBoom420/binance-kmp-connector) provides typed public REST and WebSocket market data for the optional integration.

## Support the project

[![GitHub Sponsors](https://img.shields.io/badge/GitHub_Sponsors-242938?logo=githubsponsors&logoColor=ff73ad&style=flat-square)](https://github.com/sponsors/KaBoom420)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy_Me_a_Coffee-FFDD00?logo=buymeacoffee&logoColor=171717&style=flat-square)](https://buymeacoffee.com/kaboom420)

Feedback, reproducible bug reports and examples help keep this project useful. Sponsorship is optional. All features remain available under the same open-source license.

## License

[Apache License 2.0](LICENSE) · [Notice](NOTICE) · [Third-party notices](THIRD-PARTY-NOTICES.txt) · [Trademarks](TRADEMARKS.md)

Independent software by [KaBoom420](https://github.com/KaBoom420). BINANCE is a trademark of Binance Holdings Limited. This project has no affiliation with or endorsement from Binance. Examples are visual demonstrations and express no investment recommendation.
