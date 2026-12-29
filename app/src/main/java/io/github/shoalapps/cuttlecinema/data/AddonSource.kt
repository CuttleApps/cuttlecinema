package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** A Stremio or Nuvio add-on as a [Source]. */
class AddonSource(val manifest: Manifest, private val client: AddonClient, private val log: ErrorLog) : Source {
    override val key get() = manifest.base
    override val name get() = manifest.name
    override val logo get() = manifest.logo
    override val place get() = AddonLink.host(manifest.base)
    override val categories = manifest.catalogs.filter { it.browsable }.map { it.category }.distinctBy { it.key }
    private val searches = manifest.catalogs.filter { it.searchable }
    override val canSearch get() = searches.isNotEmpty()

    override val hasStreams get() = manifest.resources.any { it.name == "stream" }
    override val abilities: List<String> get() {
        val names = manifest.resources.map { it.name }.toSet()
        return listOfNotNull(
            "lists to browse".takeIf { categories.isNotEmpty() },
            "search".takeIf { canSearch },
            "descriptions".takeIf { "meta" in names },
            "streams".takeIf { hasStreams },
            "subtitles".takeIf { "subtitles" in names },
        )
    }

    override val summary: String get() {
        val parts = abilities
        if (parts.isEmpty()) return "Doesn't have anything CuttleCinema can use."
        return "Has " + (if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()) + "."
    }

    private suspend fun <T> ask(step: Step, resource: String, type: String, id: String, extra: List<Pair<String, String>> = emptyList(), read: (String) -> T): T = noting(log, key, step, type) {
        val text = client.get(AddonLink.request(manifest.base, resource, type, id, extra))
        withContext(Dispatchers.Default) { read(text) }
    }

    private suspend fun catalog(step: Step, type: String, id: String, extra: List<Pair<String, String>>) =
        ask(step, "catalog", type, id, extra) { AddonParser.titles(it, type, key) }

    override suspend fun titles(category: Category, genre: String?, skip: Int) =
        catalog(Step.LISTS, category.type, category.id, listOfNotNull((genre ?: category.genres.firstOrNull().takeIf { category.needsGenre })?.let { "genre" to it }, if (skip > 0) "skip" to "$skip" else null))
            .also { if (it.isEmpty() && skip == 0) log.failed(key, Step.LISTS, category.type, Fault.NOTHING_SENT) }

    /** Films and shows are usually separate searches. One failing doesn't lose the other. */
    override suspend fun search(query: String): List<Title> = coroutineScope {
        val answers = searches.map { c ->
            async { try { Result.success(catalog(Step.SEARCH, c.type, c.id, listOf("search" to query))) } catch (e: SourceException) { Result.failure(e) } }
        }.awaitAll()
        if (answers.isNotEmpty() && answers.all { it.isFailure }) answers.first().getOrThrow()
        answers.flatMap { it.getOrDefault(emptyList()) }
    }

    /** Its own id for the title if it has one, then the IMDb id, then other sources' ids. */
    private fun titleIds(title: Title) = (own(title.refs).map { it.id } + listOfNotNull(title.imdb) + title.refs.map { it.id }).distinct()

    private fun videoIds(title: Title, episode: Episode?): List<String> {
        val imdb = title.imdb ?: title.linkedImdb
        if (episode == null) return (own(title.refs).map { it.videoId ?: it.id } + listOfNotNull(imdb) + title.refs.map { it.videoId ?: it.id }).distinct()
        val numbered = if (imdb != null && episode.season != null && episode.number != null) "$imdb:${episode.season}:${episode.number}" else null
        return (own(episode.refs).map { it.id } + listOfNotNull(numbered) + episode.refs.map { it.id }).distinct()
    }

    private fun own(refs: List<Ref>) = refs.filter { it.source == key }

    override fun detailsKey(title: Title) = titleIds(title).firstOrNull { manifest.answers("meta", title.type, it) }

    override suspend fun details(title: Title): TitlePage? {
        val id = detailsKey(title) ?: return null
        return ask(Step.DETAILS, "meta", title.type, id) { AddonParser.page(it, title.type, key) }
    }

    private fun kinds(title: Title, episode: Episode?) = listOf(title.type, if (episode != null) "series" else "movie").distinct()

    /** Every way to ask for something, best first. Some lists have kinds of their own, such as "anime", that other add-ons only know as shows. */
    private fun asks(resource: String, title: Title, episode: Episode?): List<Pair<String, String>> =
        kinds(title, episode).flatMap { type ->
            videoIds(title, episode).filter { manifest.answers(resource, type, it) }.map { type to it }
        }

    override fun versionsKey(title: Title, episode: Episode?) = asks("stream", title, episode).joinToString("\n") { (type, id) -> "$type $id" }.ifEmpty { null }

    override fun missingIds(title: Title, episode: Episode?): List<String>? {
        if (asks("stream", title, episode).isNotEmpty()) return null
        val kinds = kinds(title, episode)
        return manifest.resources.filter { r -> r.name == "stream" && (r.types.isEmpty() || r.types.any(kinds::contains)) }
            .flatMap { it.idPrefixes }.distinct().ifEmpty { null }
    }

    override suspend fun versions(title: Title, episode: Episode?): List<Version> {
        val asks = asks("stream", title, episode)
        if (asks.isEmpty()) return emptyList()
        // It can list one episode more than once, such as a longer cut beside the usual one. Each has its own streams.
        val ids = own(episode?.refs ?: title.refs).map { it.videoId ?: it.id }
        val (own, others) = asks.partition { (type, id) -> type == asks.first().first && id in ids }
        var found = own.take(MOST_CUTS).flatMap { (type, id) -> ask(Step.VERSIONS, "stream", type, id, read = AddonParser::versions) }.distinct()
        // Or it knows this by another id.
        if (found.isEmpty()) for ((type, id) in others.take(3)) {
            found = ask(Step.VERSIONS, "stream", type, id, read = AddonParser::versions)
            if (found.isNotEmpty()) break
        }
        if (found.none { it.kind != Version.Kind.UNSUPPORTED }) {
            log.failed(key, Step.VERSIONS, title.type, if (found.isEmpty()) Fault.NOTHING_SENT else if (found.all { it.torrent }) Fault.BROKEN_TORRENTS else Fault.NOTHING_PLAYABLE)
        }
        return found
    }

    override suspend fun subtitles(title: Title, episode: Episode?, playing: Version): List<SubtitleLink> {
        val (type, id) = asks("subtitles", title, episode).firstOrNull() ?: return emptyList()
        val extra = listOfNotNull(
            playing.videoHash?.let { "videoHash" to it },
            playing.videoSize?.let { "videoSize" to it.toString() },
            playing.filename?.let { "filename" to it },
        )
        return ask(Step.SUBTITLES, "subtitles", type, id, extra, AddonParser::subtitles)
    }

    companion object {
        private const val MOST_CUTS = 6

        /** Looks up the add-on at [base]. Gives its manifest as it was sent too, which is what gets saved. */
        suspend fun fetch(base: String, client: AddonClient, log: ErrorLog): Pair<AddonSource, String> = noting(log, base, Step.ADDING, null) {
            val text = client.get(AddonLink.at(base, "manifest.json"))
            AddonSource(AddonParser.manifest(base, text), client, log) to text
        }

        /** Does [work], and logs it if it fails. A fault of the app's own is reported like any other, not as a crash. */
        private suspend fun <T> noting(log: ErrorLog, key: String, step: Step, type: String?, work: suspend () -> T): T {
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
    }
}
