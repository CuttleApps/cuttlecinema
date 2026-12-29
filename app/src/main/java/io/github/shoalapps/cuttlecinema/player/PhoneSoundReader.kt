package io.github.shoalapps.cuttlecinema.player

import android.content.Context
import android.os.Process
import dev.jdtech.mpv.MPVLib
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

/** A second, silent mpv that writes the sound to a file as fast as it can, small and without the picture. */
class PhoneSoundReader(private val context: Context) : SoundReader {
    private class Watcher : MPVLib.EventObserver {
        /** Null while it's going, then whether it got to the end. */
        @Volatile var ended: Boolean? = null
        @Volatile var loaded = false
        override fun event(eventId: Int) { if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) loaded = true }
        override fun eventEndFile(reason: Int, error: Int) { ended = reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF }
    }

    override suspend fun look(from: SoundSource): FileFacts? = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "sound-${UUID.randomUUID()}.pcm")
        val watcher = Watcher()
        var mpv: MPVLib? = null
        try {
            mpv = start(from, 0, 1, file, watcher, paused = true)
            withTimeoutOrNull(LOOK_MS) { while (!watcher.loaded && watcher.ended == null) delay(30) }
            val length = mpv.takeIf { watcher.loaded }?.getPropertyString("duration")?.toDoubleOrNull() ?: return@withContext null
            FileFacts((length * 1000).toLong(), Chapters.parse(mpv.getPropertyString("chapter-list")))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } finally {
            withContext(NonCancellable) {
                runCatching { mpv?.destroy() }
                file.delete()
            }
        }
    }

    override suspend fun read(from: SoundSource, startMs: Long, endMs: Long, hold: () -> Boolean, take: suspend (ShortArray, Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "sound-${UUID.randomUUID()}.pcm")
        val watcher = Watcher()
        var mpv: MPVLib? = null
        try {
            mpv = start(from, startMs, endMs, file, watcher)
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
                    if (now != held) { held = now; mpv?.setPropertyBoolean("pause", now) }
                    drain()
                }
                // It keeps a little back until it's closed.
                mpv?.destroy()
                mpv = null
                drain()
            }
            watcher.ended == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The film plays without this, so it's never worth more than doing without.
            false
        } finally {
            withContext(NonCancellable) {
                runCatching { mpv?.destroy() }
                file.delete()
            }
        }
    }

    private fun start(from: SoundSource, startMs: Long, endMs: Long, file: File, watcher: Watcher, paused: Boolean = false): MPVLib {
        val before = Process.getThreadPriority(Process.myTid())
        // Its threads take this over, and the picture comes first.
        runCatching { Process.setThreadPriority(5) }
        try {
            val mpv = checkNotNull(MPVLib.create(context))
            try {
                fun option(name: String, value: String) { mpv.setOptionString(name, value) }
                option("config", "no")
                option("load-scripts", "no")
                option("ytdl", "no")
                option("vo", "null")
                option("vid", "no")
                option("sid", "no")
                option("ao", "pcm")
                option("ao-pcm-file", file.path)
                option("ao-pcm-waveheader", "no")
                option("audio-samplerate", "${SoundPrints.RATE}")
                option("audio-channels", "mono")
                option("audio-format", "s16")
                option("gapless-audio", "no")
                option("idle", "yes")
                option("keep-open", "no")
                option("cache", "yes")
                option("demuxer-max-bytes", "${8 * 1024 * 1024}")
                option("demuxer-max-back-bytes", "0")
                // Written out by the player when it started.
                File(context.filesDir, "mpv/cacert.pem").takeIf { it.isFile }?.let { option("tls-ca-file", it.path); option("tls-verify", "yes") }
                if (paused) option("pause", "yes")
                mpv.init()
                mpv.addObserver(watcher)
                mpv.setPropertyString("user-agent", from.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "CuttleCinema")
                from.headers.filterKeys { !it.equals("User-Agent", true) }.forEach { (k, v) -> mpv.command(arrayOf("change-list", "http-header-fields", "append", "$k: $v")) }
                val options = listOfNotNull("start=${startMs / 1000.0}", "end=${endMs / 1000.0}", from.track?.let { "aid=$it" })
                mpv.command(arrayOf("loadfile", from.url, "replace", "-1", options.joinToString(",")))
                return mpv
            } catch (e: Throwable) {
                runCatching { mpv.destroy() }
                throw e
            }
        } finally { runCatching { Process.setThreadPriority(before) } }
    }

    private companion object { const val LOOK_MS = 30_000L }
}
