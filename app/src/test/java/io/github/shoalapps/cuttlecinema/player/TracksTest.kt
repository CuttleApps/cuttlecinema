package io.github.shoalapps.cuttlecinema.player

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TracksTest {
    @Before fun english() = Locale.setDefault(Locale.UK)

    @Test fun readsMpvsList() {
        val tracks = Tracks.parse("""[{"id":1,"type":"video","albumart":false,"codec":"hevc","selected":true},{"id":2,"type":"video","albumart":true},
            {"id":1,"type":"audio","lang":"eng","codec":"eac3","demux-channel-count":6,"selected":true},{"id":2,"type":"audio","lang":"jpn","title":"Commentary","codec":"aac","demux-channel-count":2},
            {"id":1,"type":"sub","lang":"fr","forced":true},{"id":2,"type":"sub"}]""")
        assertEquals(listOf("Track 1", "English · Dolby Digital Plus 5.1", "Japanese · Commentary · AAC Stereo", "French · Forced", "Track 2"), tracks.map { it.label })
        assertEquals(listOf(true, true, false, false, false), tracks.map { it.selected })
    }

    @Test fun nothingPlayingHasNoTracks() {
        assertEquals(emptyList<Track>(), Tracks.parse(null))
        assertEquals(emptyList<Track>(), Tracks.parse(""))
    }
}
