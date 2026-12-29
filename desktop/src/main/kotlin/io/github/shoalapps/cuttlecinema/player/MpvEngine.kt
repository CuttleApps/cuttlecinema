package io.github.shoalapps.cuttlecinema.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.skip.Chapters
import java.io.File
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.swing.SwingUtilities
import kotlin.math.abs
import org.jetbrains.skia.Image

/**
 * mpv, set up for computers, with the same face as the phone's so that PlayerModel can't tell them apart.
 * Everything here belongs to the window's thread; mpv reports from its own, and those reports are posted across.
 */
class MpvEngine(context: Context, private val events: Events) {
    interface Events {
        fun onChanged()
        fun onEnded()
        /** [code] is mpv's own number for what went wrong. */
        fun onFailed(code: Int)
    }

    var paused by mutableStateOf(true); private set
    /** A file is open, so there is something to pause and seek. */
    var loaded by mutableStateOf(false); private set
    var opening by mutableStateOf(false); private set
    private var stalled by mutableStateOf(false)
    private var seeking by mutableStateOf(false)
    val buffering get() = opening || (loaded && (stalled || seeking))
    val isPlaying get() = loaded && !paused
    var firstFrame by mutableStateOf(false); private set
    /** mpv has reached the film's own pictures. Before that it draws an empty window. */
    @Volatile private var drawing = false
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var bufferedMs by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    /** The picture's width over its height, or 0 until it's known. */
    var aspect by mutableFloatStateOf(0f); private set
    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    val chapters get() = Chapters.parse(mpv.get("chapter-list"))
    var source: Pair<String, Map<String, String>>? = null; private set
    val format: String? get() = mpv.get("file-format")
    var error by mutableStateOf<String?>(null); private set

    /** The picture to show now. */
    var frame by mutableStateOf<Image?>(null); private set
    /** The last picture of what was on before, while the next is on its way. */
    val held get() = frame.takeIf { !firstFrame }

    /** From 0 to 100. */
    var volume by mutableFloatStateOf(AppGraph.window.state.volume); private set
    var muted by mutableStateOf(false); private set

    private val home = File(context.filesDir, "mpv").apply { mkdirs() }
    private val reports = Reports()
    private val mpv = Mpv(reports)
    private val picture: Picture
    val drawnBy get() = picture.by

    init {
        mpv.option("config", "no")
        mpv.option("load-scripts", "no")
        mpv.option("ytdl", "no")
        mpv.option("vo", "libmpv")
        // The graphics card decodes, and the picture comes back to be drawn with the rest of the window.
        mpv.option("hwdec", "auto-copy")
        mpv.option("idle", "yes")
        mpv.option("force-window", "no")
        mpv.option("keep-open", "no")
        mpv.option("input-default-bindings", "no")
        mpv.option("input-media-keys", "no")
        mpv.option("osc", "no")
        mpv.option("osd-level", "0")
        mpv.option("terminal", "no")
        mpv.option("save-position-on-quit", "no")
        mpv.option("audio-client-name", "CuttleCinema")
        System.getProperty("cinema.sound")?.let { mpv.option("ao", it) }
        // For finding out what is wrong: any of mpv's own options, such as "log-file=mpv.log;hwdec=no".
        System.getProperty("cinema.mpv")?.split(";")?.forEach { mpv.option(it.substringBefore("="), it.substringAfter("=")) }
        mpv.option("volume", "$volume")
        mpv.option("cache", "yes")
        mpv.option("demuxer-max-bytes", "${256 * 1024 * 1024}")
        mpv.option("demuxer-max-back-bytes", "${64 * 1024 * 1024}")
        certificates(home)?.let {
            mpv.option("tls-ca-file", it.path)
            mpv.option("tls-verify", "yes")
        }
        mpv.start(
            "pause" to LibMpv.FORMAT_FLAG, "paused-for-cache" to LibMpv.FORMAT_FLAG, "seeking" to LibMpv.FORMAT_FLAG,
            "time-pos" to LibMpv.FORMAT_DOUBLE, "duration" to LibMpv.FORMAT_DOUBLE, "demuxer-cache-time" to LibMpv.FORMAT_DOUBLE,
            "video-params/aspect" to LibMpv.FORMAT_DOUBLE, "speed" to LibMpv.FORMAT_DOUBLE, "track-list" to LibMpv.FORMAT_NONE,
        )
        picture = Picture(mpv, ::take)
        picture.awaitReady()
    }

    /** What to start with, where the file has it. */
    data class Wishes(
        /** Languages in the order they're wanted, as two-letter codes. None leaves it to the file. */
        val sound: List<String> = emptyList(), val subtitles: List<String> = emptyList(),
        val mode: Int = 0,
        /** A source's subtitles rather than the file's own. */
        val fromSource: Boolean = false,
    )

    private data class Asked(val url: String, val headers: Map<String, String>, val startMs: Long, val wishes: Wishes)
    /** What was opened ahead of time and hasn't been played. */
    private var prepared: Asked? = null

    /** Opens something and stops at its first picture, without a sound, so that playing it takes no time. */
    fun prepare(url: String, headers: Map<String, String>, startMs: Long, wishes: Wishes) {
        mpv.set("pause", "yes")
        paused = true
        mpv.set("cache-secs", "20")
        open(url, headers, startMs, wishes)
        prepared = Asked(url, headers, startMs, wishes)
        events.onChanged()
    }

    /** With [start] off it only opens, and stays paused. */
    fun play(url: String, headers: Map<String, String>, startMs: Long, wishes: Wishes = Wishes(), start: Boolean = true) {
        val ready = prepared == Asked(url, headers, startMs, wishes) && error == null && (opening || loaded)
        prepared = null
        mpv.set("cache-secs", "3600")
        if (!ready) open(url, headers, startMs, wishes)
        if (start) resume() else pause()
    }

    private fun open(url: String, headers: Map<String, String>, startMs: Long, wishes: Wishes) {
        // The player only opens web addresses, whatever an add-on sends.
        require(url.startsWith("https://", true) || url.startsWith("http://", true))
        error = null
        opening = true
        loaded = false
        firstFrame = false
        drawing = false
        stalled = false
        seeking = false
        tracks = emptyList()
        source = url to headers
        positionMs = startMs
        durationMs = 0
        bufferedMs = 0
        reports.visit++
        mpv.send(headers)
        // Subtitles chosen for the last thing would otherwise carry over to this one.
        mpv.set("alang", wishes.sound.joinToString(",", transform = Languages::spellings))
        mpv.set("slang", wishes.subtitles.joinToString(",", transform = Languages::spellings))
        // Signs and songs in the sound's own language still show, where a file marks them.
        mpv.set("subs-with-matching-audio", if (wishes.mode == 1) "forced" else "yes")
        mpv.set("sid", if (wishes.mode == 2) "no" else "auto")
        mpv.set("aid", "auto")
        mpv.open(url, "start=${startMs / 1000.0}")
    }

    fun resume() { mpv.set("pause", "no"); paused = false; events.onChanged() }
    fun pause() { mpv.set("pause", "yes"); paused = true; events.onChanged() }

    fun stop() {
        prepared = null
        reports.visit++
        mpv.command("stop")
        opening = false
        loaded = false
        firstFrame = false
        drawing = false
        paused = true
        tracks = emptyList()
        error = null
        frame = null
        events.onChanged()
    }

    /** [exact] lands on the very moment, which takes longer than the nearest whole picture. */
    fun seekTo(ms: Long, exact: Boolean = false) {
        if (!loaded) return
        val to = ms.coerceIn(0, if (durationMs > 0) durationMs else Long.MAX_VALUE)
        positionMs = to
        mpv.command("seek", "${to / 1000.0}", if (exact) "absolute+exact" else "absolute")
        events.onChanged()
    }

    fun changeSpeed(value: Float) = mpv.set("speed", "$value")
    fun selectAudio(id: Int) = mpv.set("aid", "$id")
    fun selectSubtitles(id: Int?) = mpv.set("sid", id?.toString() ?: "no")
    fun addSubtitles(url: String, label: String, language: String) = mpv.command("sub-add", url, "select", label, language)
    /** Cuts the edges off the picture until there are no black bars: 0 shows all of it, 1 fills the window. */
    fun fill(amount: Float) = mpv.set("panscan", "${amount.coerceIn(0f, 1f)}")
    /** By this much of the picture's height. */
    fun raiseSubtitles(by: Float) = mpv.set("sub-pos", "${(100 - by.coerceIn(0f, 0.5f) * 100).toInt()}")
    fun changeVolume(to: Float) { volume = to.coerceIn(0f, 100f); mpv.set("volume", "$volume"); mute(false) }
    fun mute(on: Boolean) { muted = on; mpv.set("mute", if (on) "yes" else "no") }

    /** The first picture and sound are out, or would be if it weren't paused. */
    val underWay get() = loaded && drawing

    /** How large the picture is on screen. Nothing is drawn while that's nothing. */
    fun resize(width: Int, height: Int) = picture.resize(width, height)

    /** For the error log of a test. */
    fun describe() = "by $drawnBy, first $firstFrame, " + listOf("vo", "ao", "hwdec-current", "pause", "core-idle", "idle-active", "seeking", "time-pos", "aid", "sid", "video-codec", "frame-drop-count").joinToString { "$it=${mpv.get(it)}" }

    fun close() { picture.close(); mpv.close() }

    /** On the picture's own thread. */
    private fun take(image: Image) {
        // Before the film's first picture mpv draws an empty one, and the last film's may still be on its way.
        val visit = reports.visit
        if (!drawing) return image.close()
        if (waiting.getAndSet(image)?.also { it.close() } != null) return
        SwingUtilities.invokeLater {
            val next = waiting.getAndSet(null) ?: return@invokeLater
            if (visit != reports.visit || !drawing) return@invokeLater next.close()
            val last = frame
            frame = next
            last?.close()
            if (loaded) firstFrame = true
        }
    }
    /** Pictures come faster than the window can take them now and then, and only the newest counts. */
    private val waiting = AtomicReference<Image?>()

    /** What mpv says, on its own thread. */
    private inner class Reports : Mpv.Watcher {
        /** Goes up with everything that's opened or stopped, so what's said about the last one is ignored. */
        @Volatile var visit = 0

        private fun main(what: () -> Unit) = SwingUtilities.invokeLater(what)

        override fun loaded() = main { if (!opening) return@main; opening = false; loaded = true; events.onChanged() }
        override fun drawing() = main { drawing = loaded; if (loaded) picture.again() }

        override fun ended(reason: Int, error: Int) {
            // Any other reason means something else was asked for.
            val ended = reason == LibMpv.END_EOF
            if (!ended && reason != LibMpv.END_ERROR) return
            val now = visit
            main {
                if (now != visit) return@main
                opening = false
                loaded = false
                firstFrame = false
                paused = true
                if (!ended) this@MpvEngine.error = when (error) {
                    -16, -17 -> "This stream isn't a video. Try another one."
                    -14, -15 -> "The player couldn't start on this computer."
                    else -> "This stream didn't open. It may be offline or have expired."
                }
                events.onChanged()
                if (ended) events.onEnded() else events.onFailed(error)
            }
        }

        override fun changed(property: String, value: Double?) {
            if (property == "track-list") {
                val list = Tracks.parse(mpv.get("track-list"))
                return main { tracks = list }
            }
            main {
                when (property) {
                    "pause" -> { val now = value == 1.0 || !(loaded || opening); if (now != paused) { paused = now; events.onChanged() } }
                    "paused-for-cache" -> stalled = value == 1.0
                    "seeking" -> seeking = value == 1.0
                    // While a file opens, this is still the last one's. It's said for every picture, which is more than anyone can see.
                    "time-pos" -> if (loaded && value != null) (value * 1000).toLong().let { if (abs(it - positionMs) >= 200) positionMs = it }
                    "demuxer-cache-time" -> bufferedMs = ((value ?: 0.0) * 1000).toLong()
                    "duration" -> durationMs = ((value ?: 0.0) * 1000).toLong()
                    "speed" -> speed = value?.toFloat() ?: 1f
                    "video-params/aspect" -> aspect = value?.toFloat() ?: 0f
                }
            }
        }
    }

    internal companion object {
        /** The certificates Java trusts, written out for mpv, which may not find the computer's. */
        fun certificates(home: File): File? = runCatching {
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
            val all = trust.trustManagers.filterIsInstance<X509TrustManager>().flatMap { it.acceptedIssuers.toList() }
            check(all.isNotEmpty())
            val text = buildString {
                all.forEach { append("-----BEGIN CERTIFICATE-----\n").append(Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(it.encoded)).append("\n-----END CERTIFICATE-----\n") }
            }
            File(home, "certificates.pem").also { if (!it.isFile || it.length() != text.length.toLong()) it.writeText(text) }
        }.getOrNull()
    }
}

/** What a source wants sent along with what it's asked for. */
internal fun Mpv.send(headers: Map<String, String>) {
    set("user-agent", headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "CuttleCinema")
    command("change-list", "http-header-fields", "clr", "")
    headers.filterKeys { !it.equals("User-Agent", true) }.forEach { (k, v) -> command("change-list", "http-header-fields", "append", "$k: $v") }
}
