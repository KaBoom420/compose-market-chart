# Gallery and feature matrix

[Home](../README.md) · [Integration](integration.md) · [Trades and replay](trades.md) · [Tests](testing.md)

The interactive desktop example and each image below are rendered by the same Kotlin code. All prices, executions and prints are synthetic. Reproduce the gallery with `./gradlew -p examples run --args=--render` after following the [quick start](../README.md#quick-start).

## Built-in controls

![List of active studies and their parameters](assets/studies.png)

Use **Indicators** to search the catalogue, add more than one instance, set parameters and sources, change styles, adjust the output order, choose a pane, turn selected outputs off or remove a study. The menu shows parameters next to each instance. Without an installed library, the editor displays the coordinate needed to enable the catalogue. You can always draw your own numerical series.

Use **Settings** to choose chart style, colors, scale, precision, grid, trade visibility, candle spacing and time offset. Built-in buttons can be hidden or replaced.

## Price display

![Light theme with a Heikin-Ashi price layer and raw execution marks](assets/light.png)

| Family | Available options |
| --- | --- |
| Bodies | Candles, hollow, volume-width and Heikin-Ashi |
| Ranges | OHLC, HLC and high-low |
| Lines and fills | Line, line with points, step, area, baseline, HLC area and columns |
| Vertical scale | Linear, logarithmic for positive data, percent, indexed to 100, inversion and manual scaling |
| Secondary series | Line, step, area, histogram, dots, crosses, guides and filled ribbons |
| Navigation | Drag, wheel, pinch, time-axis and price-axis scaling, follow, fit, linked crosshair and keyboard shortcuts |
| Appearance | Dark, light, ocean and high contrast presets, custom colors and fonts, fixed UTC offset and custom time labels |

Heikin-Ashi uses the average of the four raw prices for the close. The first open averages the first raw open and close. Later opens average the previous synthetic open and close. Extrema include the synthetic open. Switching to this style only changes the bodies. The legend, cursor, stop prices, last-price line, fills and indicator inputs still use real values. The last-price line takes its color from the last nonzero price change in a live series.

### Drawings

- Trend line, ray, extended line, horizontal line, horizontal ray, vertical line and cross.
- Rectangle, ellipse, measurement, parallel channel, arrow, text, time range and price range.
- Fibonacci retracement, extension and time zones.

Use one or two anchors, drag handles, move an annotation, lock it or remove it. Magnet mode snaps to a raw OHLC price. Click inside a filled region such as a measurement to select it. You can also click a toolbar indicator line or its legend. Undo and redo share the last 100 drawing and indicator edits. Each drawing has an earliest visible bar. To persist drawings in your app, store the list from `ChartState.drawings` along with instrument, timeframe and anchor timestamps. Restore with `initialDrawings`.

| Keyboard command | Result |
| --- | --- |
| Left or right | Pan by 10% of the current window |
| Plus or minus | Zoom around the pointer or center |
| Home, End, 0 | Start of history, live edge, reset |
| Ctrl or Cmd with Z | Undo |
| Ctrl or Cmd with Shift+Z or Y | Redo |
| Backspace or Delete | Remove the selected unlocked drawing or toolbar indicator |
| Escape | Dismiss transient controls |

## Volume profile and footprint

![Volume profile drawn to the right of the price action](assets/profile.png)

A profile sums buyer- and seller-initiated quantity for the visible bars and prices only. Its point of control is the visible row with the most volume. Selecting an earlier replay point excludes all later executions. Supply observations in base units. Choose a price step that suits the instrument.

```kotlin
val volume = VolumeAtPrice(listOf(
    VolumeCell(bar = 24, price = 120.25, buy = 1.5, sell = 0.0),
    VolumeCell(bar = 24, price = 120.25, buy = 0.0, sell = 0.75),
    VolumeCell(bar = 25, price = 120.50, buy = 1.0, sell = 0.0),
), step = 0.25)

MarketChart(history, layers = listOf(volume.profileLayer(), volume.footprintLayer()))
```

![Individual footprint cells displaying sell quantity and buy quantity](assets/footprint.png)

The footprint color indicates the sign of buy volume minus sell volume. Intensity reflects total size. At high zoom, quantities read **sell × buy**. At low zoom the layer skips cells below the configured bar width, keeping panning responsive. Build the immutable index once per dataset. Prefer pre-aggregated cells for tick archives. The chart cannot infer aggressor direction, hidden orders or a liquidation map from candles.

## Coverage in 0.3.0

| Capability | Scope |
| --- | --- |
| Interactive chart, position cards and replay | Common Compose code on every target |
| Multi-instrument views | Hoist one state per instrument, align series by time and optionally share a cursor |
| Study editor | Optional engine, 102 studies and a pluggable provider interface |
| Layer customization | 12 stages, including replacement painters, lower panels and cursor graphics |
| Live data | Public USDⓈ-M candles included in the extra module. Use a custom feed for another venue or product |
| Alerts | Local threshold crossings. The host owns delivery and uptime |
| Non-time histories | Accepts source bars with repeated times. Build custom bars upstream and map trade indices to them |
| Layouts and accounts | The host owns storage, synchronization, identity and billing |
| Execution | Visualizes fills supplied by the host. There is no order-writing API on a chart |
| Strategy runtime | Separate from the renderer. No hosted script service, broker terminal or proprietary runtime is bundled |

This is an independent component with its own API and behavior. No feature or indicator is claimed to match all conventions of another charting platform.
