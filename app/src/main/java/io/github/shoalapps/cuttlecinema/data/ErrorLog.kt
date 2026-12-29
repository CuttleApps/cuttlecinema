package io.github.shoalapps.cuttlecinema.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What was being done when something went wrong. */
enum class Step(val words: String) {
    ADDING("reading the add-on itself"),
    SIGNING_IN("signing in to a media server"),
    LISTS("loading a list"),
    SEARCH("searching"),
    DETAILS("getting a description"),
    VERSIONS("getting streams"),
    SUBTITLES("getting subtitles"),
    PLAYING("playing a stream"),
    TORRENT("playing a torrent"),
    PROGRESS("syncing where you got to"),
    ACCOUNT("syncing with Nuvio"),
    SKIPS("getting the times of intros and credits"),
}

/** Why it went wrong. */
enum class Fault(val words: String) {
    BAD_LINK("the link isn't one the app can open"),
    NOT_FOUND("its site couldn't be found"),
    NO_ANSWER("its site didn't accept the connection"),
    TOO_SLOW("it took too long"),
    NOT_SECURE("the secure connection failed"),
    CUT_OFF("the connection was lost"),
    ERROR_CODE("it answered with an error"),
    TOO_BIG("it sent more than the app can read"),
    WEB_PAGE("it sent a web page instead of an answer"),
    UNREADABLE("it sent something the app can't read"),
    NOT_AN_ADDON("it answered, but not as an add-on"),
    NOT_A_SERVER("it answered, but not as a media server"),
    SIGNED_OUT("it wants you to sign in again"),
    PLUGIN("it's a Nuvio plugin, not an add-on"),
    NOTHING_SENT("it had nothing"),
    OTHER_IDS("it wasn't asked, because it finds titles by ids the others don't give"),
    BROKEN_TORRENTS("its torrent links were broken"),
    NOTHING_PLAYABLE("it had nothing the app can play"),
    NO_ADDON("no add-on set up gives streams for this"),
    NO_PEOPLE("nobody was sharing it"),
    NO_SPACE("there wasn't enough free space"),
    PLAYER("the player couldn't open it"),
    UNEXPECTED("a fault in the app"),
}

/**
 * What went wrong lately, for sharing when something needs fixing. It stays on this phone until
 * someone chooses to share it.
 *
 * It's private by the way it's built: nothing here accepts free text, so there is no way for a
 * link, an add-on's name, a title, a search or an error's own message to get in. Add-ons are only
 * numbered. Keep it that way when adding to it.
 */
class ErrorLog(private val file: File?, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable
    private data class Entry(
        val at: Long,
        val source: Int? = null,
        val step: Step? = null,
        val type: String? = null,
        val fault: Fault,
        val code: Int? = null,
        val ms: Long? = null,
        val trace: List<String> = emptyList(),
        /** Which kinds of id the title had, and which the add-on takes. */
        val has: List<String> = emptyList(),
        val takes: List<String> = emptyList(),
        val times: Int = 1,
    ) {
        fun sameAs(o: Entry) = copy(at = 0, ms = null, times = 1) == o.copy(at = 0, ms = null, times = 1)
    }

    /** [known] turns add-ons into numbers that stay the same between restarts. It is never shared. */
    @Serializable
    private data class Saved(val known: List<Int> = emptyList(), val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }
    private var saved = file?.let { f -> runCatching { json.decodeFromString<Saved>(f.readText()) }.getOrNull() } ?: Saved()

    val isEmpty get() = synchronized(this) { saved.entries.isEmpty() }

    /** [key] is the source's own, and only decides its number. */
    fun failed(key: String?, step: Step, type: String?, fault: Fault, code: Int? = null, ms: Long? = null, error: Throwable? = null) =
        add(Entry(now(), key?.let(::number), step, type?.let(::kind), fault, code, ms, error?.let(::trace).orEmpty()))

    /** Only the kinds of id are kept, and only well-known ones: an add-on's own could name it. */
    fun missingIds(key: String, type: String?, has: List<String>, takes: List<String>) =
        add(Entry(now(), number(key), Step.VERSIONS, type?.let(::kind), Fault.OTHER_IDS, has = idKinds(has), takes = idKinds(takes)))

    private fun idKinds(ids: List<String>) = ids.map { id ->
        val name = id.substringBefore(':').lowercase()
        if (name == "tt" || name.matches(IMDB)) "imdb" else if (name in ID_KINDS) name else "its own"
    }.distinct().sorted()

    fun crashed(error: Throwable) = add(Entry(now(), fault = Fault.UNEXPECTED, trace = trace(error)))

    fun clear() = synchronized(this) { saved = Saved(); save() }

    private fun add(entry: Entry) = synchronized(this) {
        val last = saved.entries.lastOrNull()
        val entries = if (last != null && last.sameAs(entry)) saved.entries.dropLast(1) + entry.copy(times = last.times + 1) else saved.entries + entry
        saved = saved.copy(entries = entries.takeLast(KEEP))
        save()
    }

    private fun number(key: String): Int = synchronized(this) {
        val id = key.hashCode()
        if (id !in saved.known) saved = saved.copy(known = saved.known + id)
        saved.known.indexOf(id) + 1
    }

    private fun save() { file?.let { f -> runCatching { f.writeText(json.encodeToString(saved)) } } }

    /** Add-ons can make up kinds of their own, which could name them. */
    private fun kind(type: String) = if (type in KINDS) type else "another kind"

    /** Where in the code it happened. An error's message is left out, because it can quote a link. */
    private fun trace(error: Throwable): List<String> =
        generateSequence(error) { it.cause }.take(3).flatMap { e ->
            sequenceOf(e.javaClass.name) + e.stackTrace.asSequence().take(12).map { "  ${it.className}.${it.methodName}:${it.lineNumber}" }
        }.toList()

    /** The whole log as it would be shared. [app] says which version and Android this is. */
    fun text(app: String, sources: List<Source>): String = synchronized(this) {
        buildString {
            appendLine("CuttleCinema error log")
            appendLine(app)
            appendLine("Left out: add-on names and links, film and show names, searches, and your phone's model.")
            if (sources.isNotEmpty()) {
                appendLine().appendLine("Add-ons set up now")
                sources.forEach { appendLine("Add-on ${number(it.key)}: ${it.abilities.ifEmpty { listOf("nothing the app can use") }.joinToString(", ")}") }
            }
            appendLine().appendLine("What went wrong, newest first")
            if (saved.entries.isEmpty()) appendLine("Nothing yet.")
            // The same style in every language, for whoever reads it.
            val date = SimpleDateFormat("d MMM HH:mm", Locale.ENGLISH)
            saved.entries.asReversed().forEach { e ->
                append(date.format(Date(e.at))).append("  ")
                e.source?.let { append("Add-on $it, ") }
                e.step?.let { append(it.words) }
                e.type?.let { append(" ($it)") }
                if (e.step != null) append(": ")
                append(e.fault.words)
                if (e.takes.isNotEmpty()) append(" (has ${e.has.joinToString()}; takes ${e.takes.joinToString()})")
                e.code?.let { append(" ($it)") }
                e.ms?.let { append(String.format(Locale.ENGLISH, ", after %.1f s", it / 1000.0)) }
                if (e.times > 1) append(", ${e.times} times")
                appendLine()
                e.trace.forEach { appendLine("    $it") }
            }
        }.trimEnd()
    }

    private companion object {
        const val KEEP = 150
        val IMDB = Regex("tt\\d+")
        val ID_KINDS = setOf("imdb", "tmdb", "tvdb", "kitsu", "mal", "anilist", "anidb", "trakt", "tvmaze", "simkl")
        val KINDS = setOf("movie", "series", "tv", "channel", "anime")
    }
}

/** Does [work], and logs it if it fails. A fault of the app's own is reported like any other, not as a crash. */
internal suspend fun <T> noting(log: ErrorLog, key: String, step: Step, type: String?, work: suspend () -> T): T {
    val start = System.nanoTime()
    fun ms() = (System.nanoTime() - start) / 1_000_000
    try {
        return work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SourceException) {
        log.failed(key, step, type, e.fault, e.code, ms())
        throw e
    } catch (e: Exception) {
        log.failed(key, step, type, Fault.UNEXPECTED, null, ms(), e)
        throw SourceException("Something went wrong in the app. The error log in Settings has the details.", Fault.UNEXPECTED)
    }
}
