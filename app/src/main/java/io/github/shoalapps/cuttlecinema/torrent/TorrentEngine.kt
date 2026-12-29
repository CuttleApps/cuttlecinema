package io.github.shoalapps.cuttlecinema.torrent

import io.github.shoalapps.cuttlecinema.data.Fault
import io.github.shoalapps.cuttlecinema.data.SourceException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack

/**
 * Downloads what's being watched, in the order it's watched, and hands it to the player through an
 * address only this phone can reach. It can also have the start of what's next ready. What it downloads
 * goes in [dir] and is deleted when it stops, and it uploads to other people for no longer than that.
 * What a torrent holds and who shared it is small, and kept in memory's folder so that opening it again is quicker.
 */
class TorrentEngine(private val dir: File, memory: File, private val settings: (SettingsPack) -> Unit = {}) {
    /** How it's going, for the player to show while waiting. */
    data class Progress(val people: Int, val bytesPerSecond: Long)

    /** One torrent, in a folder of its own. A season can be one torrent, with a file for each episode. */
    private class Torrent(val hash: String, val handle: TorrentHandle, val folder: File, info: TorrentInfo) {
        // Copied out, because libtorrent's own list goes when the torrent does, and reading it then ends the app.
        val pieceLength = info.pieceLength()
        val pieceCount = info.numPieces()
        val files: List<TorrentFiles.Entry>
        val offsets: List<Long>

        init {
            val all = info.files()
            files = (0 until all.numFiles()).map { TorrentFiles.Entry(it, all.filePath(it), all.fileSize(it)) }
            offsets = files.map { all.fileOffset(it.index) }
        }

        fun pieces(index: Int) = (offsets[index] / pieceLength).toInt()..((offsets[index] + maxOf(files[index].size, 1) - 1) / pieceLength).toInt()
    }

    private class Open(val torrent: Torrent, val index: Int) {
        val handle get() = torrent.handle
        val file = File(torrent.folder, torrent.files[index].path)
        @Volatile var closed = false
        /** Which request the player made last. Only that one decides what to fetch first. */
        @Volatile var latest = 0
        /** What to fetch before it plays. */
        var wanted: Set<Int> = emptySet()
        val size = torrent.files[index].size
        val offset = torrent.offsets[index]
        fun piece(at: Long) = ((offset + at) / torrent.pieceLength).toInt()
    }

    private val memory = TorrentMemory(memory)
    private val turn = Mutex()
    private var session: SessionManager? = null
    @Volatile private var open: Open? = null
    /** The next one, with only its start and end fetched. */
    @Volatile private var ready: Open? = null
    /** Being looked for, so it's known who shares it before anything else is. */
    @Volatile private var finding: TorrentHandle? = null
    private var server: ServerSocket? = null
    /** Part of the address, so other apps on the phone can't guess it. */
    private val secret = UUID.randomUUID().toString()

    val progress: Progress? get() = (open?.handle ?: finding)?.takeIf { it.isValid }?.status()?.let { Progress(it.numPeers(), it.downloadPayloadRate().toLong()) }

    /** Gets to know the network that people are found through, which takes a while the first time. */
    suspend fun warmUp() = withContext(Dispatchers.IO) { turn.withLock { if (session == null) session = start() } }

    /**
     * Finds [magnet]'s video and gives the address to play it from. [name] and [index] say which file, when it has several.
     * [from] is how far in it will start, from 0 to 1.
     */
    suspend fun open(magnet: String, index: Int? = null, name: String? = null, from: Float = 0f): String = withContext(Dispatchers.IO) {
        turn.withLock {
            val hash = hash(magnet)
            open?.closed = true
            // The start may be here already, or the last episode came in the same torrent.
            val known = listOfNotNull(ready?.torrent, open?.torrent).firstOrNull { it.hash == hash }
            close(known)
            var found: Torrent? = null
            try {
                val torrent = known ?: find(magnet, hash).also { found = it }
                val at = choose(torrent, index, name)
                fetchOnly(torrent, torrent.pieces(at).toSet())
                val next = Open(torrent, at)
                // The player asks for these one after the other, but they can all be on their way at once.
                StartPieces.first(next.size, from).map(next::piece).distinct().forEach { torrent.handle.piecePriority(it, Priority.TOP_PRIORITY) }
                if (known == null) waitForPeople(torrent)
                open = next
            } catch (e: Throwable) {
                known ?: found?.let(::remove)
                close(null)
                throw e
            }
            val server = server ?: ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { server = it; serve(it) }
            "http://127.0.0.1:${server.localPort}/$secret/${UUID.randomUUID()}"
        }
    }

    /**
     * Fetches the start of what's likely to be played next, and the end, where many films keep their index.
     * [from] is how far in it will start, from 0 to 1, and then the part around there is fetched too. True once that's under way.
     */
    suspend fun prepare(magnet: String, index: Int? = null, name: String? = null, from: Float = 0f): Boolean = withContext(Dispatchers.IO) {
        turn.withLock {
            val now = open
            val hash = hash(magnet)
            try {
                val torrent = now?.torrent?.takeIf { it.hash == hash } ?: ready?.torrent?.takeIf { it.hash == hash } ?: find(magnet, hash)
                val next = Open(torrent, choose(torrent, index, name))
                ready?.closed = true
                ready?.torrent?.let { if (it !== torrent && it !== now?.torrent) remove(it) }
                next.wanted = StartPieces.of(next.size, startBytes(next.size), from).flatMap { next.piece(it.first)..next.piece(it.last) }.toSet()
                if (torrent === now?.torrent) next.wanted.forEach { if (it !in torrent.pieces(now.index)) torrent.handle.piecePriority(it, Priority.LOW) }
                else fetchOnly(torrent, next.wanted)
                ready = next
                true
            } catch (e: SourceException) { false }
        }
    }

    /** Where to read what [prepare] has got ready from, before it plays. Null when there's nothing. */
    fun readFrom(): String? {
        val server = server ?: return null
        return if (ready == null) null else "http://127.0.0.1:${server.localPort}/$secret$NEXT"
    }

    /** How much of what [prepare] asked for is here, from 0 to 1. */
    val readiness: Float get() = ready?.let { r ->
        r.wanted.count { r.handle.isValid && r.handle.havePiece(it) }.toFloat() / r.wanted.size.coerceAtLeast(1)
    } ?: 0f

    /** About the first half minute of an episode. */
    private fun startBytes(size: Long) = (size / 80).coerceIn(MIN_START, MAX_START).coerceAtMost(size - 1)

    private fun hash(magnet: String) = runCatching { AddTorrentParams.parseMagnetUri(magnet).let { p -> p.infoHashes.best.toHex().also { _ -> check(p.swig() != null) } } }.getOrNull()
        ?: throw SourceException("This torrent's link is broken. Try another stream.", Fault.BAD_LINK)

    /** Adds [magnet] and waits until someone has told what's in it. */
    private suspend fun find(magnet: String, hash: String): Torrent {
        val session = session ?: start().also { session = it }
        session.resume()
        val folder = File(dir, UUID.randomUUID().toString()).apply { mkdirs() }
        val known = memory.recall(hash)
        val link = AddTorrentParams.parseMagnetUri(magnet)
        if (known != null) session.download(known.info, folder, null, null, known.people + link.peers(), TorrentFlags.SEQUENTIAL_DOWNLOAD)
        else session.download(magnet, folder, TorrentFlags.SEQUENTIAL_DOWNLOAD)
        var handle: TorrentHandle? = null
        try {
            repeat((FIND_MS / STEP_MS).toInt()) {
                val found = handle ?: session.find(Sha1Hash.parseHex(hash))?.takeIf { it.isValid }?.also {
                    handle = it
                    finding = it
                    // What's remembered is only what's in it. Where to ask comes with the link, and can change.
                    if (known != null) link.trackers.forEach { t -> it.addTracker(AnnounceEntry(t)) }
                }
                if (found?.status()?.hasMetadata() == true) {
                    val info = found.torrentFile()
                    if (known == null) memory.keep(hash, info)
                    return Torrent(hash, found, folder, info)
                }
                delay(STEP_MS)
            }
            throw nobody()
        } catch (e: Throwable) {
            handle?.let { h -> runCatching { session.remove(h) } }
            folder.deleteRecursively()
            throw e
        } finally { finding = null }
    }

    /** What's in it can be known from last time with nobody there to send it. */
    private suspend fun waitForPeople(torrent: Torrent) {
        finding = torrent.handle
        try {
            repeat((FIND_MS / STEP_MS).toInt()) {
                if (torrent.handle.status().numPeers() > 0) return
                delay(STEP_MS)
            }
        } finally { finding = null }
        throw nobody()
    }

    private fun nobody() = SourceException("Nobody is sharing this torrent right now. Try another stream.", Fault.NO_PEOPLE)

    private fun choose(torrent: Torrent, index: Int?, name: String?): Int {
        val at = TorrentFiles.choose(torrent.files, index, name)
        val problem = when {
            at == null -> SourceException("This torrent has no video in it. Try another stream.", Fault.NOTHING_PLAYABLE)
            torrent.files[at].size > dir.usableSpace - SPARE_BYTES -> SourceException("There isn't enough free space on your phone for this one. Try a smaller stream.", Fault.NO_SPACE)
            else -> return at
        }
        if (torrent !== open?.torrent && torrent !== ready?.torrent) remove(torrent)
        throw problem
    }

    private fun fetchOnly(torrent: Torrent, pieces: Collection<Int>) =
        torrent.handle.prioritizePieces(Array(torrent.pieceCount) { if (it in pieces) Priority.DEFAULT else Priority.IGNORE })

    /** Stops downloading and uploading, and deletes what was downloaded. */
    suspend fun stop() = withContext(Dispatchers.IO) { turn.withLock { close(null) } }

    /** Holds everything while the phone is on a network it shouldn't use. */
    fun hold(held: Boolean) { session?.let { if (held) it.pause() else it.resume() } }

    /** Lets go of everything but [keep]. */
    private fun close(keep: Torrent?) {
        open?.closed = true
        ready?.closed = true
        listOfNotNull(open?.torrent, ready?.torrent).distinct().forEach { if (it !== keep) remove(it) }
        open = null
        ready = null
        if (keep != null) return
        session?.let {
            // Knowing nobody is no use to anyone, and would take the place of a time when it did.
            if (it.dhtNodes() > 20) runCatching { memory.keepNetwork(it.saveState()) }
            it.pause()
        }
        dir.deleteRecursively()
    }

    private fun remove(torrent: Torrent) {
        if (torrent.handle.isValid) runCatching { memory.met(torrent.hash, torrent.handle.peerInfo().map { it.ip() }) }
        runCatching { session?.remove(torrent.handle) }
        // Its own thread may still be closing the file, which doesn't stop it being deleted.
        torrent.folder.deleteRecursively()
    }

    private fun start(): SessionManager {
        dir.deleteRecursively()
        val pack = SettingsPack()
        // Opening a way in through someone's router isn't the app's to do.
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        // Asks each person for a second's worth at a time instead of three, so a jump isn't stuck behind what was asked before.
        pack.setInteger(settings_pack.int_types.request_queue_time.swigValue(), 1)
        // Having the start of what's next looks like being finished. It would hang up on everyone, and
        // not call them back for a minute, just when the rest is wanted.
        pack.setBoolean(settings_pack.bool_types.close_redundant_connections.swigValue(), false)
        // How often it looks for people to call and things to ask for. Finding someone takes a few of these.
        pack.setInteger(settings_pack.int_types.tick_interval.swigValue(), 200)
        pack.connectionsLimit(120)
        pack.uploadRateLimit(UPLOAD_LIMIT)
        settings(pack)
        // Picks up knowing the network it knew last time, instead of being introduced again.
        val params = memory.network()?.let { runCatching { SessionParams(it).apply { setSettings(pack) } }.getOrNull() } ?: SessionParams(pack)
        // Written to the file before a piece counts as finished. The usual way may not be, and the player would read gaps.
        params.setPosixDiskIO()
        return SessionManager().apply { start(params) }
    }

    // ---------------- The player's side ----------------

    private fun serve(server: ServerSocket) = thread(name = "torrent-server", isDaemon = true) {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (e: IOException) { break }
            thread(name = "torrent-request", isDaemon = true) {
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
        val next = first.getOrNull(1)?.endsWith(NEXT) == true
        val video = if (next) ready else open
        if (first.size < 2 || first[0] !in setOf("GET", "HEAD") || !first[1].startsWith("/$secret/") || video == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val asked = headers.firstOrNull { it.startsWith("range:", true) }?.substringAfter(':')
        val range = ByteRange.of(asked, video.size)
        if (range == null) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */${video.size}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val status = if (asked == null) "200 OK" else "206 Partial Content\r\nContent-Range: bytes ${range.first}-${range.last}/${video.size}"
        out.write("HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\nContent-Length: ${range.last - range.first + 1}\r\nConnection: close\r\n\r\n".toByteArray())
        if (first[0] == "HEAD") return
        send(video, range, socket, quiet = next || first[1].endsWith(QUIET), wants = next)
    }

    /** [quiet] takes what's there as it comes, without a say in what to fetch first. */
    private fun send(video: Open, range: LongRange, socket: Socket, quiet: Boolean, /** Asks for the pieces it comes to, after everything the player wants. */ wants: Boolean = false) {
        val out = socket.getOutputStream()
        val request = if (quiet) -1 else synchronized(video) { ++video.latest }
        if (!quiet) video.handle.clearPieceDeadlines()
        val pieceSize = video.torrent.pieceLength.toLong()
        val last = video.piece(video.size - 1)
        val ahead = (AHEAD_BYTES / pieceSize).toInt().coerceIn(4, 64)
        var asked = video.piece(range.first) - 1
        val buffer = ByteArray(64 * 1024)
        var at = range.first
        var file: RandomAccessFile? = null
        try {
            while (at <= range.last) {
                val piece = video.piece(at)
                if (video.latest == request) while (asked < minOf(piece + ahead, last)) {
                    asked++
                    if (!video.handle.havePiece(asked)) video.handle.setPieceDeadline(asked, (asked - piece) * 200)
                }
                if (wants) while (asked < minOf(piece + ahead, last)) {
                    asked++
                    if (!video.closed && !video.handle.havePiece(asked) && video.handle.piecePriority(asked) == Priority.IGNORE) video.handle.piecePriority(asked, Priority.LOW)
                }
                while (!video.closed && !video.handle.havePiece(piece)) Thread.sleep(40)
                if (video.closed) return
                val source = file ?: RandomAccessFile(video.file, "r").also { file = it }
                // To the end of this piece: the next may not be here yet.
                var left = minOf((piece + 1) * pieceSize - video.offset, range.last + 1) - at
                source.seek(at)
                while (left > 0) {
                    val n = source.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (n < 0) throw IOException("The file is shorter than it should be")
                    out.write(buffer, 0, n)
                    at += n
                    left -= n
                }
            }
        } finally { file?.close() }
    }

    companion object {
        /** Added to the address by a reader that isn't the player. */
        const val QUIET = "/quiet"
        private const val NEXT = "/next"
        private const val FIND_MS = 60_000L
        private const val STEP_MS = 50L
        private const val AHEAD_BYTES = 32L * 1024 * 1024
        private const val MIN_START = 8L * 1024 * 1024
        private const val MAX_START = 48L * 1024 * 1024
        private const val SPARE_BYTES = 300L * 1024 * 1024
        private const val UPLOAD_LIMIT = 1024 * 1024
    }
}
