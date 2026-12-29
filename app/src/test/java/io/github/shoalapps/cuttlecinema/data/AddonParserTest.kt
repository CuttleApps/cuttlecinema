package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonParserTest {
    @Test fun readsAManifest() {
        val m = AddonParser.manifest("https://a.b", """{"id":"x","name":"Films","version":"1.2.0","types":["movie"],"idPrefixes":["tt"],
            "resources":["catalog",{"name":"stream","types":["series"],"idPrefixes":["kitsu:"]},"meta"],
            "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Drama"]},{"name":"skip"},{"name":"search"}]},
                        {"type":"movie","id":"find","extra":[{"name":"search","isRequired":true}]},
                        {"type":"movie","id":"old","extraSupported":["skip"],"extraRequired":["genre"]}]}""")
        assertTrue(m.answers("meta", "movie", "tt1"))
        assertFalse(m.answers("meta", "movie", "kitsu:1"))
        assertTrue(m.answers("stream", "series", "kitsu:1"))
        assertFalse(m.answers("stream", "movie", "tt1"))
        assertEquals(listOf("top"), m.catalogs.filter { it.browsable }.map { it.id })
        assertEquals(listOf("top", "find"), m.catalogs.filter { it.searchable }.map { it.id })
        assertEquals(Category("top", "movie", "Popular", listOf("Drama"), paged = true), m.catalogs[0].category)
    }

    @Test fun saysWhatIsWrongWithALink() {
        fun said(text: String) = assertThrows(SourceException::class.java) { AddonParser.manifest("https://a.b", text) }.message!!
        assertTrue("Nuvio plugin" in said("""{"name":"Repo","version":"1","scrapers":[{"id":"a","filename":"a.js"}]}"""))
        assertTrue("isn't an add-on" in said("""{"name":"Something"}"""))
        assertTrue("didn't give an add-on" in said("<html>"))
    }

    @Test fun readsASeries() {
        val page = AddonParser.page("""{"meta":{"id":"kitsu:7","imdb_id":"tt7","type":"series","name":"Show","imdbRating":8.1,"genre":"Drama, Crime","videos":[
            {"id":"kitsu:7:0","season":0,"episode":1,"title":"Extra"},{"id":"kitsu:7:2","season":1,"number":2,"name":"Two"},{"id":"kitsu:7:1","season":1,"episode":1,"title":"One"},{"title":"No id"}]}}""", "series", "src")!!
        assertEquals("tt7", page.title.imdb)
        assertEquals("8.1", page.title.rating)
        assertEquals(listOf("Drama", "Crime"), page.title.genres)
        assertEquals(listOf("S1 E1", "S1 E2", "Special E1"), page.episodes.map { it.label })
    }

    @Test fun aFilmsOwnVideoIsNotAnEpisode() {
        val page = AddonParser.page("""{"meta":{"id":"x1","type":"movie","name":"Film","videos":[{"id":"x1-video","title":"Film"}]}}""", "movie", "src")!!
        assertTrue(page.episodes.isEmpty())
        assertEquals("x1-video", page.title.refs.single().videoId)
    }

    @Test fun sortsVersionsByWhatCanBeDoneWithThem() {
        val v = AddonParser.versions("""{"streams":[{"url":"https://v/a.mkv","name":"4K","description":"HEVC","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://r","Bad":"a\r\nX: y"}},"videoSize":123}},
            {"ytId":"abc_-1"},{"externalUrl":"https://shop"},{"infoHash":"00"},{"url":"file:///data/x"},{"url":"edl://x"},{"externalUrl":"intent://x"}]}""")
        val (play, open, no) = Version.Kind.entries
        assertEquals(listOf(play, open, open, no, no, no, no), v.map { it.kind })
        assertEquals(mapOf("Referer" to "https://r"), v[0].headers)
        assertEquals("https://www.youtube.com/watch?v=abc_-1", v[1].url)
    }

    @Test fun anAnswerWithNothingInItIsEmpty() {
        assertNull(AddonParser.page("""{"meta":null}""", "movie", "s"))
        assertTrue(AddonParser.versions("""{"streams":null}""").isEmpty())
    }

    @Test fun listsThatNeedAGenreStartOnTheFirst() {
        val m = AddonParser.manifest("https://a.b", """{"id":"x","name":"X","resources":["catalog"],"types":["movie"],
            "catalogs":[{"type":"movie","id":"a","extra":[{"name":"genre","isRequired":true,"options":["Drama","Crime"]}]}]}""")
        assertTrue(m.catalogs.single().browsable)
        assertTrue(m.catalogs.single().category.needsGenre)
    }

    @Test fun anAddonThatNamesNoKindsIsAskedForAll() {
        val m = AddonParser.manifest("https://a.b", """{"id":"x","name":"X","resources":["stream"]}""")
        assertTrue(m.answers("stream", "series", "tt1:1:1"))
    }

    @Test fun readsTorrents() {
        val v = AddonParser.versions("""{"streams":[{"infoHash":"00"},{"url":"magnet:?xt=urn:btih:00"},{"nzbUrl":"https://n"}]}""")
        assertEquals(listOf(true, true, false), v.map { it.torrent })
        assertTrue(v.all { it.kind == Version.Kind.UNSUPPORTED })
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val good = AddonParser.versions("""{"streams":[{"infoHash":"$hash","fileIdx":3,"sources":["tracker:udp://t.example:80"],"behaviorHints":{"filename":"E3.mkv"}}]}""").single()
        assertEquals(Version("", "", Version.Kind.PLAY, "magnet:?xt=urn:btih:$hash&tr=udp%3A%2F%2Ft.example%3A80", filename = "E3.mkv", torrent = true, fileIndex = 3), good)
    }

    @Test fun findsTheImdbIdWhereverItIs() {
        fun imdb(meta: String) = AddonParser.page("""{"meta":{"id":"tmdb:5","type":"series","name":"Show",$meta}}""", "series", "src")!!.title.also { assertNull(it.imdb) }.linkedImdb
        assertEquals("tt77", imdb(""""links":[{"name":"8.1","category":"imdb","url":"https://www.imdb.com/title/tt77/"}]"""))
        assertEquals("tt77", imdb(""""videos":[{"id":"tt77:1:1"},{"id":"tt77:1:2"}]"""))
        assertNull(imdb(""""videos":[{"id":"tt77:1:1"},{"id":"tt78:1:1"}]"""))
        assertNull(imdb(""""videos":[{"id":"tmdb:5:1:1"}]"""))
        // A link to something else isn't this title.
        assertNull(imdb(""""links":[{"name":"Similar","category":"similar","url":"https://imdb.com/title/tt1"}]"""))
    }
}
