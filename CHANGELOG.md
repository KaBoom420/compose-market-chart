# Changelog

## [0.3.0](https://github.com/KaBoom420/compose-market-chart/releases/tag/v0.3.0) · 2026-12-20

- The live shortcut uses the 0.3.0 indicator library and the unified `BinanceClient`.
- Added `ImmutableCandleSource` and `immutableCandleSource` for direct, concurrent study reads from fixed histories.
- `BinancePublicFeed` restarts its retry delay from one second after a connection that stayed up for a minute.
- A missed final frame at a candle boundary fetches only that candle instead of a full resynchronization.
- For live data, full study calculations share a single copy per revision. The capture yields between chunks and rejects mixed revisions.
- Several ticks between two recompositions now update studies incrementally instead of recalculating the whole history.

## [0.1.1](https://github.com/KaBoom420/compose-market-chart/releases/tag/v0.1.1) · 2026-12-19

- Click inside a measurement, range, ellipse or rectangle. Secondary channel lines, extensions and time zones now respond to selection.
- Select a toolbar indicator by its line or legend and remove the selected object with Delete, Backspace or a touch button. Drawing and indicator edits share a 100-step undo history.
- Read closed outcomes behind the candles. A stronger band connects actual fills, and the original stop and target remain visible. Replay only reveals the realized result after the exit.
- Added [selection and undo APIs](docs/integration.md#selection-and-edit-history) for custom interfaces.

## [0.1.0](https://github.com/KaBoom420/compose-market-chart/releases/tag/v0.1.0) · 2026-12-19

First public release under Apache 2.0.

- Compose Multiplatform chart for JVM desktop, Android, iOS Arm64 and Kotlin/Wasm.
- Indexed OHLCV history, precise replay boundaries, 14 price styles and multiple independently scaled panes.
- Editable studies, optional toolbar, 18 drawing tools and 12 replaceable Compose painting stages.
- Open and closed position rectangles with per-fill fees, protection history, funding, delayed custom pages and draggable stop proposals.
- Replay controls, time-aware comparison data, local threshold crossings, volume profiles and footprints from supplied executions.
- Optional `BinanceChart()` with a public USDⓈ-M snapshot, live candles, resynchronization and 102 indicator definitions.
- Runnable desktop examples, opt-in performance and public network tests, ABI snapshots, Dokka and local Maven archives.

See the [feature matrix](docs/gallery.md#coverage-in-011) for limits and [verification notes](docs/testing.md) for reproduction. Credentials, order submission, strategy execution and account storage are outside the chart.
