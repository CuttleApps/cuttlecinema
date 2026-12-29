package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers are the ones Nuvio's guide gives as examples. */
class ApiOfNuvioTest {
    private val server = MockWebServer()
    private val api = NuvioApi(OkHttpClient()) { 1_000 }.also { it.base = server.url("/").toString().removeSuffix("/") }
    private val session = NuvioSession("access", "refresh", 0)
    private fun answer(text: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(text))
    @After fun stop() = server.shutdown()

    @Test fun signsInAndRenews() = runBlocking {
        answer("""{"access_token":"a1","token_type":"bearer","expires_in":3600,"refresh_token":"r1","user":{"id":"u"}}""")
        assertEquals(NuvioSession("a1", "r1", 3_601_000), api.signIn("me@example.com", "pass"))
        val sent = server.takeRequest()
        assertEquals("/auth/v1/token?grant_type=password", sent.path)
        assertTrue(sent.getHeader("apikey")!!.startsWith("sb_publishable_"))
        assertNull(sent.getHeader("Authorization"))
        answer("""{"access_token":"a2","expires_in":3600,"refresh_token":"r2"}""")
        assertEquals("a2", api.refresh(session).access)
        assertEquals("""{"refresh_token":"refresh"}""", server.takeRequest().body.readUtf8())
    }

    @Test fun aWrongPasswordIsSaidPlainlyAndNeverRepeated() {
        answer("""{"message":"Invalid login for hunter2"}""", 400)
        val e = runCatching { runBlocking { api.signIn("me@example.com", "hunter2") } }.exceptionOrNull() as SourceException
        assertEquals("Nuvio didn't accept that email and password.", e.message)
        assertFalse("hunter2" in e.stackTraceToString())
    }

    @Test fun readsTheLibraryAndProgress() = runBlocking {
        answer("""[{"content_id":"tmdb:550","content_type":"movie","name":"The Long Tide","poster":"https://x.example/p.jpg","release_info":"1968","imdb_rating":8.8,"genres":["Drama"],"addon_base_url":"https://catalog.example.com"},
            {"content_id":"tt0000009","content_type":"series","name":"Harbour Lights","addon_base_url":null,"poster":null}]""")
        val library = api.library(session, 2)
        assertEquals(listOf(Ref("https://catalog.example.com", "tmdb:550"), Ref("nuvio", "tt0000009")), library.map { it.refs.single() })
        assertEquals(listOf(null, "tt0000009"), library.map { it.imdb })
        val sent = server.takeRequest()
        assertEquals("Bearer access", sent.getHeader("Authorization"))
        assertEquals("""{"p_profile_id":2,"p_limit":500,"p_offset":0}""", sent.body.readUtf8())

        answer("""[{"content_id":"tmdb:550","content_type":"movie","season":null,"episode":null,"position":3600000,"duration":7920000,"last_watched":5},
            {"content_id":"tt0000009","content_type":"series","season":1,"episode":1,"position":3400000,"duration":3480000,"last_watched":9}]""")
        val (show, film) = api.progress(session, 1, 4)
        assertEquals("""{"p_profile_id":1,"p_since_last_watched":4,"p_limit":200}""", server.takeRequest().body.readUtf8())
        assertEquals(3_600_000, NuvioProgressReader.entry(film, library[0], emptyList(), "2026-12-29")!!.positionMs)
        // That episode was finished, so the one after it is next.
        val next = NuvioProgressReader.entry(show, library[1], listOf(1, 2).map { Episode(listOf(Ref("a", "$it")), "", 1, it) }, "2026-12-29")!!
        assertEquals("1:2" to true, next.episodeKey to next.isNext)
        assertNull(NuvioProgressReader.entry(show, library[1], emptyList(), "2026-12-29"))
    }

    @Test fun findsLanguagesWhateverTheyAreCalled() {
        fun read(text: String) = NuvioApi.languagesIn(Json.parseToJsonElement(text))
        assertEquals(NuvioLanguages(subtitles = "en"), read("""{"theme":"dark","player_quality":"auto","subtitle_language":"en","auto_play_next":true}"""))
        assertEquals(NuvioLanguages("ja", null, "en", "fr"), read("""{"player":{"preferredAudioLanguage":"jpn","subtitles":{"secondaryLanguage":"fr","language":"English"}}}"""))
        val phone = java.util.Locale.getDefault().language
        assertEquals(NuvioLanguages(sound = phone, noSubtitles = true), read("""{"preferred_audio_language":"device","subtitle_language":"none","app_language":"de"}"""))
        assertEquals(NuvioLanguages(), read("""{"secondary_subtitle_language":"none","audio_boost":"high"}"""))
    }

    @Test fun theLaterOfTwoPlacesStays() {
        fun at(id: String, position: Long, at: Long) = Watching(Title("movie", id, listOf(Ref("a", id)), id), null, "", position, 100, at)
        val merged = WatchList.merge(listOf(at("tt1", 10, 5), at("tt2", 10, 5)), listOf(at("tt1", 50, 4), at("tt2", 50, 6), at("tt3", 50, 1)))
        assertEquals(listOf("tt2" to 50L, "tt1" to 10L, "tt3" to 50L), merged.map { it.title.name to it.positionMs })
    }

    private fun playback(title: Title, episode: Episode? = null, at: Long = 600_000) =
        Playback(title, episode, null, Version("", "", Version.Kind.PLAY), at, 1_200_000, false, Playback.Stage.GOING)

    @Test fun recordsWhatWasWatchedTheWayNuvioDoes() {
        val film = Title("movie", "Low Water", listOf(Ref("addon", "tmdb:550")), imdb = "tt2")
        assertEquals(NuvioProgress("tt2", "movie", null, null, 600_000, 1_200_000, 5, "tt2"), NuvioProgressReader.record(playback(film), emptyList(), emptySet(), 5))
        // The id it has in the account comes first.
        assertEquals("tmdb:550", NuvioProgressReader.record(playback(film), listOf(film.copy(imdb = null)), emptySet(), 5)!!.contentId)
        // A cut of a show has only its add-on's id, and never the usual one's.
        val cut = Title("series", "Another cut", listOf(Ref("addon", "cut")), linkedImdb = "tt9")
        assertEquals(NuvioProgress("cut", "series", 1, 2, 600_000, 1_200_000, 5, "cut-2"), NuvioProgressReader.record(playback(cut, Episode(listOf(Ref("addon", "cut-2")), "", 1, 2)), emptyList(), emptySet(), 5))
        // Something only a server at home has is nobody else's business.
        val home = Title("movie", "Birthday", listOf(Ref("http://10.0.0.2#u", "9")))
        assertNull(NuvioProgressReader.record(playback(home), emptyList(), setOf("http://10.0.0.2#u"), 5))
        assertNull(NuvioProgressReader.record(playback(film, at = 3_000), emptyList(), emptySet(), 5))
    }

    @Test fun neverSendsOverSomethingNewer() = runBlocking {
        fun at(season: Int?, episode: Int?, at: Long) = NuvioProgress("tt9", "series", season, episode, 1, 2, at, "v")
        assertEquals(listOf(at(1, 2, 5)), NuvioProgressReader.toSend(listOf(at(1, 1, 5), at(1, 2, 5)), listOf(at(1, 1, 6), at(1, 2, 4))))
        answer("", 204)
        api.push(session, 2, listOf(at(1, 2, 5)))
        val sent = server.takeRequest()
        assertEquals("/rest/v1/rpc/sync_push_watch_progress", sent.path)
        assertEquals("""{"p_profile_id":2,"p_entries":[{"content_id":"tt9","content_type":"series","video_id":"v","season":1,"episode":2,"position":1,"duration":2,"last_watched":5}]}""", sent.body.readUtf8())
    }

    @Test fun marksGoBothWaysAndNothingIsTakenAway() = runBlocking {
        answer("""[{"content_id":"tt9","content_type":"series","season":1,"episode":2,"watched_at":70},{"content_id":"tt5","content_type":"movie","watched_at":60},{"content_id":"tt9","content_type":"series","season":1,"episode":1,"watched_at":40}]""")
        assertEquals(listOf(NuvioSeen("tt9", 1, 2, 70)), api.history(session, 2, 50))
        assertEquals("""{"p_profile_id":2,"p_page":1,"p_page_size":500}""", server.takeRequest().body.readUtf8())
        answer("", 204)
        api.pushHistory(session, 2, listOf(NuvioSeen("tt9", 1, 3, 80, "Quay")))
        val sent = server.takeRequest()
        assertEquals("/rest/v1/rpc/sync_push_watched_items", sent.path)
        assertEquals("""{"p_profile_id":2,"p_items":[{"content_id":"tt9","content_type":"series","title":"Quay","season":1,"episode":3,"watched_at":80}]}""", sent.body.readUtf8())
    }
}
