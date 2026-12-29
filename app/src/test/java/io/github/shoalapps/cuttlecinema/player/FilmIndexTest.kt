package io.github.shoalapps.cuttlecinema.player

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class FilmIndexTest {
    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun element(id: String, body: ByteArray) = hex(id) + byteArrayOf((0x40 or (body.size shr 8)).toByte(), body.size.toByte()) + body
    private fun number(value: Long) = (3 downTo 0).map { (value shr (it * 8)).toByte() }.toByteArray()
    private fun List<ByteArray>.join() = ByteArrayOutputStream().also { out -> forEach(out::write) }.toByteArray()

    private fun point(time: Long, cluster: Long) = element("BB", listOf(element("B3", number(time)), element("B7", listOf(element("F7", number(1)), element("F1", number(cluster))).join())).join())

    /** Pictures every ten seconds, listed at the end of the file. */
    private val film = run {
        val list = element("1C53BB6B", (0..9).map { point(it * 10_000L, 1_000L + it * 5_000) }.join())
        val info = element("1549A966", element("2AD7B1", number(1_000_000)))
        val place = 60_000L
        val seek = element("114D9B74", element("4DBB", listOf(element("53AB", hex("1C53BB6B")), element("53AC", number(place))).join()))
        val start = element("1A45DFA3", ByteArray(20))
        // As long as it likes.
        val segment = hex("18538067") + hex("01FFFFFFFFFFFFFF")
        val inside = listOf(seek, info, hex("1F43B675") + hex("01FFFFFFFFFFFFFF")).join()
        Triple(start + segment + inside + ByteArray((place - inside.size).toInt()) + list, (start + segment).size, place)
    }

    private fun place(bytes: ByteArray, ms: Long, length: Long?) =
        FilmIndex.place(ms, length, bytes.size.toLong()) { at, n -> bytes.copyOfRange(at.toInt(), minOf(bytes.size, at.toInt() + n)) }

    @Test fun matroskaSaysWhereAMomentIs() {
        val (bytes, start) = film
        assertEquals(start + 1_000L, place(bytes, 9_999, null))
        assertEquals(start + 46_000L, place(bytes, 90_000, null))
        assertEquals(start + 46_000L, place(bytes, 95_000, null))
    }

    @Test fun otherFilesAreGuessedAtWithRoomToSpare() {
        val bytes = ByteArray(100)
        assertEquals(null, place(bytes, 10_000, null))
        assertEquals(494L * 1024 * 1024, FilmIndex.place(50_000, 100_000, 1000L * 1024 * 1024) { _, n -> ByteArray(minOf(n, 100)) })
        // Nonsense where the list should be.
        assertEquals(0L, place(film.first.copyOf(60_010), 90_000, 100_000))
    }
}
