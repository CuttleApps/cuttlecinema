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
