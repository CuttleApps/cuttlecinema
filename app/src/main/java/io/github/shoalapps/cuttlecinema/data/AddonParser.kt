package io.github.shoalapps.cuttlecinema.data

import io.github.shoalapps.cuttlecinema.torrent.Magnet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Something an add-on can be asked for (catalogue, meta, stream, subtitles), and what about. */
data class Resource(val name: String, val types: List<String>, val idPrefixes: List<String>)

data class Extra(val name: String, val required: Boolean, val options: List<String>)

data class Catalog(val type: String, val id: String, val name: String, val extras: List<Extra>) {
    /** Can be shown without asking for anything first. */
    val browsable get() = extras.none { it.required && it != genreNeeded }
    private val genreNeeded get() = extras.firstOrNull { it.name == "genre" && it.required && it.options.isNotEmpty() }
    val searchable get() = extras.any { it.name == "search" } && extras.none { it.required && it.name != "search" }
    val category get() = Category(id, type, name, extras.firstOrNull { it.name == "genre" }?.options.orEmpty(), extras.any { it.name == "skip" }, needsGenre = genreNeeded != null)
}

/** An add-on's manifest. [base] is its link without "/manifest.json", and can hold the user's own keys. */
data class Manifest(
    val base: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val resources: List<Resource>,
    val catalogs: List<Catalog>,
    val needsSetup: Boolean,
    val configurable: Boolean,
) {
    fun answers(resource: String, type: String, id: String) = resources.any { r ->
        r.name == resource && (r.types.isEmpty() || type in r.types) && (r.idPrefixes.isEmpty() || r.idPrefixes.any(id::startsWith))
    }
}

/**
 * Reads the Stremio add-on protocol, which Nuvio uses too. Add-ons are written by many people and
 * don't all keep to it, so anything missing or of the wrong kind is skipped rather than fatal.
 */
object AddonParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun parse(text: String, problem: String = "It sent something the app can't read."): JsonObject =
        runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: if (text.trimStart().startsWith("<")) throw SourceException(if (problem == NOT_AN_ADDON) problem else "It sent a web page instead of an answer. It may be down, or its link may have expired.", Fault.WEB_PAGE)
            else throw SourceException(problem, Fault.UNREADABLE)

    private const val NOT_AN_ADDON = "This link didn't give an add-on. Check that you copied all of it."

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.flag(key: String) = text(key) == "true"
    private fun JsonObject.int(key: String) = text(key)?.toDoubleOrNull()?.toInt()
    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.objects(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonElement?.strings(): List<String> = when (this) {
        is JsonArray -> filterIsInstance<JsonPrimitive>().filter { it !is JsonNull }.map { it.content }.filter { it.isNotBlank() }
        is JsonNull, null -> emptyList()
        is JsonPrimitive -> content.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        else -> emptyList()
    }

    /** Only links the web uses. Add-ons don't get to point the player or browser at files on the phone. */
    internal fun web(url: String?): String? = url?.takeIf {
        (it.startsWith("https://", true) || it.startsWith("http://", true)) && it.none { c -> c.isISOControl() }
    }

    fun manifest(base: String, text: String): Manifest {
        val o = parse(text, NOT_AN_ADDON)
        // Nuvio's "plugins" are repositories of scraper code to run on the phone, not add-ons.
        if (o["scrapers"] is JsonArray && o["resources"] == null) {
            throw SourceException("This is a Nuvio plugin, which runs its own code on your phone. CuttleCinema only uses add-ons.", Fault.PLUGIN)
        }
        val name = o.text("name")
        if (name == null || o["resources"] !is JsonArray) {
            throw SourceException("This link works, but it isn't an add-on.", Fault.NOT_AN_ADDON)
        }
        val types = o["types"].strings()
        val prefixes = o["idPrefixes"].strings()
        val resources = (o["resources"] as JsonArray).mapNotNull { r ->
            when (r) {
                is JsonObject -> r.text("name")?.let { n ->
                    Resource(n, if (r["types"] is JsonArray) r["types"].strings() else types, if (r["idPrefixes"] is JsonArray) r["idPrefixes"].strings() else prefixes)
                }
                is JsonPrimitive -> Resource(r.content, types, prefixes)
                else -> null
            }
        }
        val hints = o.obj("behaviorHints")
        return Manifest(
            base = base,
            name = name,
            version = o.text("version").orEmpty(),
            description = o.text("description").orEmpty(),
            logo = web(o.text("logo")),
            resources = resources,
            catalogs = o.objects("catalogs").mapNotNull(::catalog),
            needsSetup = hints?.flag("configurationRequired") == true,
            configurable = hints?.flag("configurable") == true,
        )
    }

    private fun catalog(o: JsonObject): Catalog? {
        val type = o.text("type") ?: return null
        val id = o.text("id") ?: return null
        val extras = if (o["extra"] is JsonArray) o.objects("extra").mapNotNull { e ->
            e.text("name")?.let { Extra(it, e.flag("isRequired"), e["options"].strings()) }
        } else {
            // The older, shorter way of writing the same thing.
            val required = o["extraRequired"].strings()
            (o["extraSupported"].strings() + required).distinct()
                .map { Extra(it, it in required, if (it == "genre") o["genres"].strings() else emptyList()) }
        }
        return Catalog(type, id, o.text("name") ?: id, extras)
    }

    /** [source] is the add-on's key, noted on everything it sends. */
    fun titles(text: String, type: String, source: String): List<Title> =
        parse(text).objects("metas").mapNotNull { title(it, type, source) }

    fun page(text: String, type: String, source: String): TitlePage? {
        val o = parse(text).obj("meta") ?: return null
        val title = title(o, type, source) ?: return null
        val episodes = o.objects("videos").mapNotNull { v ->
            val id = v.text("id") ?: return@mapNotNull null
            Episode(
                refs = listOf(Ref(source, id)),
                title = v.text("title") ?: v.text("name") ?: id,
                season = v.int("season"),
                number = v.int("episode") ?: v.int("number"),
                thumbnail = web(v.text("thumbnail")),
                overview = v.text("overview") ?: v.text("description"),
                released = v.text("released")?.take(10),
                versions = v.objects("streams").map(::version),
            )
        }
        // A film's own video can be listed like an episode. It isn't one, but its id is what to ask for.
        if (title.type == "movie") {
            val own = title.refs.first().let { it.copy(videoId = it.videoId ?: episodes.singleOrNull()?.refs?.first()?.id) }
            return TitlePage(title.copy(refs = listOf(own)), emptyList())
        }
        return TitlePage(title, Merge.sorted(Merge.episodes(episodes)))
    }

    private val imdbId = Regex("tt\\d+")

    private val inLink = Regex("imdb\\.com/(?:[a-z-]+/)?title/(tt\\d+)")
    private val inVideo = Regex("(tt\\d+)(?::\\d+){0,2}")

    /** The IMDb id, which is what most add-ons with streams ask for. */
    private fun imdb(o: JsonObject, id: String): String? =
        listOf(id, o.text("imdb_id"), o.text("imdbId")).firstOrNull { it != null && imdbId.matches(it) }

    /** One it links to. That can be the show it was cut from, so it isn't taken as its own. */
    private fun linkedImdb(o: JsonObject): String? =
        o.objects("links").filter { it.text("category").equals("imdb", true) }.firstNotNullOfOrNull { l -> l.text("url")?.let(inLink::find)?.groupValues?.get(1) }
            // Only when they all agree: a collection can list the videos of several titles.
            ?: (o.objects("videos").mapNotNull { it.text("id") } + listOfNotNull(o.obj("behaviorHints")?.text("defaultVideoId")))
                .map { inVideo.matchEntire(it)?.groupValues?.get(1) }.distinct().singleOrNull()

    private fun title(o: JsonObject, type: String, source: String): Title? {
        val id = o.text("id") ?: return null
        val links = o.objects("links")
        fun linked(vararg categories: String) = links.filter { it.text("category")?.lowercase() in categories }.mapNotNull { it.text("name") }
        return Title(
            type = o.text("type") ?: type,
            name = o.text("name") ?: return null,
            refs = listOf(Ref(source, id, o.obj("behaviorHints")?.text("defaultVideoId"))),
            imdb = imdb(o, id),
            linkedImdb = linkedImdb(o),
            poster = web(o.text("poster")),
            background = web(o.text("background")),
            logo = web(o.text("logo")),
            description = o.text("description"),
            releaseInfo = o.text("releaseInfo") ?: o.text("year") ?: o.text("released")?.take(4),
            runtime = o.text("runtime"),
            rating = o.text("imdbRating") ?: linked("imdb").firstOrNull(),
            genres = o["genres"].strings().ifEmpty { o["genre"].strings() }.ifEmpty { linked("genres", "genre") },
            cast = o["cast"].strings().ifEmpty { linked("cast", "actors") },
            directors = o["director"].strings().ifEmpty { linked("directors", "director") },
        )
    }

    fun versions(text: String): List<Version> = parse(text).objects("streams").map(::version)

    private fun version(o: JsonObject): Version {
        val hints = o.obj("behaviorHints")
        val hash = o.text("infoHash")
        val play = web(o.text("url"))
        val torrent = play == null && (hash != null || o.text("url")?.startsWith("magnet:", true) == true)
        val magnet = if (torrent) hash?.let { Magnet.of(it, o["sources"].strings()) } ?: o.text("url")?.let(Magnet::link) else null
        val open = o.text("ytId")?.takeIf { id -> id.all { it.isLetterOrDigit() || it == '-' || it == '_' } }
            ?.let { "https://www.youtube.com/watch?v=$it" } ?: web(o.text("externalUrl"))
        return Version(
            name = o.text("name").orEmpty(),
            detail = o.text("description") ?: o.text("title").orEmpty(),
            torrent = torrent,
            fileIndex = o.int("fileIdx"),
            kind = if (play != null || magnet != null) Version.Kind.PLAY else if (open != null) Version.Kind.OPEN else Version.Kind.UNSUPPORTED,
            url = play ?: magnet ?: open.orEmpty(),
            headers = hints?.obj("proxyHeaders")?.obj("request").orEmpty().mapNotNull { (k, v) ->
                val value = (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: return@mapNotNull null
                // A line break would let an add-on write extra headers of its own.
                if (k.isBlank() || ':' in k || (k + value).any { it.isISOControl() }) null else k to value
            }.toMap(),
            subtitles = subtitleLinks(o),
            filename = hints?.text("filename"),
            group = hints?.text("bingeGroup"),
            videoHash = hints?.text("videoHash"),
            videoSize = hints?.text("videoSize")?.toLongOrNull(),
        )
    }

    fun subtitles(text: String): List<SubtitleLink> = subtitleLinks(parse(text))

    private fun subtitleLinks(o: JsonObject) = o.objects("subtitles").mapNotNull { s ->
        web(s.text("url"))?.let { SubtitleLink(it, s.text("lang") ?: "Unknown") }
    }.distinctBy { it.url }
}
