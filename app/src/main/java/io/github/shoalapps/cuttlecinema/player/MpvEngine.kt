package io.github.shoalapps.cuttlecinema.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.jdtech.mpv.MPVLib
import io.github.shoalapps.cuttlecinema.skip.Chapters
import java.io.File
import java.security.KeyStore

/**
 * mpv, set up for Android. Everything here belongs to the main thread; mpv reports from its own,
 * and those reports are posted across.
 *
 * mpv was picked over CuttleTube's Media3 player because films come in far more formats than
 * YouTube does. FFmpeg's decoders are built in, so sound and picture formats a phone lacks still
 * play, and there are no codecs to download.
 */
class MpvEngine(private val context: Context, private val events: Events) : MPVLib.EventObserver {
    interface Events {
        /** Something the lock screen and notification show has changed. */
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
    /** The first picture has been drawn. */
    var firstFrame by mutableStateOf(false); private set
    /** mpv has reached the film's own pictures. Before that it draws an empty window. */
    private var drawing = false
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var bufferedMs by mutableLongStateOf(0L); private set
    var speed by mutableFloatStateOf(1f); private set
    /** The picture's width over its height, or 0 until it's known. */
    var aspect by mutableFloatStateOf(0f); private set
    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    /** The parts the file is divided in, if it says. */
    val chapters get() = Chapters.parse(mpv.getPropertyString("chapter-list"))
    /** What's open: its address, and what to send along to get it. */
    var source: Pair<String, Map<String, String>>? = null; private set
    /** The kind of file it is, as mpv names it, such as "mkv" or "mov,mp4,m4a". */
    val format: String? get() = mpv.getPropertyString("file-format")
    var error by mutableStateOf<String?>(null); private set

    private val main = Handler(Looper.getMainLooper())
    private val mpv = checkNotNull(MPVLib.create(context)) { "mpv didn't start" }
    private val audio = context.getSystemService(AudioManager::class.java)
    private val wake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CuttleCinema:playback").apply { setReferenceCounted(false) }

    init {
        val home = File(context.filesDir, "mpv").apply { mkdirs() }
        prepareFont(home)
        option("config", "yes")
        option("config-dir", home.path)
        option("load-scripts", "no")
        option("ytdl", "no")
        // Nothing to draw on yet. A file opened before there is would otherwise lose its picture for good.
        option("vo", "null")
        option("gpu-context", "android")
        option("opengl-es", "yes")
        // The phone's own decoders first, for the battery; FFmpeg's for anything they can't do.
        option("hwdec", "mediacodec,mediacodec-copy")
        option("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        option("ao", "audiotrack,opensles")
        option("force-window", "no")
        option("idle", "yes")
        option("keep-open", "no")
        option("save-position-on-quit", "no")
        option("cache", "yes")
        option("demuxer-max-bytes", "${64 * 1024 * 1024}")
        option("demuxer-max-back-bytes", "${32 * 1024 * 1024}")
        certificates(home)?.let {
            option("tls-ca-file", it.path)
            option("tls-verify", "yes")
        }
        mpv.init()
        mpv.addObserver(this)
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("seeking", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("demuxer-cache-time", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("video-params/aspect", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
    }

    private fun option(name: String, value: String) { mpv.setOptionString(name, value) }

    /** mpv has no fonts of its own, and shows no subtitles without one. */
    private fun prepareFont(home: File) {
        val font = File(home, "subfont.ttf")
        if (font.exists()) return
        listOf("Roboto-Regular.ttf", "NotoSans-Regular.ttf", "DroidSans.ttf").map { File("/system/fonts", it) }
            .firstOrNull { it.canRead() }?.let { runCatching { it.copyTo(font, overwrite = true) } }
    }

    /** The phone's list of trusted certificates, written out for mpv, which can't read Android's. */
    private fun certificates(home: File): File? = runCatching {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val file = File(home, "cacert.pem")
        val trusted = store.aliases().asSequence().filter { it.startsWith("system:") }.sorted().toList()
        // Reading them all takes a moment, so it's only done when the list has changed.
        val stamp = "# ${trusted.size} ${trusted.hashCode()} ${Build.FINGERPRINT.hashCode()}"
        if (file.isFile && file.useLines { it.firstOrNull() } == stamp && File(home, "cacert.done").isFile) return@runCatching file
        File(home, "cacert.done").delete()
        file.bufferedWriter().use { out ->
            out.write("$stamp\n")
            trusted.forEach { alias ->
                out.write("-----BEGIN CERTIFICATE-----\n")
                out.write(Base64.encodeToString(store.getCertificate(alias).encoded, Base64.DEFAULT))
                out.write("-----END CERTIFICATE-----\n")
            }
        }
        File(home, "cacert.done").createNewFile()
        file
    }.getOrNull()

    // ---------------- Playing ----------------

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
        mpv.setPropertyBoolean("pause", true)
        paused = true
        // Enough to start with. It may never be watched.
        mpv.setPropertyString("cache-secs", "20")
        open(url, headers, startMs, wishes)
        prepared = Asked(url, headers, startMs, wishes)
        changed()
    }

    /** With [start] off it only opens, and stays paused. */
    fun play(url: String, headers: Map<String, String>, startMs: Long, wishes: Wishes = Wishes(), start: Boolean = true) {
        val ready = prepared == Asked(url, headers, startMs, wishes) && error == null && (opening || loaded)
        prepared = null
        mpv.setPropertyString("cache-secs", "3600")
        if (!ready) open(url, headers, startMs, wishes)
        if (start) resume() else pause()
    }

    private fun open(url: String, headers: Map<String, String>, startMs: Long, wishes: Wishes) {
        // The player only opens web addresses, whatever an add-on sends.
        require(url.startsWith("https://", true) || url.startsWith("http://", true))
        hold()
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
        mpv.command(arrayOf("change-list", "http-header-fields", "clr", ""))
        val agent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
        mpv.setPropertyString("user-agent", agent ?: "CuttleCinema")
        headers.filterKeys { !it.equals("User-Agent", true) }.forEach { (k, v) ->
            mpv.command(arrayOf("change-list", "http-header-fields", "append", "$k: $v"))
        }
        // Subtitles chosen for the last thing would otherwise carry over to this one.
        mpv.setPropertyString("alang", wishes.sound.joinToString(",", transform = Languages::spellings))
        mpv.setPropertyString("slang", wishes.subtitles.joinToString(",", transform = Languages::spellings))
        // Signs and songs in the sound's own language still show, where a file marks them.
        mpv.setPropertyString("subs-with-matching-audio", if (wishes.mode == 1) "forced" else "yes")
        mpv.setPropertyString("sid", if (wishes.mode == 2) "no" else "auto")
        mpv.setPropertyString("aid", "auto")
        mpv.command(arrayOf("loadfile", url, "replace", "-1", "start=${startMs / 1000.0}"))
    }

    fun resume() {
        if (!takeFocus()) return pause()
        mpv.setPropertyBoolean("pause", false)
        paused = false
        changed()
    }

    fun pause() {
        waitingForFocus = false
        mpv.setPropertyBoolean("pause", true)
        paused = true
        changed()
    }

    fun stop() {
        prepared = null
        mpv.command(arrayOf("stop"))
        leaveFocus()
        opening = false
        loaded = false
        firstFrame = false
        paused = true
        tracks = emptyList()
        error = null
        held = null
        changed()
    }

    /** [exact] lands on the very moment, which takes longer than the nearest whole picture. */
    fun seekTo(ms: Long, exact: Boolean = false) {
        if (!loaded) return
        val to = ms.coerceIn(0, if (durationMs > 0) durationMs else Long.MAX_VALUE)
        positionMs = to
        mpv.command(arrayOf("seek", "${to / 1000.0}", if (exact) "absolute+exact" else "absolute"))
        changed()
    }

    fun changeSpeed(value: Float) = mpv.setPropertyDouble("speed", value.toDouble())
    fun selectAudio(id: Int) = mpv.setPropertyInt("aid", id)
    fun selectSubtitles(id: Int?) { if (id == null) mpv.setPropertyString("sid", "no") else mpv.setPropertyInt("sid", id) }
    fun addSubtitles(url: String, label: String, language: String) = mpv.command(arrayOf("sub-add", url, "select", label, language))

    // ---------------- Sound shared with other apps ----------------

    /** Paused by a call or another app, and to carry on afterwards. */
    private var waitingForFocus = false
    private var hasFocus = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (waitingForFocus) { waitingForFocus = false; resume() }
                AudioManager.AUDIOFOCUS_LOSS -> { pause(); leaveFocus() }
                else -> if (!paused) { pause(); waitingForFocus = true }
            }
        }, main)
        .build()

    /** Headphones came out: don't carry on out loud. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    private fun takeFocus(): Boolean {
        if (hasFocus) return true
        hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasFocus) context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        return hasFocus
    }

    private fun leaveFocus() {
        if (!hasFocus) return
        hasFocus = false
        waitingForFocus = false
        audio.abandonAudioFocusRequest(focus)
        context.unregisterReceiver(unplugged)
    }

    // ---------------- Picture ----------------

    /**
     * The one view the picture is drawn in. A page, full screen and picture-in-picture each have a
     * place for it, and it's moved between them. A view for each would make mpv stop its picture and
     * decoder and start them again, which looks like buffering.
     */
    private val view by lazy {
        TextureView(context).apply { surfaceTextureListener = Listener() }
    }
    /** What mpv draws on. It outlives the view leaving one place for the next. */
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    /** The last picture, to look at until the next one: while moving, and while another stream opens. */
    var held by mutableStateOf<ImageBitmap?>(null); private set
    /** How many times mpv has had to start its picture. For tests. */
    var pictureStarts = 0; private set

    /** Moves the picture into [place]. The new place can appear before the old one has gone, so the latest wins. */
    fun attach(place: FrameLayout) {
        if (view.parent === place) return
        hold()
        (view.parent as? ViewGroup)?.removeView(view)
        // Given back before the view is on screen again. Later, it would listen for pictures on a texture of its own.
        texture?.let { main.removeCallbacks(leave); if (view.surfaceTexture !== it) view.setSurfaceTexture(it) }
        place.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    fun detach(place: FrameLayout) {
        if (view.parent === place) place.removeView(view)
    }

    /** The first picture and sound are out, or would be if it weren't paused. */
    val underWay get() = loaded && drawing

    /** Where the picture has got to, for a test that can't find it. */
    fun describePicture() = "first $firstFrame, drawing $drawing, starts $pictureStarts, held ${held != null}, view ${view.width}x${view.height} available ${view.isAvailable} " +
        "attached ${view.isAttachedToWindow} shown ${view.isShown} kept ${texture === view.surfaceTexture}, mpv ${mpv.getPropertyString("vo")} ${mpv.getPropertyString("android-surface-size")} ${mpv.getPropertyString("hwdec-current")}, " +
        "loaded $loaded paused $paused, " + listOf("pause", "core-idle", "idle-active", "paused-for-cache", "seeking", "time-pos", "aid", "sid", "current-ao", "demuxer-cache-duration").joinToString { "$it=${mpv.getPropertyString(it)}" } + ", " +
        "middle " + (runCatching { view.getBitmap(9, 9)?.getPixel(4, 4)?.toUInt()?.toString(16) }.getOrNull() ?: "none")

    private fun hold() {
        if (!firstFrame || !view.isAvailable || view.width == 0) return
        val scale = minOf(1f, 960f / view.width)
        held = runCatching { view.getBitmap((view.width * scale).toInt(), (view.height * scale).toInt()) }.getOrNull()?.asImageBitmap()
    }

    /** Nowhere to draw for a while, so mpv stops drawing: it would wait forever for someone to look. */
    private val leave = Runnable {
        hide()
        texture?.release()
        texture = null
    }

    private inner class Listener : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(fresh: SurfaceTexture, width: Int, height: Int) {
            main.removeCallbacks(leave)
            val kept = texture
            if (kept == null) {
                texture = fresh
                show(fresh, width, height)
            } else {
                if (kept !== fresh) view.setSurfaceTexture(kept)
                resize(width, height)
            }
        }
        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = resize(width, height)
        override fun onSurfaceTextureDestroyed(old: SurfaceTexture): Boolean {
            // Not ours to keep if it's the short-lived one a view makes before it's given the kept one.
            if (old !== texture) return true
            main.removeCallbacks(leave)
            main.postDelayed(leave, MOVE_MS)
            return false
        }
        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            if (!drawing) return
            if (!firstFrame) firstFrame = true
            if (held != null) held = null
        }
    }

    private fun show(texture: SurfaceTexture, width: Int, height: Int) {
        hide()
        val fresh = Surface(texture)
        surface = fresh
        pictureStarts++
        mpv.attachSurface(fresh)
        resize(width, height)
        mpv.setPropertyString("force-window", "yes")
        mpv.setPropertyString("vo", "gpu")
    }

    /** Cuts the edges off the picture until there are no black bars: 0 shows all of it, 1 fills the screen. */
    fun fill(amount: Float) = mpv.setPropertyString("panscan", "${amount.coerceIn(0f, 1f)}")

    private fun resize(width: Int, height: Int) = mpv.setPropertyString("android-surface-size", "${width}x$height")

    private fun hide() {
        val old = surface ?: return
        surface = null
        mpv.setPropertyString("vo", "null")
        mpv.setPropertyString("force-window", "no")
        mpv.detachSurface()
        old.release()
    }

    // ---------------- Reports from mpv, on its own thread ----------------

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> main.post {
                opening = false
                loaded = true
                changed()
            }
            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> main.post { drawing = loaded }
        }
    }

    override fun eventEndFile(reason: Int, error: Int) {
        // Any other reason means something else was asked for.
        val ended = reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF
        if (!ended && reason != MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) return
        main.post {
            opening = false
            loaded = false
            firstFrame = false
            paused = true
            leaveFocus()
            if (!ended) this.error = when (error) {
                MPVLib.MpvError.MPV_ERROR_UNKNOWN_FORMAT, MPVLib.MpvError.MPV_ERROR_NOTHING_TO_PLAY -> "This stream isn't a video. Try another one."
                MPVLib.MpvError.MPV_ERROR_AO_INIT_FAILED, MPVLib.MpvError.MPV_ERROR_VO_INIT_FAILED -> "The player couldn't start on this phone."
                else -> "This stream didn't open. It may be offline or have expired."
            }
            changed()
            if (ended) events.onEnded() else events.onFailed(error)
        }
    }

    override fun eventProperty(property: String) {
        if (property != "track-list") return
        val list = Tracks.parse(mpv.getPropertyString("track-list"))
        main.post { tracks = list }
    }

    override fun eventProperty(property: String, value: Boolean) {
        main.post {
            when (property) {
                "pause" -> paused = value || !(loaded || opening)
                "paused-for-cache" -> stalled = value
                "seeking" -> seeking = value
            }
            changed()
        }
    }

    override fun eventProperty(property: String, value: Long) {
        main.post {
            when (property) {
                // While a file opens, this is still the last one's.
                "time-pos" -> if (loaded) positionMs = value * 1000
                "demuxer-cache-time" -> bufferedMs = value * 1000
            }
        }
    }

    override fun eventProperty(property: String, value: Double) {
        main.post {
            when (property) {
                "duration" -> durationMs = (value * 1000).toLong()
                "speed" -> speed = value.toFloat()
                "video-params/aspect" -> aspect = value.toFloat()
            }
            changed()
        }
    }

    private fun changed() {
        // Keeps the processor going with the screen off, and only then.
        if (isPlaying || opening) wake.acquire(WAKE_LIMIT_MS) else if (wake.isHeld) wake.release()
        events.onChanged()
    }

    private companion object {
        /** Long enough for the picture to reach its next place. */
        const val MOVE_MS = 700L
        const val WAKE_LIMIT_MS = 6 * 60 * 60 * 1000L
    }
}
