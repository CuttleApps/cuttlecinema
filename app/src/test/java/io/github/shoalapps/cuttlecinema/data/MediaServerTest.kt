package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers are cut down from ones a real Silo, Jellyfin and Emby gave. */
class MediaServerTest {
    private val answers = HashMap<String, Pair<Int, String>>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val hit = answers.entries.firstOrNull { request.path!!.startsWith(it.key) }?.value ?: (404 to "")
                return MockResponse().setResponseCode(hit.first).setBody(hit.second)
            }
        }
    }
    private val log = ErrorLog(null)
    private val client = AddonClient(OkHttpClient())
    private val servers = MediaServers(client, log, siloAppsPort = 1)
    private val base = server.url("/").toString().trimEnd('/')
    private fun saved(emby: Boolean = false) = SavedServer(base, "Shed", emby, "u1", "sam", "token", "d", listOf(ServerLibrary("l1", "Films", "movie"), ServerLibrary("l2", "Shows", "series")))
    private fun source(emby: Boolean = false) = ServerSource(saved(emby), client, log)
    private fun problem(work: suspend () -> Unit) = runCatching { runBlocking { work() } }.exceptionOrNull() as SourceException
    @After fun stop() = server.shutdown()

    @Test fun tellsTheKindsApart() = runBlocking {
        answers["/System/Info/Public"] = 200 to """{"ServerName":"Shed","Version":"4.10.3.0","Id":"1"}"""
        assertEquals(FoundServer(base, "Shed", emby = true, silo = false, codes = false), servers.find(base.removePrefix("http://")))
        answers["/System/Info/Public"] = 200 to """{"ServerName":"Shed","Version":"12.1.0","ProductName":"Jellyfin Server","Id":"1"}"""
        answers["/QuickConnect/Enabled"] = 200 to "true"
        assertEquals(FoundServer(base, "Shed", emby = false, silo = false, codes = true), servers.find("$base/web/"))
        answers["/api/v2/"] = 404 to """{"type":"https://siloserver.org/docs/api/v2/problems/jellyfin_compat_endpoint"}"""
        assertTrue(servers.find(base).silo)
    }

    @Test fun silosOwnAddressIsExplained() {
        answers["/System/Info/Public"] = 200 to "<!doctype html>"
        answers["/api/v2/"] = 404 to """{"type":"https://siloserver.org/docs/api/v2/problems/not_found"}"""
        // Nothing is beside it here.
        assertTrue(problem { servers.find(base) }.message!!.startsWith("That's Silo's own address."))
        answers.remove("/api/v2/")
        assertEquals(Fault.NOT_A_SERVER, problem { servers.find(base) }.fault)
        assertEquals(Fault.BAD_LINK, problem { servers.find("not an address") }.fault)
    }

    @Test fun signsInWithoutKeepingOrLoggingAnything() = runBlocking {
        answers["/Users/AuthenticateByName"] = 200 to """{"AccessToken":"token","User":{"Id":"u1","Name":"sam"}}"""
        answers["/UserViews"] = 200 to """{"Items":[{"Id":"l1","Name":"Films","CollectionType":"movies"},{"Id":"l3","Name":"Songs","CollectionType":"music"},{"Id":"l4","Name":"All sorts"}]}"""
        val found = FoundServer(base, "Shed", emby = false, silo = false, codes = false)
        val saved = servers.signIn(found, " sam ", "hunter2")
        assertEquals(listOf("l1" to "movie", "l4" to "movie", "l4" to "series"), saved.libraries.map { it.id to it.type })
        assertEquals("""{"Username":"sam","Pw":"hunter2"}""", server.takeRequest().body.readUtf8())
        assertTrue(server.takeRequest().getHeader("Authorization")!!.endsWith("Token=\"token\""))
        assertFalse("hunter2" in saved.toString())
        answers["/Users/AuthenticateByName"] = 401 to "hunter2 is wrong"
        val e = problem { servers.signIn(found, "sam", "hunter2") }
        assertFalse("hunter2" in e.stackTraceToString() || "hunter2" in log.text("", emptyList()) || "127.0.0.1" in log.text("", emptyList()))
    }

    @Test fun findsATitleFromElsewhereByItsImdbId() = runBlocking {
        val film = Title("movie", "Low Water", listOf(Ref("addon", "x")), imdb = "tt2")
        answers["/Items?userId=u1&SearchTerm=Low+Water"] = 200 to """{"Items":[{"Id":"a","Type":"Movie","Name":"Low Water","ProviderIds":{"Imdb":"tt1"}},{"Id":"b","Type":"Movie","Name":"Low Water","ProviderIds":{"imdb":"tt2"}}]}"""
        answers["/Items?userId=u1&Ids=b"] = 200 to """{"Items":[{"Id":"b","MediaSources":[{"Id":"m1","Name":"Long cut","Size":4200000000,"MediaStreams":[
            {"Type":"Video","Codec":"hevc","Width":3840,"Height":1600,"VideoRange":"HDR"},{"Type":"Audio","Language":"eng"},
            {"Type":"Subtitle","Index":3,"IsExternal":true,"Language":"eng","Codec":"subrip"},{"Type":"Subtitle","Index":4,"IsExternal":false,"Language":"eng"}]},{"Id":"m2","Name":"Short cut"}]}]}"""
        val (long, short) = source().versions(film, null)
        assertEquals("2160p" to "Long cut\nHEVC · HDR · 4.2 GB · eng", long.name to long.detail)
        assertEquals("$base/Videos/b/stream?static=true&mediaSourceId=m1", long.url)
        assertEquals(listOf("$base/Videos/b/m1/Subtitles/3/Stream.srt"), long.subtitles.map { it.url })
        assertEquals("Original", short.name)
        // Another film of the same name isn't it.
        assertEquals(emptyList<Version>(), source().versions(film.copy(imdb = "tt3"), null))
        // Only sure to be the same with an id of its own.
        assertNull(source().versionsKey(film.copy(imdb = null, linkedImdb = "tt2"), null))
    }

    @Test fun readsLongShowsToTheEnd() = runBlocking {
        fun page(from: Int, to: Int) = (from..to).joinToString(",", """{"TotalRecordCount":1100,"Items":[""", "]}") { """{"Id":"e$it","Name":"$it","ParentIndexNumber":1,"IndexNumber":$it}""" }
        answers["/Items?userId=u1&Ids=s"] = 200 to """{"Items":[{"Id":"s","Type":"Series","Name":"Quay Street"}]}"""
        answers["/Shows/s/Episodes?userId=u1&Fields=Overview%2CPremiereDate&StartIndex=0"] = 200 to page(1, 1000)
        answers["/Shows/s/Episodes?userId=u1&Fields=Overview%2CPremiereDate&StartIndex=1000"] = 200 to page(1001, 1100)
        val page = source().details(Title("series", "Quay Street", listOf(Ref(saved().key, "s"))))!!
        assertEquals(1100, page.episodes.size)
        assertEquals("1:1100", page.episodes.last().key)
    }

    @Test fun beingSignedOutIsSaidPlainly() {
        answers["/Users/u1/Items"] = 401 to ""
        val e = problem { source(emby = true).search("quay") }
        assertEquals("Shed wants you to sign in again. Add it again in Sources." to Fault.SIGNED_OUT, e.message to e.fault)
    }

    @Test fun keepsPlacesWithTheServer() = runBlocking {
        answers["/UserItems/Resume"] = 200 to """{"Items":[
            {"Id":"b","Type":"Movie","Name":"Low Water","RunTimeTicks":12000000000,"UserData":{"PlaybackPositionTicks":6000000000,"LastPlayedDate":"2026-12-29T02:41:42.4002687Z"}},
            {"Id":"e","Type":"Episode","Name":"Moorings","SeriesId":"s","SeriesName":"Quay Street","ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":12000000000,"UserData":{"PlaybackPositionTicks":10000000,"LastPlayedDate":"2026-12-28T02:41:42Z"}}]}"""
        val (film, show) = source().watching()
        assertEquals(Triple(600_000L, 1_200_000L, 1_798_512_102_400L), Triple(film.positionMs, film.durationMs, film.at))
        assertEquals(listOf("Quay Street", "1:2", "S1 E2"), listOf(show.title.name, show.episodeKey, show.label))
        answers["/Sessions/Playing"] = 204 to ""
        answers["/Items/b/PlaybackInfo"] = 200 to """{"PlaySessionId":"p1"}"""
        val version = Version("", "", Version.Kind.PLAY, "http://x/?a=1", own = "b/m1")
        val source = source()
        assertEquals("http://x/?a=1&playSessionId=p1", source.start(version))
        source.report(Playback(film.title, null, null, version, 600_000, 1_200_000, true, Playback.Stage.STOPPED))
        repeat(2) { server.takeRequest() }
        val sent = server.takeRequest()
        assertEquals("/Sessions/Playing/Stopped", sent.path)
        assertTrue("\"PlaySessionId\":\"p1\"" in sent.body.clone().readUtf8() && "\"PositionTicks\":6000000000" in sent.body.readUtf8())
    }

    @Test fun marksEpisodes() = runBlocking {
        answers["/UserPlayedItems/e1?userId=u1"] = 200 to "{}"
        answers["/Users/u1/PlayedItems/e2"] = 200 to "{}"
        val source = source()
        fun episode(id: String) = Episode(listOf(Ref(source.key, id)), "", 1, 1)
        val show = Title("series", "Quay Street", listOf(Ref(source.key, "s")))
        source.mark(show, listOf(episode("e1"), Episode(listOf(Ref("elsewhere", "x")), "", 1, 2)), true)
        source.mark(show, listOf(episode("e2")), false)
        val sent = List(server.requestCount) { server.takeRequest() }.takeLast(3).map { "${it.method} ${it.path}" }
        assertEquals(listOf("POST /UserPlayedItems/e1?userId=u1", "DELETE /UserPlayedItems/e2?userId=u1", "DELETE /Users/u1/PlayedItems/e2"), sent)
    }
}
