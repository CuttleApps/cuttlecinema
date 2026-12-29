package io.github.shoalapps.cuttlecinema.data

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Lists and pages as they were last time, to show while the new ones load. They're asked for again
 * every time, so nothing stays out of date. [dir] is only on this phone, can be deleted at any time,
 * and holds no streams: those stop working and can hold keys.
 */
class Kept(private val dir: File) {
    @Serializable private data class Page(val title: Title, val episodes: List<Episode>)

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun titles(key: String): List<Title>? = read("list|$key") { json.decodeFromString<List<Title>>(it) }
    suspend fun keep(key: String, titles: List<Title>) = write("list|$key", json.encodeToString(titles))

    suspend fun page(key: String): TitlePage? = read("page|$key") { json.decodeFromString<Page>(it) }?.let { TitlePage(it.title, it.episodes) }
    suspend fun keep(key: String, page: TitlePage) = write("page|$key", json.encodeToString(Page(page.title, page.episodes)))

    suspend fun clear() { withContext(Dispatchers.IO) { dir.deleteRecursively() } }

    // Written by an older version of the app, or cut short: the same as not having it.
    private suspend fun <T> read(key: String, parse: (String) -> T): T? = withContext(Dispatchers.IO) {
        runCatching { file(key).takeIf { it.isFile }?.readText()?.let(parse) }.getOrNull()
    }

    private suspend fun write(key: String, text: String) { withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val part = File.createTempFile("new", null, dir)
            part.writeText(text)
            if (!part.replaces(file(key))) part.delete()
            val all = dir.listFiles().orEmpty()
            if (all.size > KEEP) all.sortedBy { it.lastModified() }.take(all.size - KEEP * 3 / 4).forEach { it.delete() }
        }
    } }

    /** What it's asked by can hold the user's keys, so that isn't the name. */
    private fun file(key: String) = File(dir, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    private companion object { const val KEEP = 400 }
}
