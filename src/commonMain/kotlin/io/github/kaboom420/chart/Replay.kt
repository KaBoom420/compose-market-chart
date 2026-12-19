package io.github.kaboom420.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * One replay cursor for one or more charts on the same timeline. The number in [revealed]
 * includes the latest visible bar. Pass it to [MarketChart]. A player never moves outside
 * its original, immutable sample or changes chart data. [ReplayBar] supplies a clock.
 *
 * @property size Number of source bars.
 * @param start Initial number of revealed bars, including a possible warm-up.
 * @param delayMillis Initial duration per bar in milliseconds.
 */
@Stable
public class BarReplay(public val size: Int, start: Int = 0, delayMillis: Long = 500) {
    init { require(size >= 0 && start in 0..size && delayMillis > 0) }

    /** Exclusive index of the first bar in the hidden future. */
    public var revealed: Int by mutableIntStateOf(start)
        private set

    /** Whether the replay should advance while its clock is active. */
    public var playing: Boolean by mutableStateOf(false)
        private set

    /** Time between two consecutive steps. */
    public var intervalMillis: Long by mutableLongStateOf(delayMillis)
        private set

    /** Enable or pause the clock. At the end, rewind explicitly with [seek] before resuming. */
    public fun play(enabled: Boolean = true) { playing = enabled && revealed < size }

    /** Change playback speed without changing the current observation. */
    public fun speed(millis: Long) {
        require(millis > 0)
        intervalMillis = millis
    }

    /** Pause and move to an exact number of visible bars. */
    public fun seek(count: Int) {
        require(count in 0..size)
        playing = false
        revealed = count
    }

    /** Pause and move by [bars], respecting both edges. A negative step goes backwards. */
    public fun step(bars: Int = 1) { seek((revealed.toLong() + bars).coerceIn(0L, size.toLong()).toInt()) }

    /** Advance by one bar if playing. Use with a custom clock instead of running [ReplayBar]. */
    public fun tick() {
        if (playing && revealed < size) revealed++
        if (revealed == size) playing = false
    }
}

/**
 * Chart playback controls, independent of [MarketChart]. Use exactly one per [replay] to
 * avoid having two clocks. Removing this component pauses ticking while leaving state intact.
 * The [modifier] controls size and the [colors] typically match the attached chart.
 */
@Composable
public fun ReplayBar(
    replay: BarReplay, modifier: Modifier = Modifier, colors: ChartColors = ChartColors.Dark,
) {
    LaunchedEffect(replay, replay.playing, replay.intervalMillis) {
        while (replay.playing) {
            delay(replay.intervalMillis)
            replay.tick()
        }
    }
    Row(modifier.fillMaxWidth().background(colors.background).horizontalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UiText("Replay   ${replay.revealed} / ${replay.size}", colors.text, Modifier.padding(horizontal = 6.dp), true)
        val prev = replay.revealed > 0
        val next = replay.revealed < replay.size
        Chip("Start", colors, enabled = prev) { replay.seek(0) }
        Chip("Back", colors, enabled = prev) { replay.step(-1) }
        Chip(if (replay.playing) "Pause" else "Play", colors, true, next) { replay.play(!replay.playing) }
        Chip("Next", colors, enabled = next) { replay.step() }
        Chip("End", colors, enabled = next) { replay.seek(replay.size) }
        for (rate in listOf(1, 2, 5, 10, 25)) {
            val ms = 1000L / rate
            Chip("$rate/s", colors, replay.intervalMillis == ms) { replay.speed(ms) }
        }
    }
}
