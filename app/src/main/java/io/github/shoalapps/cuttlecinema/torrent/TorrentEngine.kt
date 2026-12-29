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
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack

/**
 * Downloads one torrent at a time, in the order it's watched, and hands it to the player through an
 * address only this phone can reach. What it downloads goes in [dir] and is deleted when it stops,
 * and it uploads to other people for no longer than that.
 */
class TorrentEngine(private val dir: File, private val settings: (SettingsPack) -> Unit = {}) {
    /** How it's going, for the player to show while waiting. */
    data class Progress(val people: Int, val bytesPerSecond: Long)

    private class Open(val handle: TorrentHandle, val info: TorrentInfo, val index: Int, val file: File) {
        @Volatile var closed = false
        /** Which request the player made last. Only that one decides what to fetch first. */
        @Volatile var latest = 0
        val size = info.files().fileSize(index)
        val offset = info.files().fileOffset(index)
        fun piece(at: Long) = ((offset + at) / info.pieceLength()).toInt()
    }

    private val turn = Mutex()
    private var session: SessionManager? = null
    @Volatile private var handle: TorrentHandle? = null
    @Volatile private var open: Open? = null
    private var server: ServerSocket? = null
    /** Part of the address, so other apps on the phone can't guess it. */
    private val secret = UUID.randomUUID().toString()

    val progress: Progress? get() = handle?.takeIf { it.isValid }?.status()?.let { Progress(it.numPeers(), it.downloadPayloadRate().toLong()) }

    /** Finds [magnet]'s video and gives the address to play it from. [name] and [index] say which file, when it has several. */
    suspend fun open(magnet: String, index: Int? = null, name: String? = null): String = withContext(Dispatchers.IO) {
        turn.withLock {
            close()
            val session = session ?: start().also { session = it }
            session.resume()
            val hash = runCatching { AddTorrentParams.parseMagnetUri(magnet).infoHashes.best }.getOrNull() ?: throw SourceException("This torrent's link is broken. Try another stream.", Fault.BAD_LINK)
            dir.mkdirs()
            session.download(magnet, dir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            var waited = 0
            var ready = false
            try {
                while (waited < FIND_MS) {
                    val found = handle ?: session.find(hash)?.takeIf { it.isValid }?.also { handle = it }
                    if (found?.status()?.hasMetadata() == true) { ready = true; break }
                    delay(STEP_MS)
                    waited += STEP_MS.toInt()
                }
                if (!ready) throw SourceException("Nobody is sharing this torrent right now. Try another stream.", Fault.NO_PEOPLE)
                val handle = checkNotNull(handle)
                val info = handle.torrentFile()
                val files = info.files()
                val list = (0 until files.numFiles()).map { TorrentFiles.Entry(it, files.filePath(it), files.fileSize(it)) }
                val at = TorrentFiles.choose(list, index, name) ?: throw SourceException("This torrent has no video in it. Try another stream.", Fault.NOTHING_PLAYABLE)
                handle.prioritizeFiles(Array(files.numFiles()) { if (it == at) Priority.DEFAULT else Priority.IGNORE })
                if (files.fileSize(at) > dir.usableSpace - SPARE_BYTES) throw SourceException("There isn't enough free space on your phone for this one. Try a smaller stream.", Fault.NO_SPACE)
                open = Open(handle, info, at, File(dir, files.filePath(at)))
            } catch (e: Throwable) {
                close()
                throw e
            }
            val server = server ?: ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { server = it; serve(it) }
            "http://127.0.0.1:${server.localPort}/$secret/${UUID.randomUUID()}"
        }
    }

    /** Stops downloading and uploading, and deletes what was downloaded. */
    suspend fun stop() = withContext(Dispatchers.IO) { turn.withLock { close() } }

    /** Holds everything while the phone is on a network it shouldn't use. */
    fun hold(held: Boolean) { session?.let { if (held) it.pause() else it.resume() } }

    private fun close() {
        open?.closed = true
        open = null
        handle?.let { h -> runCatching { session?.remove(h) } }
        handle = null
        session?.pause()
        // Its own thread may still be closing the file, which doesn't stop it being deleted.
        dir.deleteRecursively()
    }

    private fun start(): SessionManager {
        dir.deleteRecursively()
        val pack = SettingsPack()
        // Opening a way in through someone's router isn't the app's to do.
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        pack.connectionsLimit(120)
        pack.uploadRateLimit(UPLOAD_LIMIT)
        settings(pack)
        val params = SessionParams(pack)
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
        val video = open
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
        send(video, range, socket)
    }

    private fun send(video: Open, range: LongRange, socket: Socket) {
        val out = socket.getOutputStream()
        val request = synchronized(video) { ++video.latest }
        video.handle.clearPieceDeadlines()
        val pieceSize = video.info.pieceLength().toLong()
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

    private companion object {
        const val FIND_MS = 60_000
        const val STEP_MS = 200L
        const val AHEAD_BYTES = 32L * 1024 * 1024
        const val SPARE_BYTES = 300L * 1024 * 1024
        const val UPLOAD_LIMIT = 1024 * 1024
    }
}
