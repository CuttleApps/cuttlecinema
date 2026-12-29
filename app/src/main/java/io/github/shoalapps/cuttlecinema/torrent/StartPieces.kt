package io.github.shoalapps.cuttlecinema.torrent

/** Which parts of a file to have ready before it plays. */
object StartPieces {
    /** Enough to find out what kind of file it is. */
    private const val HEAD = 2L * 1024 * 1024

    /** [bytes] is about half a minute. [from] is how far in it starts, from 0 to 1. How many bytes a minute takes varies, so it's a guess with room on both sides. */
    fun of(size: Long, bytes: Long, from: Float): List<LongRange> {
        val end = size - 1..size - 1
        if (from <= 0f) return listOf(0..minOf(bytes, size - 1), end)
        val middle = (size * from.toDouble()).toLong()
        return listOf(0..minOf(HEAD, size - 1), (middle - bytes / 2).coerceAtLeast(0)..minOf(middle + bytes, size - 1), end)
    }

    /** The first things a player reads: the start, the index at the end, and where it's to carry on from. As places in the file. */
    fun first(size: Long, from: Float): List<Long> =
        listOf(0L, size - 1) + if (from <= 0f) emptyList() else listOf((size * from.toDouble()).toLong().coerceIn(0, size - 1))
}
