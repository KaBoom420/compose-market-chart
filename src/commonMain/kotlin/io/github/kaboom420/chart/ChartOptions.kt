package io.github.kaboom420.chart

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Price rendering style. Chart changes never alter execution prices. */
public enum class ChartType {
    /** Open and close bodies with high and low wicks. */
    CANDLES,
    /** Heikin-Ashi bodies. Readouts, indicator inputs and execution locations use raw prices. */
    HEIKIN_ASHI,
    /** Rising bodies have transparent interiors. */
    HOLLOW,
    /** Vertical range, left opening tick and right closing tick. */
    OHLC,
    /** High and low with a right closing tick. */
    HLC,
    /** Full high to low range with open and close marks. */
    HIGH_LOW,
    /** Width varies with displayed volume. */
    VOLUME_CANDLES,
    /** Connected closing prices. */
    LINE,
    /** Closing line with individual point markers at high zoom. */
    LINE_POINTS,
    /** Price held constant until the next closing observation. */
    STEP,
    /** Price with a gradient below the closing line. */
    AREA,
    /** Closing line split around a reference price. */
    BASELINE,
    /** Closing line and high-low envelope. */
    HLC_AREA,
    /** Columns to the bottom of the visible price scale. */
    COLUMNS,
}

/** Vertical axis transformation. */
public enum class PriceScale {
    /** Constant value per pixel. */
    LINEAR,
    /** Natural logarithmic projection for positive prices, with a linear fallback. */
    LOGARITHMIC,
    /** Change from the reference close, in percentage points. */
    PERCENT,
    /** Set the reference close to a value of 100. */
    INDEXED,
}

/** Style of a series that shares the chart's time axis. */
public enum class PlotType {
    /** Connected samples, with gaps at missing values. */
    LINE,
    /** Horizontal step until the next observation. */
    STEP,
    /** Isolated points. */
    DOTS,
    /** Bars centered around [Plot.baseline]. */
    HISTOGRAM,
    /** Line filled to [Plot.baseline]. */
    AREA,
    /** Small crosses at the samples. */
    CROSSES,
}

/**
 * A configurable indicator or comparison series. Use stable [samples] between frames.
 * @property name Label in the pane legend.
 * @property samples Time-aligned, indexed numeric values.
 * @property color Primary color.
 * @property type Rendering shape.
 * @property width Line thickness or point radius.
 * @property visible Set false to exclude this plot from both scaling and drawing.
 * @property negative Secondary color for negative histogram values.
 * @property baseline Histogram or area baseline.
 * @property includeInScale Include this series in automatic range fitting.
 * @property dash Draw a dashed line.
 */
public data class Plot(
    public val name: String,
    public val samples: Samples,
    public val color: Color = Color(0xFF67AEFF),
    public val type: PlotType = PlotType.LINE,
    public val width: Dp = 1.5.dp,
    public val visible: Boolean = true,
    public val negative: Color = color,
    public val baseline: Double = 0.0,
    public val includeInScale: Boolean = true,
    public val dash: Boolean = false,
) {
    // Only the toolbar's own instances are removable. Host plots have no owner.
    internal var study: StudyRef? = null

    init { require(width.value > 0 && width.value.isFinite() && baseline.isFinite()) }
}

/**
 * Translucent region between two indexed series.
 * @property top Upper boundary, which can cross [bottom].
 * @property bottom Lower boundary.
 * @property color Fill when top is greater than or equal to bottom.
 * @property inverted Fill when the boundaries cross.
 */
public data class Ribbon(
    public val top: Samples,
    public val bottom: Samples,
    public val color: Color,
    public val inverted: Color = color,
)

/**
 * Static indicator threshold, alert or price reference.
 * @property value Vertical coordinate in the original price or indicator units.
 * @property color Stroke and label color.
 * @property label Optional label inside the plot area.
 * @property dashed Use a broken stroke.
 */
public data class Guide(
    public val value: Double,
    public val color: Color = Color(0x887B8AA1),
    public val label: String = "",
    public val dashed: Boolean = true,
) {
    init { require(value.isFinite()) }
}

/**
 * Additional synchronized pane with its own value scale and grid.
 * @property title Pane heading.
 * @property plots Independent plots with raw indices shared by the main chart.
 * @property guides Reference levels, included in automatic scaling.
 * @property ribbons Regions between plot lines.
 * @property weight Preferred height relative to other subpanes.
 * @property range Optional fixed numeric domain. Useful for oscillators.
 * @property decimals Fractional digits on axis labels.
 * @property visible Set false to unload the pane from the display.
 */
public data class Pane(
    public val title: String,
    public val plots: List<Plot>,
    public val guides: List<Guide> = emptyList(),
    public val ribbons: List<Ribbon> = emptyList(),
    public val weight: Float = 1f,
    public val range: ClosedFloatingPointRange<Double>? = null,
    public val decimals: Int = 2,
    public val visible: Boolean = true,
) {
    init {
        require(weight > 0f && weight.isFinite() && decimals in 0..10)
        require(range == null || range.start.isFinite() && range.endInclusive.isFinite() && range.start < range.endInclusive)
    }
}

/**
 * Chart palette. All components can be customized without application-level theme dependencies.
 * @property background Plot background.
 * @property grid Subtle grid lines.
 * @property border Pane and scale separators.
 * @property text Primary labels.
 * @property muted Axis labels and secondary text.
 * @property up Rising price or positive trade.
 * @property down Falling price or negative trade.
 * @property line Close line and area accent.
 * @property cursor Crosshair strokes.
 * @property selection Active controls, focus and drawing handles.
 * @property panel Floating inspector background.
 * @property surface Inspector tabs and highlighted areas.
 * @property onAccent Text on highly saturated colored badges.
 */
public data class ChartColors(
    public val background: Color = Color(0xFF0C111A),
    public val grid: Color = Color(0xFF19222E),
    public val border: Color = Color(0xFF263140),
    public val text: Color = Color(0xFFE2E9F1),
    public val muted: Color = Color(0xFF8795AA),
    public val up: Color = Color(0xFF25C5A5),
    public val down: Color = Color(0xFFFA657B),
    public val line: Color = Color(0xFF5C9FFF),
    public val cursor: Color = Color(0xB4C3D0E3),
    public val selection: Color = Color(0xFF78ADFF),
    public val panel: Color = Color(0xFF131C29),
    public val surface: Color = Color(0xFF202C3E),
    public val onAccent: Color = Color(0xFF041216),
) {
    /** Built-in palettes. */
    public companion object {
        /** Default dark palette. */
        public val Dark: ChartColors = ChartColors()

        /** Light palette with darker candle colors for contrast. */
        public val Light: ChartColors = ChartColors(
            Color(0xFFFCFDFE), Color(0xFFEBEEF2), Color(0xFFD8DFE7),
            Color(0xFF192434), Color(0xFF5E6D80), Color(0xFF00866D),
            Color(0xFFD53856), Color(0xFF226AE4), Color(0xAA365276),
            Color(0xFF235FCD), Color.White, Color(0xFFEEF3F9), Color.White,
        )
    }
}

/**
 * Options for the chart. Change individual properties with Kotlin's copy function.
 * @property type Candle or line style.
 * @property scale Transformation used for the main vertical axis and labels.
 * @property colors Full chart palette.
 * @property decimals Price precision from zero through ten.
 * @property priceWidth Width reserved for the vertical scale. Set to zero to hide it.
 * @property timeHeight Height reserved for the time scale. Set to zero to hide it.
 * @property priceFont Typeface used for numeric labels.
 * @property gridX Vertical grid lines.
 * @property gridY Horizontal grid lines.
 * @property lastPrice Draw the latest revealed price badge and horizontal guide.
 * @property volume Show volume in a strip at the bottom of the price pane.
 * @property crosshair Show crosshair and axis badges when pointing at data.
 * @property legend Show indicator and pane legends.
 * @property showOhlc Show candle values in the main pane.
 * @property wicks Show tails on candle charts.
 * @property borders Stroke candle bodies.
 * @property bodyFraction Fraction of the horizontal bar slot filled by a body.
 * @property inverted Reverse the vertical price axis.
 * @property fitTrades Include trade boxes and their targets in automatic scaling.
 * @property showTrades Display position rectangles and the inspector.
 * @property tradeLabels Label sufficiently wide positions.
 * @property showDrawings Display saved drawing objects.
 * @property rightPadding Empty bar slots at the end of the data when following.
 * @property paneFraction Target fraction of total height for one secondary pane.
 * @property reference Optional fixed baseline or reference for the price scale.
 * @property priceRange Override automatic price fitting with a fixed range.
 * @property utcOffsetMinutes Fixed offset from UTC used by the default label formatter.
 * @property symbol Optional title shown in the trade card.
 * @property quote Optional units for the trade result.
 * @property timeLabel Custom time formatting. The second argument is true for detailed cursor labels.
 */
public data class ChartOptions(
    public val type: ChartType = ChartType.CANDLES,
    public val scale: PriceScale = PriceScale.LINEAR,
    public val colors: ChartColors = ChartColors.Dark,
    public val decimals: Int = 2,
    public val priceWidth: Dp = 89.dp,
    public val timeHeight: Dp = 28.dp,
    public val priceFont: FontFamily = FontFamily.Monospace,
    public val gridX: Boolean = true,
    public val gridY: Boolean = true,
    public val lastPrice: Boolean = true,
    public val volume: Boolean = true,
    public val crosshair: Boolean = true,
    public val legend: Boolean = true,
    public val showOhlc: Boolean = true,
    public val wicks: Boolean = true,
    public val borders: Boolean = false,
    public val bodyFraction: Float = 0.74f,
    public val inverted: Boolean = false,
    public val fitTrades: Boolean = true,
    public val showTrades: Boolean = true,
    public val tradeLabels: Boolean = true,
    public val showDrawings: Boolean = true,
    public val rightPadding: Double = 6.0,
    public val paneFraction: Float = 0.20f,
    public val reference: Double? = null,
    public val priceRange: ClosedFloatingPointRange<Double>? = null,
    public val utcOffsetMinutes: Int = 0,
    public val symbol: String = "",
    public val quote: String = "",
    public val timeLabel: ((time: Long, detailed: Boolean) -> String)? = null,
) {
    init {
        require(decimals in 0..10 && priceWidth.value >= 0f && timeHeight.value >= 0f)
        require(bodyFraction in 0.05f..1f && paneFraction in 0.05f..0.8f)
        require(rightPadding.isFinite() && rightPadding >= 0.0)
        require(reference == null || reference.isFinite())
        require(utcOffsetMinutes in -1080..1080)
        require(priceRange == null ||
            priceRange.start.isFinite() && priceRange.endInclusive.isFinite() && priceRange.start < priceRange.endInclusive)
    }
}
