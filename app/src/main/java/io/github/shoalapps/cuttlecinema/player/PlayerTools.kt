package io.github.shoalapps.cuttlecinema.player

import java.util.Locale
import kotlin.math.roundToInt

/** "4:05" or "1:42:00". */
fun formatDuration(totalSec: Long): String {
    val t = totalSec.coerceAtLeast(0)
    val h = t / 3600
    val m = t % 3600 / 60
    return if (h > 0) String.format(Locale.UK, "%d:%02d:%02d", h, m, t % 60) else String.format(Locale.UK, "%d:%02d", m, t % 60)
}

/** The playback speed slider's range; it moves in steps of 0.05. */
const val MIN_SPEED = 0.25f
const val MAX_SPEED = 3f

/** The nearest step of 0.05 within range. Counted in whole steps, so there's no float drift. */
fun snapSpeed(speed: Float): Float = (speed.coerceIn(MIN_SPEED, MAX_SPEED) * 20f).roundToInt() / 20f

/** "1.15x", "1.5x", "2x". */
fun formatSpeed(speed: Float): String =
    String.format(Locale.UK, "%.2f", speed).trimEnd('0').trimEnd('.') + "x"

/**
 * Double-tapping to seek, and tapping on to go further: after the first two taps, each one more on
 * the same side is another step, as long as they keep coming.
 */
class TapSeek(private val windowMs: Long = 900) {
    private var left = false
    private var lastMs = Long.MIN_VALUE / 2
    /** Steps gone so far in one direction. */
    var steps = 0
        private set

    private fun going(left: Boolean, nowMs: Long) = steps > 0 && left == this.left && nowMs - lastMs <= windowMs

    /** Two taps close together. Returns the steps to go now: two once it's under way. */
    fun doubleTap(left: Boolean, nowMs: Long): Int = step(left, nowMs, if (going(left, nowMs)) 2 else 1)

    /** One tap. Returns the steps to go now, or 0 if it's an ordinary tap. */
    fun tap(left: Boolean, nowMs: Long): Int = if (going(left, nowMs)) step(left, nowMs, 1) else 0

    private fun step(left: Boolean, nowMs: Long, by: Int): Int {
        steps = if (going(left, nowMs)) steps + by else by
        this.left = left
        lastMs = nowMs
        return by
    }
}
