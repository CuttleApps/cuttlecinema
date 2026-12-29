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

/** What a TV is told a file is. */
object TvFormat {
    /** From FFmpeg's name for it, or null for what no TV plays. MKV depends on the TV, so it's worth a try. */
    fun of(format: String?): String? {
        val names = format.orEmpty().lowercase().split(',')
        return when {
            "hls" in names -> "application/x-mpegURL"
            "mp4" in names -> "video/mp4"
            "mkv" in names || "matroska" in names -> "video/x-matroska"
            "mpegts" in names -> "video/mp2t"
            else -> null
        }
    }
}
