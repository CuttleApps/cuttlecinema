package io.github.shoalapps.cuttlecinema.player

import io.github.shoalapps.cuttlecinema.data.SubtitleLink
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

    @Test fun knowsALanguageHoweverItIsWritten() {
        assertEquals(List(5) { "en" }, listOf("en", "eng", "en-GB", "EN_us", "English").map(Languages::code))
        assertEquals(listOf("de", "de", "pt", "pt", "ja", "he", "id"), listOf("ger", "deu", "pob", "pt-BR", "jpn", "iw", "ind").map(Languages::code))
        assertEquals(listOf(null, null, null, null), listOf("und", "", null, "Track 2").map(Languages::code))
        assertEquals(setOf("de", "deu", "ger"), Languages.spellings("de").split(',').toSet())
        assertEquals("en", Languages.choices().first())
        assertEquals(Languages.choices(), Languages.choices().distinct())
        Languages.choices().forEach { assertEquals(it, Languages.code(it) ?: it) }
    }

    @Test fun takesSubtitlesFromASourceOnlyWhenTheFileHasNone() {
        fun sound(language: String) = Track(1, Track.Kind.AUDIO, "", true, language)
        fun subs(language: String, forced: Boolean = false) = Track(1, Track.Kind.SUBTITLES, "", false, language, forced)
        val links = listOf(SubtitleLink("a", "fre"), SubtitleLink("b", "eng"))
        val always = MpvEngine.Wishes(subtitles = "en")
        val foreign = always.copy(mode = 1)
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja")), links, always))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(listOf(sound("ja"), subs("en")), links, always))
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja"), subs("en", forced = true)), links, always))
        assertEquals(Tracks.Add.NotYet, Tracks.subtitlesToAdd(listOf(sound("ja")), links.take(1), always))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(listOf(sound("en")), links, foreign))
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja")), links, foreign))
    }

    @Test fun nothingPlayingHasNoTracks() {
        assertEquals(emptyList<Track>(), Tracks.parse(null))
        assertEquals(emptyList<Track>(), Tracks.parse(""))
    }
}
