package io.github.shoalapps.cuttlecinema

import android.content.Context
import io.github.shoalapps.cuttlecinema.player.MpvEngine
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.Signature
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import org.jetbrains.skia.EncodedImageFormat
import org.libtorrent4j.LibTorrent

/**
 * `--check film.mkv folder` plays a film without a window or sound, and says how it went in the
 * folder. Every package is tried this way before it's released: most of what can be missing from
 * one is only noticed when something plays.
 */
internal object SelfCheck {
    fun run(film: File, into: File) {
        into.mkdirs()
        val report = StringBuilder()
        val fine = runCatching { check(film, into) { report.append(it).append('\n') } }.onFailure { report.append(it.stackTraceToString()) }.isSuccess
        File(into, "report.txt").writeText("$report${if (fine) "FINE" else "FAILED"}\n")
        Runtime.getRuntime().halt(if (fine) 0 else 1)
    }

    private fun check(film: File, into: File, say: (String) -> Unit) {
        say("CuttleCinema $Version on ${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
        Signature.getInstance("SHA256withECDSA")
        Libtorrent.unpack(File(into, "libtorrent"))
        say("libtorrent ${LibTorrent.version()}")
        System.setProperty("cinema.sound", "null")
        var ended = false
        var failed: Int? = null
        lateinit var engine: MpvEngine
        fun <T> there(what: () -> T): T { var it: Result<T>? = null; SwingUtilities.invokeAndWait { it = runCatching(what) }; return it!!.getOrThrow() }
        there {
            engine = MpvEngine(Context(File(into, "kept"), File(into, "cache")), object : MpvEngine.Events {
                override fun onChanged() {}
                override fun onEnded() { ended = true }
                override fun onFailed(code: Int) { failed = code }
            })
            engine.resize(1280, 720)
            engine.play(serve(film), emptyMap(), 0)
        }
        val until = System.nanoTime() + 60_000_000_000
        while (System.nanoTime() < until && failed == null && !there { engine.firstFrame && engine.positionMs > 1_500 }) Thread.sleep(100)
        say(there { "${engine.positionMs} of ${engine.durationMs} ms, ${engine.tracks.size} tracks, ${engine.describe()}" })
        check(failed == null) { "mpv gave up: $failed" }
        there {
            check(engine.positionMs > 1_500) { "it didn't play" }
            val frame = checkNotNull(engine.frame) { "nothing was drawn" }
            File(into, "picture.png").writeBytes(checkNotNull(frame.encodeToData(EncodedImageFormat.PNG)).bytes)
            engine.close()
        }
        say("ended: $ended")
    }

    /** The player only takes web addresses, as sources only give those. */
    private fun serve(film: File): String {
        val door = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (true) door.accept().let { visitor ->
                thread(isDaemon = true) {
                    runCatching {
                        visitor.use {
                            val asked = it.getInputStream().bufferedReader()
                            while (!asked.readLine().isNullOrEmpty()) Unit
                            it.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: ${film.length()}\r\nConnection: close\r\n\r\n".toByteArray()); film.inputStream().use { from -> from.copyTo(this) } }
                        }
                    }
                }
            }
        }
        return "http://127.0.0.1:${door.localPort}/film.mkv"
    }
}
