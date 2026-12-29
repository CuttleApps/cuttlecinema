package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlikeTest {
    private fun version(name: String, detail: String, torrent: Boolean = true, group: String? = null) = Version(name, detail, Version.Kind.PLAY, "x", torrent = torrent, group = group)

    @Test fun keepsTheQualityAndLanguage() {
        val playing = version("Shared 1080p", "Harbour.Lights.S01E01.1080p.WEB.x265-Quay")
        val next = listOf(
            version("Shared 4K", "Harbour.Lights.S01E02.2160p.WEB.x265-Quay"),
            version("Shared 1080p", "Harbour.Lights.S01E02.1080p.WEB.x264.German-Pier"),
            version("Shared 1080p", "Harbour.Lights.S01E02.1080p.WEB.x265-Quay"),
        )
        assertEquals(next[2], Alike.pick(playing, next))
        assertNull(Alike.pick(playing, emptyList()))
    }

    @Test fun anAddOnsOwnGroupCountsMost() {
        val playing = version("A", "one 1080p", group = "quay|1080p")
        val next = listOf(version("A", "one 1080p"), version("B", "two", group = "quay|1080p"))
        assertEquals(next[1], Alike.pick(playing, next))
    }
}
