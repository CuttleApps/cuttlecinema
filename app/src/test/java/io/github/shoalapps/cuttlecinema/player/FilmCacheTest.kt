package io.github.shoalapps.cuttlecinema.player

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FilmCacheTest {
    private val film = Random(1).nextBytes(6 * MB)
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val dir = File(System.getProperty("java.io.tmpdir"), "film-cache-test-${System.nanoTime()}")
    private var room = Long.MAX_VALUE
    private val cache = FilmCache(OkHttpClient(), dir) { room }
    /** Hangs up part way through the first answer. */
    private var breaks = false

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range").orEmpty()
                asked += "${request.path} ${range.removePrefix("bytes=")}"
                if (request.path == "/gone.mkv") return MockResponse().setResponseCode(404)
                if (request.path == "/list") return MockResponse().setHeader("Content-Type", "application/x-mpegURL").setBody("#EXTM3U")
                if (request.getHeader("X-Key") != "k") return MockResponse().setResponseCode(403)
                val from = range.removePrefix("bytes=").substringBefore('-').toInt()
                val answer = MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $from-${film.size - 1}/${film.size}").setBody(Buffer().write(film, from, film.size - from))
                if (breaks) { breaks = false; answer.socketPolicy = SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY }
                return answer
            }
        }
    }

    @After fun stop() { cache.close(); server.shutdown(); dir.deleteRecursively() }

    private fun url(name: String) = server.url("/$name").toString()
    private val key = mapOf("X-Key" to "k")
    private fun open(address: String, from: Int, to: Int? = null) = (URL(address).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        setRequestProperty("Range", "bytes=$from-${to?.minus(1) ?: ""}")
    }
    private fun get(address: String, from: Int, to: Int? = null) = open(address, from, to).inputStream.use { it.readBytes() }

    @Test fun whatWasReadIsNotAskedForAgain() {
        val address = cache.play(url("a.mkv"), key)
        assertArrayEquals(film, get(address, 0))
        assertArrayEquals(film.copyOfRange(MB, 3 * MB), get(address, MB, 3 * MB))
        assertArrayEquals(film.copyOfRange(5 * MB + 7, film.size), get(address, 5 * MB + 7))
        assertEquals(listOf("/a.mkv 0-"), asked)
        // Playing the same again has it all too.
        assertEquals(address, cache.play(url("a.mkv"), key))
    }

    @Test fun readingOnAfterGoingBackCarriesOnWithTheSameAnswer() {
        val address = cache.play(url("a.mkv"), key)
        get(address, 0, 2 * MB)
        assertArrayEquals(film.copyOfRange(MB, 6 * MB), get(address, MB))
        assertTrue("$asked", asked.size <= 2 && asked.none { it.endsWith(" ${MB}-") })
    }

    @Test fun theNextOneStartsFromHere() = runBlocking {
        cache.play(url("a.mkv"), key)
        cache.getReady(url("b.mkv"), key, 2L * MB)
        assertEquals(listOf("/b.mkv 0-", "/b.mkv ${5 * MB}-"), asked)
        val address = cache.play(url("b.mkv"), key)
        assertArrayEquals(film.copyOfRange(0, 2 * MB), get(address, 0, 2 * MB))
        assertArrayEquals(film.copyOfRange(5 * MB + 100, 6 * MB), get(address, 5 * MB + 100))
        assertEquals(2, asked.size)
        assertArrayEquals(film, get(address, 0))
        // The one before it takes no more room.
        assertEquals(1, dir.list()!!.size)
    }

    @Test fun aBrokenConnectionIsPickedUpWhereItStopped() {
        breaks = true
        assertArrayEquals(film, get(cache.play(url("a.mkv"), key), 0))
        assertEquals("$asked", 2, asked.size)
    }

    @Test fun aPhoneWithRoomIsSeenToHaveIt() {
        // Android empties this folder when it likes, folder and all.
        dir.deleteRecursively()
        assertEquals(dir.absoluteFile.parentFile!!.usableSpace >= 512L * MB, FilmCache(OkHttpClient(), dir).play(url("a.mkv"), key).startsWith("http://127.0.0.1"))
    }

    @Test fun whatCannotBeKeptIsLeftToThePlayer() {
        assertEquals("http://x/a.m3u8?b=c", cache.play("http://x/a.m3u8?b=c", key))
        val list = open(cache.play(url("list"), key), 0)
        assertEquals(302 to url("list"), list.responseCode to list.getHeaderField("Location"))
        assertEquals(404, open(cache.play(url("gone.mkv"), key), 0).responseCode)
        room = 100L * MB
        assertEquals(url("a.mkv"), cache.play(url("a.mkv"), key))
    }

    @Test fun theNextOneCanStartFurtherIn() = runBlocking {
        cache.getReady(url("b.mkv"), key, 1L * MB, FilmCache.Moment(50_000, 60_000))
        // Its first moment, its end, and nothing in between: a guess at the place leaves room before it, which here is everything.
        assertEquals("/b.mkv 0-", asked.first())
        val address = cache.play(url("b.mkv"), key)
        assertEquals(address + FilmCache.QUIET, address + "/quiet")
        assertArrayEquals(film.copyOfRange(0, MB), get(address + FilmCache.QUIET, 0, MB))
    }

    @Test fun whatWasLeftOutComesAfterwards() = runBlocking {
        val address = cache.play(url("a.mkv"), key)
        get(address, 4 * MB)
        cache.getBefore(5L * MB)
        assertEquals(listOf("/a.mkv ${4 * MB}-", "/a.mkv 0-"), asked)
        assertArrayEquals(film, get(address, 0))
        assertEquals(2, asked.size)
    }

    private companion object { const val MB = 1024 * 1024 }
}
