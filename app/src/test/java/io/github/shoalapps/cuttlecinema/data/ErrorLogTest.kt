package io.github.shoalapps.cuttlecinema.data

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The log is shared with strangers, so what matters most is what isn't in it. */
class ErrorLogTest {
    /** Every piece of a private add-on link, and of what was being watched, that must never appear. */
    private val secrets = listOf("private-host", "example", "hunter2", "tok3n", "Secret Films", "secret-kind", "The Long Tide", "long tide", "tt1234", "manifest.json", "http")
    private val base = "https://private-host.example/hunter2?key=tok3n"

    private fun addon(log: ErrorLog, answer: Interceptor): AddonSource {
        val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).addInterceptor(answer).build()
        val manifest = AddonParser.manifest(base, """{"id":"com.secret","name":"Secret Films","types":["movie","secret-kind"],"resources":["catalog","meta","stream","subtitles"],
            "catalogs":[{"type":"movie","id":"Secret Films","extra":[{"name":"search"}]}]}""")
        return AddonSource(manifest, AddonClient(http), log)
    }

    private fun answer(code: Int, body: String) = Interceptor { c ->
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(code).message("no hunter2").body(body.toResponseBody("text/html".toMediaType())).build()
    }

    private fun useAll(source: AddonSource) = runBlocking {
        listOf("movie", "secret-kind").forEach { type ->
            val title = Title(type = type, name = "The Long Tide", refs = listOf(Ref(source.key, "tt1234")), imdb = "tt1234")
            runCatching { source.details(title) }
            runCatching { source.versions(title, null) }
            runCatching { source.subtitles(title, null, Version("The Long Tide", "", Version.Kind.PLAY, "https://private-host.example/a")) }
        }
        runCatching { source.titles(source.categories.first(), null, 0) }
        runCatching { source.search("long tide") }
        Unit
    }

    @Test fun nothingPrivateGetsIn() {
        val answers = listOf(
            answer(403, "hunter2"), answer(200, "<html>Secret Films</html>"), answer(200, "Secret Films"), answer(200, """{"streams":[{"infoHash":"00","name":"The Long Tide"}]}"""),
            Interceptor { throw IOException("failed to connect to private-host.example/1.2.3.4") },
            Interceptor { throw java.net.UnknownHostException("private-host.example") },
            // Not one the app expects, and it names the link in its message.
            Interceptor { throw IllegalStateException("bad answer from $base for The Long Tide", IOException(base)) },
        )
        answers.forEach { answer ->
            val file = File.createTempFile("log", ".json")
            val log = ErrorLog(file)
            val source = addon(log, answer)
            useAll(source)
            log.crashed(RuntimeException("crashed on $base"))
            val shared = log.text("App 1.0.1, Android 15, arm64-v8a", listOf(source))
            secrets.forEach { assertFalse("$it in\n$shared", it in shared || it in file.readText()) }
            assertTrue(shared, "Add-on 1" in shared)
            file.delete()
        }
    }

    @Test fun saysWhatWentWrong() {
        val log = ErrorLog(null) { 0 }
        useAll(addon(log, answer(403, "")))
        val shared = log.text("App", emptyList())
        assertTrue(shared, "Add-on 1, getting streams (movie): it answered with an error (403)" in shared)
        assertTrue(shared, "(another kind)" in shared)
    }

    @Test fun repeatsAreCountedAndItSurvivesARestart() {
        val file = File.createTempFile("log", ".json")
        val log = ErrorLog(file)
        repeat(3) { log.failed("a", Step.LISTS, "movie", Fault.TOO_SLOW, ms = 100L * it) }
        log.failed("b", Step.LISTS, "movie", Fault.TOO_SLOW)
        val again = ErrorLog(file)
        val text = again.text("App", emptyList())
        assertTrue(text, "3 times" in text && "Add-on 2" in text)
        again.clear()
        assertTrue(again.isEmpty)
        assertTrue(ErrorLog(file).isEmpty)
        file.delete()
    }

    @Test fun itDoesNotGrowForever() {
        val log = ErrorLog(null)
        repeat(1000) { log.failed("a", Step.LISTS, "movie", Fault.ERROR_CODE, code = it) }
        assertEquals(150, log.text("App", emptyList()).lines().count { "it answered with an error" in it })
    }

    @Test fun saysWhichIdsDidNotMatch() {
        val log = ErrorLog(null) { 0 }
        val streams = AddonSource(AddonParser.manifest(base, """{"name":"Secret Films","types":["movie","series"],"resources":["stream"],"idPrefixes":["tt","secretfilms:"]}"""), AddonClient(OkHttpClient()), log)
        val episode = Episode(listOf(Ref("other", "tmdb:5:1:2")), "Two", 1, 2)
        val title = Title("anime", "The Long Tide", listOf(Ref("other", "tmdb:5")))
        val takes = streams.missingIds(title, episode)!!
        log.missingIds(streams.key, title.type, title.refs.map { it.id }, takes)
        val shared = log.text("App", listOf(streams))
        assertTrue(shared, "(has tmdb; takes imdb, its own)" in shared)
        assertFalse(shared, "secret" in shared.lowercase())
        // Known by its IMDb id it can be asked, and a source of films only is no fault for a show.
        assertEquals(null, streams.missingIds(title.copy(imdb = "tt1234"), episode))
        assertEquals("series tt1234:1:2", streams.versionsKey(title.copy(imdb = "tt1234"), episode))
        val films = AddonSource(AddonParser.manifest(base, """{"name":"F","types":["movie"],"resources":["stream"],"idPrefixes":["tt"]}"""), AddonClient(OkHttpClient()), log)
        assertEquals(null, films.missingIds(title, episode))
    }
}
