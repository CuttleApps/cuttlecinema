package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeTest {
    private fun film(source: String, id: String, imdb: String? = null, name: String = id, poster: String? = null) =
        Title("movie", name, listOf(Ref(source, id)), imdb, poster = poster)

    @Test fun theSameFilmFromTwoSourcesIsOne() {
        val merged = Merge.list(listOf(film("a", "tt1", "tt1"), film("a", "tt2", "tt2"), film("b", "library-9", "tt1", poster = "p")))
        assertEquals(listOf("tt1", "tt2"), merged.map { it.imdb })
        assertEquals(listOf(Ref("a", "tt1"), Ref("b", "library-9")), merged[0].refs)
        assertEquals("p", merged[0].poster)
    }

    @Test fun sourcesCanUseTheSameIdForDifferentFilms() {
        assertEquals(2, Merge.list(listOf(film("a", "1"), film("b", "1"))).size)
        assertFalse(film("a", "1").sameAs(film("b", "1")))
        assertTrue(film("a", "1").sameAs(film("a", "1", imdb = "tt1")))
    }

    private fun list(metas: String, source: String = "a") = AddonParser.titles("""{"metas":[$metas]}""", "series", source)

    @Test fun versionsOfOneShowStayApart() {
        val link = """"links":[{"name":"8.9","category":"imdb","url":"https://www.imdb.com/title/tt0000009/"}]"""
        val linked = list("""{"id":"cut","name":"Cut",$link},{"id":"cut-dub","name":"Cut (dub)",$link},{"id":"cut-long","name":"Cut (long)",$link}""")
        val numbered = list("""{"id":"cut","name":"Cut","imdb_id":"tt0000009"},{"id":"cut-dub","name":"Cut (dub)","imdb_id":"tt0000009"}""")
        val show = list("""{"id":"tt0000009","name":"The show"}""", "b")
        for (cuts in listOf(linked, numbered)) {
            val names = cuts.map { it.name }
            assertEquals(names, Merge.list(cuts).map { it.name })
            // Page by page, and beside the show they were cut from, in either order.
            assertEquals(names, cuts.fold(emptyList<Title>()) { all, t -> Merge.list(all + t) }.map { it.name })
            assertEquals(names + "The show", Merge.list(cuts + show).map { it.name })
            assertEquals(listOf("The show") + names, Merge.list(show + cuts).map { it.name })
            assertEquals(cuts.size, Merge.list(cuts).map { it.key }.distinct().size)
            assertFalse(cuts[0].sameAs(cuts[1]))
            // So being part way through one says nothing about the other.
            val watching = cuts.fold(emptyList<Watching>()) { all, t -> WatchList.update(all, Watching(t, "1:1", "", 60_000, 600_000)) }
            assertEquals(cuts.size, watching.size)
        }
    }

    @Test fun theNextEpisodeTakesThePlaceOfAFinishedOne() {
        val show = Title("series", "Show", listOf(Ref("a", "s")))
        fun ep(season: Int, n: Int, released: String? = null) = Episode(listOf(Ref("a", "$season-$n")), "x", season, n, released = released)
        val all = listOf(ep(1, 1), ep(1, 2, "2026-01-01"), ep(1, 3, "2027-01-01"), ep(0, 1))
        assertEquals("1:2", Episodes.after(all[0], all, "2026-12-29")?.key)
        assertEquals(null, Episodes.after(all[1], all, "2026-12-29"))
        assertEquals("1:3", Episodes.after(all[1], all, "2027-01-01")?.key)
        assertEquals(null, Episodes.after(all[2], all, "2027-01-01"))
        val film = Watching(film("a", "tt1", "tt1"), null, "", 60_000, 600_000)
        val list = WatchList.nextUp(listOf(film, Watching(show, "1:1", "S1 E1", 60_000, 600_000)), show, all[1])
        assertEquals(listOf("1:2", null), list.map { it.episodeKey })
        assertEquals(listOf(true, false), list.map { it.isNext })
        // Starting it moves it from "Next up" to "Carry on watching".
        assertEquals(listOf(false, false), WatchList.update(list, Watching(show, "1:2", "S1 E2", 20_000, 600_000)).map { it.isNext })
    }

    @Test fun aFilmAndAShowAreNeverTheSame() {
        assertEquals(2, Merge.list(listOf(film("a", "tt1", "tt1"), film("a", "tt1", "tt1").copy(type = "series"))).size)
    }

    @Test fun episodesMatchBySeasonAndNumber() {
        val show = Title("series", "Show", listOf(Ref("a", "tt1")), "tt1")
        fun ep(source: String, id: String, n: Int, overview: String? = null) = Episode(listOf(Ref(source, id)), "Ep $n", 1, n, overview = overview)
        val page = Merge.pages(TitlePage(show, listOf(ep("a", "tt1:1:2", 2))), TitlePage(show, listOf(ep("b", "x1", 1), ep("b", "x2", 2, "About it"))))
        assertEquals(listOf("1:1", "1:2"), page.episodes.map { it.key })
        assertEquals(listOf("tt1:1:2", "x2"), page.episodes[1].refs.map { it.id })
        assertEquals("About it", page.episodes[1].overview)
    }

    @Test fun progressIsKeptForOneOfEachTitleUntilItIsFinished() {
        val a = film("a", "tt1", "tt1")
        val b = film("b", "9", "tt1")
        val started = WatchList.update(emptyList(), Watching(a, null, "", 60_000, 600_000))
        assertTrue(WatchList.update(emptyList(), Watching(a, null, "", 5_000, 600_000)).isEmpty())
        assertEquals(90_000, WatchList.update(started, Watching(b, null, "", 90_000, 600_000)).single().positionMs)
        assertTrue(WatchList.update(started, Watching(b, null, "", 590_000, 600_000)).isEmpty())
    }
}
