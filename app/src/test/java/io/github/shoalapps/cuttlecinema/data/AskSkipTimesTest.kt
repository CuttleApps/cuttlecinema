package io.github.shoalapps.cuttlecinema.data

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AskSkipTimesTest {
    private val times = SkipTimes(AddonClient(OkHttpClient()), ErrorLog(null))
    private fun title(type: String, imdb: String?) = Title(type, "x", listOf(Ref("a", "b")), imdb)
    private fun episode(season: Int?, number: Int?) = Episode(listOf(Ref("a", "c")), "y", season, number)

    @Test fun asksOnlyWhatCanBeLookedUp() {
        assertEquals("imdb_id=tt0000009&season=1&episode=2", times.question(title("series", "tt0000009"), episode(1, 2)))
        assertEquals("imdb_id=tt0000009&is_movie=true", times.question(title("movie", "tt0000009"), null))
        assertNull(times.question(title("series", "tt0000009"), episode(0, 2)))
        assertNull(times.question(title("series", "tt0000009"), null))
        assertNull(times.question(title("series", null), episode(1, 2)))
        assertNull(times.question(title("series", "tt0000009&x=1"), episode(1, 2)))
    }

    @Test fun readsWhatWasTimed() {
        val all = SkipTimes.parse("""{"imdb_id":"tt0000009","intro":{"start_ms":61000,"end_ms":120500,"start_sec":61,"confidence":0.9},"recap":{"start_ms":0,"end_ms":60000},"outro":{"start_ms":2500000,"end_ms":2600000},"no_intro":false}""")
        assertEquals(listOf(Skip(Skip.Kind.RECAP, 0, 60_000), Skip(Skip.Kind.INTRO, 61_000, 120_500), Skip(Skip.Kind.CREDITS, 2_500_000, 2_600_000)), all)
        assertEquals(emptyList<Skip>(), SkipTimes.parse("""{"intro":null,"recap":null,"outro":null,"no_intro":true}"""))
        // Nonsense is left out rather than offered.
        assertEquals(emptyList<Skip>(), SkipTimes.parse("""{"intro":{"start_ms":9000,"end_ms":4000},"recap":{"start_ms":5},"outro":{"start_ms":"soon"}}"""))
        assertThrows(SourceException::class.java) { SkipTimes.parse("<html>") }
    }

    @Test fun aFilmsCreditsStopAtTheSceneAfterThem() {
        val all = SkipTimes.parse("""{"outro":{"start_ms":100000,"end_ms":200000},"post_credits":{"start_ms":150000,"end_ms":170000}}""")
        assertEquals(listOf(Skip(Skip.Kind.CREDITS, 100_000, 150_000)), all)
    }

    @Test fun knowsWhenItIsOverAndWhenItRunsToTheEnd() {
        val credits = Skip(Skip.Kind.CREDITS, 100_000, 195_000)
        assertTrue(credits.covers(100_000)); assertFalse(credits.covers(194_500)); assertFalse(credits.covers(99_999))
        assertTrue(credits.toEnd(200_000)); assertFalse(credits.toEnd(260_000)); assertFalse(credits.toEnd(0))
        assertTrue(credits.copy(endMs = null).covers(999_999))
    }

    @Test fun aRecutShowIsntAskedAbout() {
        val times = SkipTimes(AddonClient(okhttp3.OkHttpClient()), ErrorLog(java.io.File("nowhere")))
        val episode = Episode(listOf(Ref("a", "x")), "One", 1, 1)
        fun ask(name: String) = times.question(Title("series", name, listOf(Ref("a", "x")), imdb = "tt0388629"), episode)
        listOf("One Pace", "Muhn Pace", "One Piece: Fan Edit", "One Piece Recut").forEach { org.junit.Assert.assertNull(it, ask(it)) }
        org.junit.Assert.assertNotNull(ask("One Piece"))
    }
}
