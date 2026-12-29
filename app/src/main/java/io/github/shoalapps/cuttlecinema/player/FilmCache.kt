package io.github.shoalapps.cuttlecinema.player

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Keeps what the player has fetched of a film on the phone, until something else plays. mpv goes back over what
 * it has already read whenever the sound or subtitles are changed, and would otherwise download that again.
 * It can also have the start of the next episode here before it's asked for.
 *
 * mpv reads from an address on this phone. What can't be kept, such as a live playlist, is sent on to its own address.
 */
class FilmCache(http: OkHttpClient, private val dir: File, private val room: () -> Long = { roomIn(dir) }) {
    private val http = http.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    /** Part of the address, so other apps on the phone can't guess it. */
    private val secret = UUID.randomUUID().toString()
    private var server: ServerSocket? = null
    @Volatile private var playing: Film? = null
    @Volatile private var ready: Film? = null

    /** Where to play [url] from: here, or the address itself if there's nothing to gain or no room. */
    @Synchronized fun play(url: String, headers: Map<String, String>): String {
        playing?.takeIf { it.isFor(url, headers) }?.let { return address(it) }
        val next = ready?.takeIf { it.isFor(url, headers) }
        if (next != null) ready = null
        close()
        val blocks = (minOf(MOST, room() / 4) / BLOCK).toInt()
        val film = next ?: if (blocks * BLOCK < LEAST || !keepable(url)) return url else Film(url, headers)
        film.most = maxOf(film.most, blocks)
        film.wanted = true
        playing = film
        return address(film)
    }

    /** A moment of a film that lasts [lengthMs], as far as that's known. */
    data class Moment(val ms: Long, val lengthMs: Long?)

    private fun next(url: String, headers: Map<String, String>, bytes: Long): Film? = synchronized(this) {
        if (playing?.isFor(url, headers) == true || !keepable(url) || room() < bytes * 4) return null
        val film = ready?.takeIf { it.isFor(url, headers) } ?: Film(url, headers).also { ready?.close(); ready = it }
        film.most = maxOf(film.most, (bytes / BLOCK).toInt() + 6)
        film
    }

    /**
     * Fetches [bytes] of something from where it will start, which is [from] when that isn't the beginning. Also its
     * first moment, which says what kind of file it is, and its end, where many films keep their index.
     */
    suspend fun getReady(url: String, headers: Map<String, String>, bytes: Long, from: Moment? = null) {
        val film = next(url, headers, bytes + HEAD + END) ?: return
        fetching {
            film.fill(0, if (from == null) bytes else HEAD)
            if (film.size > END) film.fill(film.size - END, film.size)
            if (from != null) film.place(from)?.let { film.fill(it, it + bytes) }
        }
    }

    /** Where to read what's next from while it isn't playing yet. Up to [bytes] of it are kept. */
    fun readFrom(url: String, headers: Map<String, String>, bytes: Long): String? = next(url, headers, bytes)?.let { address(it) + QUIET }

    /** Fetches [bytes] of what's playing from [from] on, where it's about to jump to. */
    suspend fun getPart(from: Moment, bytes: Long) {
        val film = playing ?: return
        fetching { film.place(from)?.let { film.add(it, it + bytes) } }
    }

    /** Fetches what comes before the place where it started to play, unless that's more than [most]. */
    suspend fun getBefore(most: Long) {
        val film = playing ?: return
        val to = film.started
        if (to in 1..most) fetching { film.add(0, to) }
    }

    private suspend fun fetching(work: suspend () -> Unit) = withContext(Dispatchers.IO) {
        try { work() } catch (e: CancellationException) { throw e } catch (e: IOException) { /* Playing it says what's wrong. */ }
    }

    /** What's playing has been closed. The next one stays. */
    @Synchronized fun close() {
        playing?.close()
        playing = null
    }

    private fun keepable(url: String): Boolean {
        val path = (url.toHttpUrlOrNull() ?: return false).encodedPath.lowercase()
        return LISTS.none(path::endsWith)
    }

    private fun address(film: Film): String {
        val server = server ?: ServerSocket(0, 16, InetAddress.getByName("127.0.0.1")).also { server = it; serve(it) }
        return "http://127.0.0.1:${server.localPort}/$secret/${film.id}"
    }

    // ---------------- One film ----------------

    /** The server said no. */
    private class Refused(val code: Int) : IOException()
    /** It can't be fetched a part at a time, or isn't a film but a list of its pieces. */
    private class Unkept : IOException()

    /** A block of the film, of which it has the bytes [from] up to [to]. */
    private class Slot(val index: Int) { var from = 0; var to = 0 }

    /** An answer being read, that has got to [at]. */
    private class Source(val call: Call, val stream: InputStream, var at: Long) : Closeable {
        var left = 0L
        // Cancelled, because closing it would first read some of the rest.
        override fun close() = call.cancel()
    }

    private inner class Film(val url: String, val headers: Map<String, String>) {
        val id = UUID.randomUUID().toString()
        private val place = File(dir, id)
        private var file: RandomAccessFile? = null
        /** By their number in the film. The one that hasn't been used for longest is first. */
        private val slots = LinkedHashMap<Long, Slot>(64, .75f, true)
        var most = 0
        @Volatile var closed = false
        /** It's being played, so nothing else is to fetch it. */
        @Volatile var wanted = false
        /** -1 until the server has said. */
        @Volatile var size = -1L
        /** Where the player last began to read on and on. */
        @Volatile var started = 0L
        /** Left by the last reader, for the next to carry on with. */
        private var parked: Source? = null

        fun isFor(url: String, headers: Map<String, String>) = !closed && this.url == url && this.headers == headers

        @Synchronized fun close() {
            closed = true
            parked?.close()
            parked = null
            runCatching { file?.close() }
            place.delete()
        }

        /** Reads what's here from [at] on. 0 if that has yet to be fetched. */
        @Synchronized fun read(at: Long, into: ByteArray): Int {
            val slot = slots[at / BLOCK] ?: return 0
            val start = (at % BLOCK).toInt()
            if (closed || start < slot.from || start >= slot.to) return 0
            val file = file ?: return 0
            file.seek(slot.index * BLOCK + start)
            return file.read(into, 0, minOf(into.size, slot.to - start)).coerceAtLeast(0)
        }

        @Synchronized private fun write(at: Long, bytes: ByteArray, count: Int) {
            if (closed || most == 0) return
            try {
                val file = file ?: run { dir.mkdirs(); RandomAccessFile(place, "rw").also { file = it } }
                var done = 0
                while (done < count) {
                    val number = (at + done) / BLOCK
                    val start = ((at + done) % BLOCK).toInt()
                    val n = minOf(count - done, (BLOCK - start).toInt())
                    val slot = slots[number] ?: free().also { slots[number] = it }
                    // It keeps one stretch, so what isn't next to it starts another.
                    if (start !in slot.from..slot.to) { slot.from = start; slot.to = start }
                    file.seek(slot.index * BLOCK + start)
                    file.write(bytes, done, n)
                    slot.to = maxOf(slot.to, start + n)
                    done += n
                }
            } catch (e: IOException) {
                // The phone is full. It plays on without being kept.
                most = 0
                slots.clear()
            }
        }

        private fun free(): Slot {
            if (slots.size < most) return Slot(slots.size)
            val oldest = slots.entries.first()
            slots.remove(oldest.key)
            return Slot(oldest.value.index)
        }

        @Synchronized private fun park(source: Source?) {
            parked?.takeIf { it !== source }?.close()
            parked = source
            source?.left = System.nanoTime()
            if (closed) { source?.close(); parked = null }
        }

        @Synchronized private fun unpark(at: Long): Source? {
            val source = parked?.takeIf { it.at == at } ?: return null
            parked = null
            // A server may have given up on one that was left alone for long, without saying so.
            if (System.nanoTime() - source.left < PARKED_NS) return source
            source.close()
            return null
        }

        private fun ask(at: Long): Source {
            val address = url.toHttpUrlOrNull() ?: throw Unkept()
            val request = Request.Builder().url(address).header("User-Agent", "CuttleCinema")
            if (address.username.isNotEmpty()) request.header("Authorization", Credentials.basic(address.username, address.password))
            headers.forEach { (k, v) -> runCatching { request.header(k, v) } }
            // Asked for in so many words, or OkHttp would ask for it zipped.
            request.header("Accept-Encoding", "identity").header("Range", "bytes=$at-")
            val call = http.newCall(request.build())
            val answer = call.execute()
            try {
                if (answer.code !in 200..299) throw Refused(answer.code)
                val total = answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                val type = answer.header("Content-Type").orEmpty().lowercase()
                if (answer.code != 206 || total == null || total < SMALL || UNKEPT.any { it in type }) throw Unkept()
                if (size >= 0 && total != size) throw Refused(410)
                size = total
                return Source(call, answer.body!!.byteStream(), at)
            } catch (e: IOException) {
                call.cancel()
                throw e
            }
        }

        /** Asks the server for [at] if it isn't here, so that it's known how large the film is. */
        fun begin(at: Long) { if (size < 0) synchronized(slots) { if (size < 0) park(ask(at)) } }

        /** Passes on everything from [from] up to [to], from here or from the server. */
        fun pass(from: Long, to: Long, check: () -> Unit = {}, /** Leaves the player's own connection alone. */ apart: Boolean = false, give: (ByteArray, Int) -> Unit) {
            val bytes = ByteArray(64 * 1024)
            var at = from
            var source: Source? = null
            var failed = 0
            try {
                while (at < to) {
                    check()
                    if (closed) throw IOException("Closed")
                    var n = read(at, bytes)
                    if (n == 0) try {
                        val now = source?.takeIf { it.at == at } ?: run { source?.close(); source = null; ((if (apart) null else unpark(at)) ?: ask(at)).also { source = it } }
                        n = now.stream.read(bytes)
                        if (n < 0) throw IOException("It ended early")
                        write(at, bytes, n)
                        now.at += n
                        failed = 0
                    } catch (e: Refused) {
                        throw e
                    } catch (e: Unkept) {
                        throw e
                    } catch (e: IOException) {
                        source?.close()
                        source = null
                        if (closed || failed == WAITS_MS.size) throw e
                        Thread.sleep(WAITS_MS[failed++])
                        continue
                    }
                    n = minOf(n.toLong(), to - at).toInt()
                    give(bytes, n)
                    at += n
                }
            } finally { if (apart) source?.close() else source?.let(::park) }
        }

        suspend fun fill(from: Long, to: Long) {
            begin(from)
            val job = coroutineContext
            pass(from, minOf(to, size), check = { job.ensureActive(); if (wanted) throw IOException("It's being played") }) { _, _ -> }
        }

        /** The same for a part of what's playing. */
        suspend fun add(from: Long, to: Long) {
            val job = coroutineContext
            if (size > 0) pass(from, minOf(to, size), check = { job.ensureActive() }, apart = true) { _, _ -> }
        }

        /** Where [moment] is in the file. */
        suspend fun place(moment: Moment): Long? {
            if (size <= 0) return null
            val job = coroutineContext
            // Mostly here already, as the player reads the same.
            return FilmIndex.place(moment.ms, moment.lengthMs, size) { at, count ->
                val out = java.io.ByteArrayOutputStream()
                pass(at, minOf(at + count, size), check = { job.ensureActive() }, apart = true) { bytes, n -> out.write(bytes, 0, n) }
                out.toByteArray()
            }
        }
    }

    // ---------------- The player's side ----------------

    private fun serve(server: ServerSocket) = thread(name = "film-server", isDaemon = true) {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (e: IOException) { break }
            thread(name = "film-request", isDaemon = true) {
                // The player hangs up whenever it wants another part.
                try { socket.use(::answer) } catch (e: IOException) { }
            }
        }
    }

    private fun answer(socket: Socket) {
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val first = input.readLine()?.split(' ') ?: return
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.take(100).toList()
        val out = socket.getOutputStream()
        fun say(status: String, vararg fields: String) =
            out.write((listOf("HTTP/1.1 $status", *fields, "Connection: close").joinToString("\r\n") + "\r\n\r\n").toByteArray())
        val path = first.getOrElse(1) { "" }
        val quiet = path.endsWith(QUIET)
        val name = path.removePrefix("/$secret/").removeSuffix(QUIET)
        val film = listOfNotNull(playing, ready).firstOrNull { it.id == name }
        if (first[0] !in setOf("GET", "HEAD") || film == null) return say("404 Not Found", "Content-Length: 0")
        val asked = headers.firstOrNull { it.startsWith("range:", true) }?.substringAfter('=')?.trim()
        val from = asked?.substringBefore('-')?.toLongOrNull() ?: 0
        try { film.begin(from) } catch (e: Refused) {
            return say("${e.code} Refused", "Content-Length: 0")
        } catch (e: Unkept) {
            return say("302 Found", "Location: ${film.url}", "Content-Length: 0")
        }
        val size = film.size
        if (from >= size) return say("416 Range Not Satisfiable", "Content-Range: bytes */$size", "Content-Length: 0")
        val to = asked?.substringAfter('-')?.toLongOrNull()?.plus(1)?.coerceIn(from + 1, size) ?: size
        val about = arrayOf("Content-Type: application/octet-stream", "Accept-Ranges: bytes", "Content-Length: ${to - from}")
        if (asked == null) say("200 OK", *about) else say("206 Partial Content", "Content-Range: bytes $from-${to - 1}/$size", *about)
        if (first[0] != "GET") return
        var sent = 0L
        film.pass(from, to, apart = quiet) { bytes, n ->
            out.write(bytes, 0, n)
            sent += n
            // Less than this is only a look at the file's index.
            if (!quiet && sent > END && sent - n <= END) film.started = from
        }
    }

    init { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        /** Added to the address by a reader that isn't the player. */
        const val QUIET = "/quiet"
        /** A folder that isn't there has no room, as far as Java is concerned. */
        private fun roomIn(dir: File): Long { dir.mkdirs(); return dir.usableSpace }

        private const val HEAD = 1024L * 1024
        private const val BLOCK = 512L * 1024
        private const val MOST = 384L * 1024 * 1024
        /** With less than this it would hardly have what mpv goes back to. */
        private const val LEAST = 128L * 1024 * 1024
        private const val END = 1024L * 1024
        /** No film is this small, but a list of pieces is. */
        private const val SMALL = 512L * 1024
        private const val PARKED_NS = 15_000_000_000L
        private val WAITS_MS = longArrayOf(250, 500, 1_000, 2_000, 4_000, 4_000)
        private val LISTS = listOf(".m3u8", ".m3u", ".mpd", ".ism/manifest")
        private val UNKEPT = listOf("mpegurl", "dash+xml", "text/", "json")
    }
}
