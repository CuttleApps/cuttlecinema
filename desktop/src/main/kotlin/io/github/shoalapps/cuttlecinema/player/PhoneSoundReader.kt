package io.github.shoalapps.cuttlecinema.player

import android.content.Context
import io.github.shoalapps.cuttlecinema.skip.Chapters
import io.github.shoalapps.cuttlecinema.skip.FileFacts
import io.github.shoalapps.cuttlecinema.skip.SoundPrints
import io.github.shoalapps.cuttlecinema.skip.SoundReader
import io.github.shoalapps.cuttlecinema.skip.SoundSource
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A second, silent mpv that writes the sound to a file as fast as it can, small and without the picture.
 * It has the name of the phone's own because PlayerModel, which both share, asks for it by that name.
 */
class PhoneSoundReader(private val context: Context) : SoundReader {
    private class Watcher : Mpv.Watcher {
        /** Null while it's going, then whether it got to the end. */
        @Volatile var ended: Boolean? = null
        @Volatile var loaded = false
        override fun loaded() { loaded = true }
        override fun ended(reason: Int, error: Int) { ended = reason == LibMpv.END_EOF }
    }

    private fun file() = File(context.cacheDir.apply { mkdirs() }, "sound-${UUID.randomUUID()}.pcm")

    override suspend fun look(from: SoundSource): FileFacts? = working { file, watcher, keep ->
        val mpv = keep(start(from, 0, 1, file, watcher, paused = true))
        withTimeoutOrNull(LOOK_MS) { while (!watcher.loaded && watcher.ended == null) delay(30) }
        val length = mpv.takeIf { watcher.loaded }?.get("duration")?.toDoubleOrNull() ?: return@working null
        FileFacts((length * 1000).toLong(), Chapters.parse(mpv.get("chapter-list")))
    }

    override suspend fun read(from: SoundSource, startMs: Long, endMs: Long, hold: () -> Boolean, take: suspend (ShortArray, Int) -> Unit): Boolean = working { file, watcher, keep ->
        val mpv = keep(start(from, startMs, endMs, file, watcher))
        val bytes = ByteArray(64 * 1024)
        val samples = ShortArray(bytes.size / 2)
        var left = 0
        var held = false
        FileInputStream(file.apply { createNewFile() }).use { input ->
            suspend fun drain() {
                while (true) {
                    val n = input.read(bytes, left, bytes.size - left)
                    if (n <= 0) return
                    val have = left + n
                    for (i in 0 until have / 2) samples[i] = ((bytes[i * 2 + 1].toInt() shl 8) or (bytes[i * 2].toInt() and 0xff)).toShort()
                    left = have % 2
                    if (left == 1) bytes[0] = bytes[have - 1]
                    take(samples, have / 2)
                }
            }
            while (watcher.ended == null) {
                delay(60)
                val now = hold()
                if (now != held) { held = now; mpv.set("pause", if (now) "yes" else "no") }
                drain()
            }
            // It keeps a little back until it's closed.
            mpv.close()
            drain()
        }
        watcher.ended == true
    } ?: false

    /** Null when it goes wrong. The film plays without this, so it's never worth more than doing without. */
    private suspend fun <T> working(work: suspend (File, Watcher, (Mpv) -> Mpv) -> T?): T? = withContext(Dispatchers.IO) {
        val file = file()
        var mpv: Mpv? = null
        try {
            work(file, Watcher()) { it.also { mpv = it } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } finally {
            withContext(NonCancellable) {
                runCatching { mpv?.close() }
                file.delete()
            }
        }
    }

    private fun start(from: SoundSource, startMs: Long, endMs: Long, file: File, watcher: Watcher, paused: Boolean = false): Mpv {
        val mpv = Mpv(watcher)
        listOfNotNull(
            "config" to "no", "load-scripts" to "no", "ytdl" to "no", "terminal" to "no", "vo" to "null", "vid" to "no", "sid" to "no",
            "ao" to "pcm", "ao-pcm-file" to file.path, "ao-pcm-waveheader" to "no",
            "audio-samplerate" to "${SoundPrints.RATE}", "audio-channels" to "mono", "audio-format" to "s16", "gapless-audio" to "no",
            "idle" to "yes", "keep-open" to "no", "cache" to "yes", "demuxer-max-bytes" to "${8 * 1024 * 1024}", "demuxer-max-back-bytes" to "0",
            ("pause" to "yes").takeIf { paused },
        ).forEach { (name, value) -> mpv.option(name, value) }
        MpvEngine.certificates(File(context.filesDir, "mpv").apply { mkdirs() })?.let { mpv.option("tls-ca-file", it.path); mpv.option("tls-verify", "yes") }
        mpv.start()
        mpv.send(from.headers)
        mpv.open(from.url, listOfNotNull("start=${startMs / 1000.0}", "end=${endMs / 1000.0}", from.track?.let { "aid=$it" }).joinToString(","))
        return mpv
    }

    private companion object { const val LOOK_MS = 30_000L }
}
