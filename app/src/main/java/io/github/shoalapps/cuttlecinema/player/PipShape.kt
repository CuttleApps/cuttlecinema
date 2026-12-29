package io.github.shoalapps.cuttlecinema.player

import kotlin.math.roundToInt

/** The shape of the small window, and which part of the screen it grows out of. */
object PipShape {
    /** Android refuses anything wider than 2.39 to 1, or as much the other way. */
    private const val WIDEST = 2.38f

    /** Width and height, for a picture [aspect] times as wide as it's high. 16 by 9 until that's known. */
    fun ratio(aspect: Float): Pair<Int, Int> =
        if (!(aspect > 0f)) 16 to 9 else (aspect.coerceIn(1 / WIDEST, WIDEST) * 1000).roundToInt() to 1000

    /** The picture itself within [area] (left, top, right, bottom), without the black around it. Null if there's nothing to see. */
    fun source(area: List<Float>, aspect: Float): List<Int>? {
        val (left, top, right, bottom) = area
        val width = right - left
        val height = bottom - top
        if (width < 1 || height < 1) return null
        val shape = if (aspect > 0f) aspect else 16 / 9f
        val w = minOf(width, height * shape)
        val h = minOf(height, width / shape)
        val x = left + (width - w) / 2
        val y = top + (height - h) / 2
        return listOf(x, y, x + w, y + h).map(Float::roundToInt)
    }
}
