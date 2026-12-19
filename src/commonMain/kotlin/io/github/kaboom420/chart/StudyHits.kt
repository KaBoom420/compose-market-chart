package io.github.kaboom420.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Hit regions come from the rendered viewport, never the full indicator history.
 * Keep stroke geometry in packed arrays. Hover does no work here. A click resolves
 * the closest visible trace, with a tie going to the topmost indicator.
 */
internal class StudyHits {
    val strokes = mutableListOf<Stroke>()
    val labels = mutableListOf<Pair<Rect, StudyRef>>()

    class Stroke(val ref: StudyRef, private val axis: Axis, private val radius: Float) {
        private var segments = FloatArray(256)
        private var count = 0

        fun add(x0: Float, y0: Float, x1: Float = x0, y1: Float = y0, extra: Float = 0f) {
            if (count + 5 > segments.size) segments = segments.copyOf(segments.size * 2)
            segments[count++] = x0
            segments[count++] = y0
            segments[count++] = x1
            segments[count++] = y1
            segments[count++] = extra
        }

        fun score(p: Offset): Float {
            if (p.y !in axis.top..axis.bottom) return Float.POSITIVE_INFINITY
            var best = Float.POSITIVE_INFINITY
            for (i in 0 until count step 5) {
                val x0 = segments[i]
                val x1 = segments[i + 2]
                val extra = segments[i + 4]
                if (p.x < min(x0, x1) - radius - extra || p.x > max(x0, x1) + radius + extra) continue
                val from = Offset(x0, segments[i + 1])
                val to = Offset(x1, segments[i + 3])
                val dist = max(0f, distance(p, from, to, Tool.TREND) - extra)
                if (dist <= radius && dist < best) best = dist
            }
            return best
        }
    }

    fun at(p: Offset): StudyRef? {
        for ((box, ref) in labels.asReversed()) {
            if (box.contains(p) && ref.value?.visible == true) return ref
        }
        var best = Float.POSITIVE_INFINITY
        var item: StudyRef? = null
        for (stroke in strokes.asReversed()) {
            val score = stroke.score(p)
            if (score < best && stroke.ref.value?.visible == true) {
                item = stroke.ref
                best = score
            }
        }
        return item
    }
}
