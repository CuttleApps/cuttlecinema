package io.github.shoalapps.cuttlecinema.player

/** Finds where in a file a moment of the film is, so that part can be fetched before the player asks for it. */
object FilmIndex {
    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val INFO = 0x1549A966L
    private const val SCALE = 0x2AD7B1L
    private const val CUES = 0x1C53BB6BL
    private const val CUE_POINT = 0xBBL
    private const val CUE_TIME = 0xB3L
    private const val CUE_PLACE = 0xB7L
    private const val CUE_CLUSTER = 0xF1L
    private const val CLUSTER = 0x1F43B675L

    private const val HEAD = 64 * 1024
    private const val MOST = 8 * 1024 * 1024
    /** A guess can be this far off. */
    private const val ROOM = 6L * 1024 * 1024

    /**
     * The place of [ms] in a file of [size] bytes, or a little before it. Exact for Matroska, which has a list of them,
     * and otherwise guessed from how long the film is. Null if there's nothing to go by. [read] gives up to as many bytes as it's asked for.
     */
    fun place(ms: Long, lengthMs: Long?, size: Long, read: (Long, Int) -> ByteArray): Long? {
        val exact = runCatching { matroska(ms, size, read) }.getOrElse { if (it is java.io.IOException || it is kotlinx.coroutines.CancellationException) throw it else null }
        if (exact != null) return exact
        if (lengthMs == null || lengthMs <= 0 || ms >= lengthMs) return null
        return (size.toDouble() * ms / lengthMs).toLong().minus(ROOM).coerceAtLeast(0)
    }

    private class Element(val id: Long, val from: Int, val to: Int)

    /** The elements in [bytes] from [from] up to [to]. The last may go on past the end. */
    private fun elements(bytes: ByteArray, from: Int, to: Int): Sequence<Element> = sequence {
        var at = from
        while (at < to) {
            val id = number(bytes, at, keep = true) ?: break
            val length = number(bytes, at + id.second, keep = false) ?: break
            val start = at + id.second + length.second
            val end = if (length.first < 0) Long.MAX_VALUE else start + length.first
            yield(Element(id.first, start, end.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()))
            if (end > to) break
            at = end.toInt()
        }
    }

    /** A number that says itself how long it is, and that length. -1 stands for "unknown". */
    private fun number(bytes: ByteArray, at: Int, keep: Boolean): Pair<Long, Int>? {
        if (at >= bytes.size) return null
        val first = bytes[at].toInt() and 0xff
        val length = Integer.numberOfLeadingZeros(first) - 23
        if (length > 8 || at + length > bytes.size) return null
        var value = (if (keep) first else first and (0xff shr length)).toLong()
        var ones = first and (0xff shr length) == 0xff shr length
        for (i in 1 until length) { val b = bytes[at + i].toInt() and 0xff; value = (value shl 8) or b.toLong(); ones = ones && b == 0xff }
        return (if (!keep && ones) -1L else value) to length
    }

    private fun whole(bytes: ByteArray, e: Element): Long {
        var value = 0L
        for (i in e.from until minOf(e.to, bytes.size)) value = (value shl 8) or (bytes[i].toLong() and 0xff)
        return value
    }

    private fun matroska(ms: Long, size: Long, read: (Long, Int) -> ByteArray): Long? {
        val head = read(0, HEAD)
        val top = elements(head, 0, head.size).take(3).toList()
        if (top.firstOrNull()?.id != EBML) return null
        val segment = top.firstOrNull { it.id == SEGMENT } ?: return null
        var scale = 1_000_000L
        var cues: Long? = null
        for (e in elements(head, segment.from, head.size)) {
            when (e.id) {
                SEEK_HEAD -> elements(head, e.from, minOf(e.to, head.size)).filter { it.id == SEEK }.forEach { seek ->
                    val parts = elements(head, seek.from, seek.to).toList()
                    val what = parts.firstOrNull { it.id == SEEK_ID }?.let { whole(head, it) }
                    if (what == CUES) cues = parts.firstOrNull { it.id == SEEK_POSITION }?.let { segment.from + whole(head, it) }
                }
                INFO -> elements(head, e.from, minOf(e.to, head.size)).firstOrNull { it.id == SCALE }?.let { scale = whole(head, it) }
                CLUSTER -> break
            }
        }
        val at = cues?.takeIf { it in 1 until size } ?: return null
        val start = read(at, 16)
        val id = number(start, 0, keep = true) ?: return null
        val length = number(start, id.second, keep = false) ?: return null
        if (id.first != CUES || length.first !in 1..MOST) return null
        val list = read(at + id.second + length.second, length.first.toInt())
        var best: Long? = null
        for (point in elements(list, 0, list.size)) {
            if (point.id != CUE_POINT) continue
            val parts = elements(list, point.from, minOf(point.to, list.size)).toList()
            val time = whole(list, parts.firstOrNull { it.id == CUE_TIME } ?: continue) * scale / 1_000_000
            if (time > ms) break
            val place = parts.firstOrNull { it.id == CUE_PLACE } ?: continue
            best = whole(list, elements(list, place.from, place.to).firstOrNull { it.id == CUE_CLUSTER } ?: continue)
        }
        return best?.let { segment.from + it }?.takeIf { it < size }
    }
}
