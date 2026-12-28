package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** A Stremio or Nuvio add-on as a [Source]. */
class AddonSource(val manifest: Manifest, private val client: AddonClient) : Source {
    override val key get() = manifest.base
    override val name get() = manifest.name
    override val logo get() = manifest.logo
    override val place get() = AddonLink.host(manifest.base)
    override val categories = manifest.catalogs.filter { it.browsable }.map { it.category }.distinctBy { it.key }
    private val searches = manifest.catalogs.filter { it.searchable }
    override val canSearch get() = searches.isNotEmpty()

    override val summary: String get() {
        val names = manifest.resources.map { it.name }.toSet()
        val parts = listOfNotNull(
            "lists to browse".takeIf { categories.isNotEmpty() },
            "search".takeIf { canSearch },
            "descriptions".takeIf { "meta" in names },
            "versions to play".takeIf { "stream" in names },
            "subtitles".takeIf { "subtitles" in names },
        )
        if (parts.isEmpty()) return "Doesn't have anything Cuttle Cinema can use."
        return "Has " + (if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()) + "."
    }

    private suspend fun <T> ask(resource: String, type: String, id: String, extra: List<Pair<String, String>> = emptyList(), read: (String) -> T): T {
        val text = client.get(AddonLink.request(manifest.base, resource, type, id, extra))
        return withContext(Dispatchers.Default) { read(text) }
    }

    private suspend fun catalog(type: String, id: String, extra: List<Pair<String, String>>) =
        ask("catalog", type, id, extra) { AddonParser.titles(it, type, key) }

    override suspend fun titles(category: Category, genre: String?, skip: Int) =
        catalog(category.type, category.id, listOfNotNull(genre?.let { "genre" to it }, if (skip > 0) "skip" to "$skip" else null))

    /** Films and shows are usually separate searches. One failing doesn't lose the other. */
    override suspend fun search(query: String): List<Title> = coroutineScope {
        val answers = searches.map { c ->
            async { try { Result.success(catalog(c.type, c.id, listOf("search" to query))) } catch (e: SourceException) { Result.failure(e) } }
        }.awaitAll()
        if (answers.isNotEmpty() && answers.all { it.isFailure }) answers.first().getOrThrow()
        answers.flatMap { it.getOrDefault(emptyList()) }
    }

    /** Its own id for the title if it has one, then the IMDb id, then other sources' ids. */
    private fun titleIds(title: Title) = (own(title.refs).map { it.id } + listOfNotNull(title.imdb) + title.refs.map { it.id }).distinct()

    private fun videoIds(title: Title, episode: Episode?): List<String> {
        if (episode == null) return (own(title.refs).map { it.videoId ?: it.id } + listOfNotNull(title.imdb) + title.refs.map { it.videoId ?: it.id }).distinct()
        val numbered = if (title.imdb != null && episode.season != null && episode.number != null) "${title.imdb}:${episode.season}:${episode.number}" else null
        return (own(episode.refs).map { it.id } + listOfNotNull(numbered) + episode.refs.map { it.id }).distinct()
    }

    private fun own(refs: List<Ref>) = refs.filter { it.source == key }

    override fun detailsKey(title: Title) = titleIds(title).firstOrNull { manifest.answers("meta", title.type, it) }

    override suspend fun details(title: Title): TitlePage? {
        val id = detailsKey(title) ?: return null
        return ask("meta", title.type, id) { AddonParser.page(it, title.type, key) }
    }

    override fun versionsKey(title: Title, episode: Episode?) = videoIds(title, episode).firstOrNull { manifest.answers("stream", title.type, it) }

    override suspend fun versions(title: Title, episode: Episode?): List<Version> {
        val id = versionsKey(title, episode) ?: return emptyList()
        return ask("stream", title.type, id, read = AddonParser::versions)
    }

    override suspend fun subtitles(title: Title, episode: Episode?, playing: Version): List<SubtitleLink> {
        val id = videoIds(title, episode).firstOrNull { manifest.answers("subtitles", title.type, it) } ?: return emptyList()
        val extra = listOfNotNull(
            playing.videoHash?.let { "videoHash" to it },
            playing.videoSize?.let { "videoSize" to it.toString() },
            playing.filename?.let { "filename" to it },
        )
        return ask("subtitles", title.type, id, extra, AddonParser::subtitles)
    }

    companion object {
        /** Looks up the add-on at [base]. Gives its manifest as it was sent too, which is what gets saved. */
        suspend fun fetch(base: String, client: AddonClient): Pair<AddonSource, String> {
            val text = client.get("$base/manifest.json")
            return AddonSource(AddonParser.manifest(base, text), client) to text
        }
    }
}
