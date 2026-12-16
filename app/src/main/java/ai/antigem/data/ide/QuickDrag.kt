package ai.antigem.data.ide

import kotlin.math.roundToInt

/** Keep the original slot until pointer-up. Scrolling moves the content under the finger. */
internal class QuickDrag(val source: Int, val height: Int, val grab: Float) {
    fun top(pointerY: Float, viewport: Int) = (pointerY - grab).coerceIn(0f, (viewport - height).coerceAtLeast(0).toFloat())

    fun destination(top: Float, first: Int, scrolled: Int, last: Int): Int =
        (first + ((top + scrolled) / height).roundToInt()).coerceIn(0, last)

    fun shift(slot: Int, target: Int) = when {
        slot > source && slot <= target -> -height
        slot < source && slot >= target -> height
        else -> 0
    }

    /** Pixels per second. Increase speed gradually near the edges at any refresh rate. */
    fun velocity(top: Float, viewport: Int): Float {
        val remaining = viewport - height
        if (remaining <= 0) return 0f
        val edge = minOf(height * .65f, remaining / 2f)
        return when {
            top < edge -> (top - edge) / edge
            top > remaining - edge -> (top - remaining + edge) / edge
            else -> 0f
        } * height * 8f
    }
}
