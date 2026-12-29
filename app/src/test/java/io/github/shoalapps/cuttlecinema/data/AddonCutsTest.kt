package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class AddonCutsTest {
    @Test fun everyCutOfAnEpisodeHasItsStreams() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/stream/series/ep1.json" -> MockResponse().setBody("""{"streams":[{"name":"Usual","url":"https://x.example/1"}]}""")
                "/stream/series/ep1-long.json" -> MockResponse().setBody("""{"streams":[{"name":"Extended","url":"https://x.example/2"}]}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val base = server.url("/").toString().removeSuffix("/")
        val source = AddonSource(AddonParser.manifest(base, """{"name":"Cuts","types":["series"],"resources":["stream"]}"""), AddonClient(OkHttpClient()), ErrorLog(null))
        val page = AddonParser.page("""{"meta":{"id":"cut","type":"series","name":"Cut","videos":[
            {"id":"ep1","season":1,"episode":1,"title":"One"},{"id":"ep1-long","season":1,"episode":1,"title":"One, extended"}]}}""", "series", base)!!
        assertEquals(listOf("Usual", "Extended"), runBlocking { source.versions(page.title, page.episodes.single()) }.map { it.name })
        server.shutdown()
    }
}
