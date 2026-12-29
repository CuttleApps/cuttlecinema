package io.github.shoalapps.cuttlecinema.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentPartsTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    @Test fun writesMagnets() {
        assertEquals("magnet:?xt=urn:btih:$hash&tr=udp%3A%2F%2Ft.example%3A80%2Fannounce", Magnet.of(hash, listOf("tracker:udp://t.example:80/announce", "dht:$hash", "file:///x")))
        listOf("", "00", "$hash&dn=x", "z".repeat(40)).forEach { assertNull(it, Magnet.of(it, emptyList())) }
        assertEquals("magnet:?dn=a&xt=urn:btih:$hash", Magnet.link("magnet:?dn=a&xt=urn:btih:$hash"))
        assertNull(Magnet.link("magnet:?xt=urn:btih:00"))
    }

    @Test fun picksTheFile() {
        val files = listOf("Show/extras.mkv" to 5L, "Show/E1.mkv" to 90L, "Show/E2.mkv" to 80L, "Show/pictures.zip" to 900L).mapIndexed { i, (p, s) -> TorrentFiles.Entry(i, p, s) }
        assertEquals(2, TorrentFiles.choose(files, 2, null))
        assertEquals(2, TorrentFiles.choose(files, null, "e2.mkv"))
        assertEquals(1, TorrentFiles.choose(files, null, null))
        // Not a video, so it can't be what was meant.
        assertEquals(1, TorrentFiles.choose(files, 3, null))
        assertNull(TorrentFiles.choose(files.takeLast(1), null, null))
    }

    @Test fun readsRanges() {
        assertEquals(0L..99L, ByteRange.of(null, 100))
        assertEquals(10L..99L, ByteRange.of(" bytes=10-", 100))
        assertEquals(10L..20L, ByteRange.of("bytes=10-20", 100))
        assertEquals(10L..99L, ByteRange.of("bytes=10-500", 100))
        assertEquals(95L..99L, ByteRange.of("bytes=-5", 100))
        assertNull(ByteRange.of("bytes=100-", 100))
    }
}
