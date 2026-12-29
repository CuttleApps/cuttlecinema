package io.github.shoalapps.cuttlecinema.player

import io.github.shoalapps.cuttlecinema.data.Choice
import io.github.shoalapps.cuttlecinema.data.Choices
import io.github.shoalapps.cuttlecinema.data.Ref
import io.github.shoalapps.cuttlecinema.data.SubtitleLink
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.data.TrackPick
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
        val always = MpvEngine.Wishes(subtitles = listOf("en"))
        val foreign = always.copy(mode = 1)
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja")), links, always))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(listOf(sound("ja"), subs("en")), links, always))
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja"), subs("en", forced = true)), links, always))
        assertEquals(Tracks.Add.NotYet, Tracks.subtitlesToAdd(listOf(sound("ja")), links.take(1), always))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(listOf(sound("en")), links, foreign))
        assertEquals(Tracks.Add.One(links[1]), Tracks.subtitlesToAdd(listOf(sound("ja")), links, foreign))
    }

    @Test fun theSecondLanguageWaitsForEverySource() {
        val sound = Track(1, Track.Kind.AUDIO, "", true, "ja")
        val french = listOf(SubtitleLink("a", "fre"))
        val both = MpvEngine.Wishes(subtitles = listOf("en", "fr"))
        assertEquals(Tracks.Add.NotYet, Tracks.subtitlesToAdd(listOf(sound), french, both))
        assertEquals(Tracks.Add.One(french[0]), Tracks.subtitlesToAdd(listOf(sound), french, both, all = true))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(listOf(sound), emptyList(), both, all = true))
    }

    @Test fun aSourcesSubtitlesComeFirstWhenTheyWerePickedLastTime() {
        val file = listOf(Track(1, Track.Kind.SUBTITLES, "", true, "en"))
        val link = SubtitleLink("a", "eng")
        val wishes = MpvEngine.Wishes(subtitles = listOf("en"), fromSource = true)
        assertEquals(Tracks.Add.NotYet, Tracks.subtitlesToAdd(file, emptyList(), wishes))
        assertEquals(Tracks.Add.One(link), Tracks.subtitlesToAdd(file, listOf(link), wishes))
        assertEquals(Tracks.Add.Nothing, Tracks.subtitlesToAdd(file, emptyList(), wishes, all = true))
    }

    @Test fun whatWasPickedForAShowComesBeforeTheSettings() {
        val title = Title("series", "Harbour Lights", listOf(Ref("a", "tt9")))
        val choice = Choice(title, sound = TrackPick("ja"), subtitles = TrackPick("en"))
        assertEquals(MpvEngine.Wishes(listOf("ja", "en", "fr"), listOf("en", "de"), 0), Tracks.wishes(choice, listOf("en", "fr"), listOf("de", "en"), 2))
        assertEquals(2, Tracks.wishes(Choice(title, noSubtitles = true), emptyList(), listOf("en"), 0).mode)
        assertEquals(MpvEngine.Wishes(listOf("en"), emptyList(), 1), Tracks.wishes(null, listOf("en", ""), listOf("", ""), 1))
    }

    @Test fun findsTheTrackMostLikeTheOnePicked() {
        fun subs(id: Int, language: String?, name: String?, forced: Boolean = false) = Track(id, Track.Kind.SUBTITLES, "", false, language, forced, name)
        val file = listOf(subs(1, "en", "Signs & Songs"), subs(2, "en", "Full Dialogue"), subs(3, "fr", "Full Dialogue"), subs(4, "en", null, forced = true))
        fun like(pick: TrackPick) = Tracks.like(pick, file, Track.Kind.SUBTITLES)?.id
        assertEquals(2, like(TrackPick("en", "full dialogue")))
        assertEquals(2, like(TrackPick("en", "Dialogue [Group]")))
        assertEquals(1, like(TrackPick("en", "Signs")))
        assertEquals(4, like(TrackPick("en", null, forced = true)))
        assertEquals(null, like(TrackPick("de", "Full Dialogue")))
        assertEquals(null, like(TrackPick(null, "Something else")))
        // Nothing to go by but the language, so not the one that's called a commentary.
        val sound = listOf(Track(1, Track.Kind.AUDIO, "", true, "en", name = "Commentary"), Track(2, Track.Kind.AUDIO, "", false, "en"))
        assertEquals(2, Tracks.like(TrackPick("en"), sound, Track.Kind.AUDIO)?.id)
    }

    @Test fun oneChoiceIsKeptForEachShow() {
        val show = Title("series", "Harbour Lights", listOf(Ref("a", "tt9")), description = "Long")
        val other = Title("series", "Other", listOf(Ref("a", "tt8")))
        var list = Choices.update(emptyList(), show) { it.copy(sound = TrackPick("ja")) }
        list = Choices.update(list, other) { it.copy(noSubtitles = true) }
        list = Choices.update(list, show) { it.copy(subtitles = TrackPick("en")) }
        assertEquals(2, list.size)
        assertEquals(TrackPick("ja") to TrackPick("en"), Choices.of(list, show)!!.let { it.sound to it.subtitles })
        assertEquals(null, list[0].title.description)
    }

    @Test fun nothingPlayingHasNoTracks() {
        assertEquals(emptyList<Track>(), Tracks.parse(null))
        assertEquals(emptyList<Track>(), Tracks.parse(""))
    }
}
