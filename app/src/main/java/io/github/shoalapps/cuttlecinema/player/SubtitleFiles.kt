package io.github.shoalapps.cuttlecinema.player

import io.github.shoalapps.cuttlecinema.data.Version
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Downloads subtitles, so that the player only has to open a file. */
object SubtitleFiles {
    private const val MOST = 16L * 1024 * 1024
    private const val KEEP = 4
    private val ENDINGS = setOf("srt", "vtt", "ass", "ssa", "sub", "ttml", "sup")

    /** Null if they couldn't be had. [version] is what they're for: its own server may want to know who asks. */
    suspend fun fetch(http: OkHttpClient, url: String, version: Version, dir: File): File? = withContext(Dispatchers.IO) {
        val address = url.toHttpUrlOrNull() ?: return@withContext null
        val request = Request.Builder().url(address).header("User-Agent", "CuttleCinema")
        val home = version.url.toHttpUrlOrNull()
        if (home != null && home.host == address.host && home.port == address.port) version.headers.forEach { (k, v) -> runCatching { request.header(k, v) } }
        try {
            http.newCall(request.build()).execute().use { answer ->
                val body = answer.body
                if (!answer.isSuccessful || body == null || body.contentLength() > MOST) return@withContext null
                dir.mkdirs()
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
                val ending = address.encodedPath.substringAfterLast('.', "").lowercase().takeIf { it in ENDINGS } ?: "srt"
                val file = File(dir, "${System.nanoTime()}.$ending")
                file.outputStream().use { out ->
                    val bytes = ByteArray(32 * 1024)
                    var all = 0L
                    val from = body.byteStream()
                    while (true) {
                        val n = from.read(bytes)
                        if (n < 0) break
                        all += n
                        if (all > MOST) { file.delete(); return@withContext null }
                        out.write(bytes, 0, n)
                    }
                }
                file
            }
        } catch (e: IOException) { null }
    }
}
