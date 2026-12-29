package io.github.shoalapps.cuttlecinema.data

import java.net.URLEncoder
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One of a server's libraries. [type] is "movie" or "series". */
@Serializable
data class ServerLibrary(val id: String, val name: String, val type: String)

/** A media server someone is signed in to. [token] is as good as a password, so this is never shown or logged. */
@Serializable
data class SavedServer(
    val base: String,
    val name: String,
    val emby: Boolean,
    val userId: String,
    val userName: String,
    val token: String,
    /** Made up when signing in, so the server can tell its apps apart. */
    val device: String,
    val libraries: List<ServerLibrary> = emptyList(),
) {
    val key get() = "$base#$userId"
}

/** A server that answered, before anyone has signed in. */
data class FoundServer(val base: String, val name: String, val emby: Boolean, val silo: Boolean, /** Can sign in with a code instead of a password. */ val codes: Boolean) {
    /** Whoever is on the same network could read what's sent, the password too. */
    val plain get() = base.startsWith("http://")
    val host get() = base.toHttpUrlOrNull()?.host.orEmpty()
}

data class SignInCode(val code: String, val secret: String, val device: String)

/**
 * What Jellyfin, Emby and Silo have in common. Emby is where Jellyfin came from, and Silo answers the way
 * Jellyfin does at an address of its own (docs/jellycompat-api.md in Silo's source), so one way of asking does for all three.
 */
class MediaServers(private val client: AddonClient, private val log: ErrorLog, private val siloAppsPort: Int = SILO_APPS_PORT) {
    /** Finds the server at an address as someone would type it, such as "192.168.1.20:8096". */
    suspend fun find(typed: String): FoundServer = noting(log, "server", Step.SIGNING_IN, null) {
        val tries = addresses(typed)
        if (tries.isEmpty()) throw SourceException("That isn't an address. It should look like 192.168.1.20:8096 or https://films.example.com", Fault.BAD_LINK)
        var problem: SourceException? = null
        for (base in tries) {
            try {
                look(base)?.let { return@noting it }
                if (isSilo(base)) {
                    // Silo's own address. The one it keeps for other apps is usually beside it.
                    val beside = base.toHttpUrlOrNull()!!.newBuilder().port(siloAppsPort).encodedPath("/").build().toString().trimEnd('/')
                    try { look(beside)?.takeIf { it.silo }?.let { return@noting it } } catch (e: SourceException) { /* Said below. */ }
                    throw SourceException("That's Silo's own address. Use the one it has for Jellyfin apps, which is under Admin, Integrations, Compatibility in Silo. It usually ends in :$SILO_APPS_PORT.", Fault.NOT_A_SERVER)
                }
                problem = SourceException("Something answered there, but not a Silo, Jellyfin or Emby server.", Fault.NOT_A_SERVER)
            } catch (e: SourceException) {
                if (e.fault == Fault.NOT_A_SERVER) throw e
                problem = problem ?: e
            }
        }
        throw problem!!
    }

    /** With no "http" in front, a home address is tried plain first and any other securely first. */
    private fun addresses(typed: String): List<String> {
        val text = typed.trim().trimEnd('/').removeSuffix("/web/index.html").removeSuffix("/web")
        if (text.isEmpty() || ' ' in text) return emptyList()
        val whole = if ("://" in text) listOf(text) else {
            val home = isHome(text.substringBefore('/').substringBeforeLast(':'))
            listOf("http://$text", "https://$text").let { if (home) it else it.reversed() }
        }
        return whole.mapNotNull { it.toHttpUrlOrNull()?.newBuilder()?.query(null)?.fragment(null)?.build()?.toString()?.trimEnd('/') }
    }

    private suspend fun look(base: String): FoundServer? {
        val answer = client.ask("$base/System/Info/Public")
        if (answer.code >= 500) throw client.refused(base.toHttpUrlOrNull()!!.host, answer.code)
        val info = (if (answer.code == 200) json(answer.text) else null) as? JsonObject ?: return null
        if (info.text("Id") == null || info.text("Version") == null) return null
        val emby = info.text("ProductName")?.contains("Jellyfin") != true
        val silo = !emby && isSilo(base)
        val codes = !emby && client.ask("$base/QuickConnect/Enabled").let { it.code == 200 && it.text.trim() == "true" }
        return FoundServer(base, info.text("ServerName") ?: "Media server", emby, silo, codes)
    }

    /** Both of Silo's addresses name themselves when asked for something that isn't there. */
    private suspend fun isSilo(base: String) = client.ask("$base/api/v2/cuttlecinema").let { it.code == 404 && "siloserver.org" in it.text }

    /** The password goes to the server here and nowhere else, and isn't kept. */
    suspend fun signIn(server: FoundServer, name: String, password: String): SavedServer = noting(log, "server", Step.SIGNING_IN, null) {
        val device = UUID.randomUUID().toString()
        val answer = client.ask("${server.base}/Users/AuthenticateByName", headers(server.emby, device), buildJsonObject { put("Username", name.trim()); put("Pw", password) }.toString())
        if (answer.code in setOf(400, 401, 403)) throw SourceException(
            if (server.silo) "Silo didn't accept that. If you have more than one profile, put its name after yours, like sam#Alex. A profile's PIN goes after the password the same way."
            else "The server didn't accept that name and password.", Fault.ERROR_CODE, answer.code,
        )
        finish(server, device, answer)
    }

    /** A code to approve in the server's own app or web page. */
    suspend fun code(server: FoundServer): SignInCode = noting(log, "server", Step.SIGNING_IN, null) {
        val device = UUID.randomUUID().toString()
        val o = read(server, client.ask("${server.base}/QuickConnect/Initiate", headers(server.emby, device), ""))
        SignInCode(o.text("Code") ?: throw unreadable(), o.text("Secret") ?: throw unreadable(), device)
    }

    /** Null until the code has been approved. */
    suspend fun checkCode(server: FoundServer, code: SignInCode): SavedServer? = noting(log, "server", Step.SIGNING_IN, null) {
        val headers = headers(server.emby, code.device)
        val state = client.ask("${server.base}/QuickConnect/Connect?secret=${enc(code.secret)}", headers)
        if (state.code == 404) throw SourceException("That code ran out. Ask for a new one.", Fault.SIGNED_OUT)
        if (read(server, state).text("Authenticated") != "true") return@noting null
        finish(server, code.device, client.ask("${server.base}/Users/AuthenticateWithQuickConnect", headers, buildJsonObject { put("Secret", code.secret) }.toString()))
    }

    private suspend fun finish(server: FoundServer, device: String, answer: AddonClient.Answer): SavedServer {
        val o = read(server, answer)
        val user = o["User"] as? JsonObject ?: throw unreadable()
        val saved = SavedServer(server.base, server.name, server.emby, user.text("Id") ?: throw unreadable(), user.text("Name").orEmpty(), o.text("AccessToken") ?: throw unreadable(), device)
        return saved.copy(libraries = ServerSource(saved, client, log).findLibraries())
    }

    private fun read(server: FoundServer, answer: AddonClient.Answer): JsonObject {
        if (answer.code !in 200..299) throw client.refused(server.base.toHttpUrlOrNull()!!.host, answer.code)
        return json(answer.text) as? JsonObject ?: throw unreadable()
    }

    companion object {
        private const val SILO_APPS_PORT = 8096
        private val HOME = Regex("localhost|10\\..*|127\\..*|192\\.168\\..*|172\\.(1[6-9]|2\\d|3[01])\\..*|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\..*|.*\\.(local|lan|home|internal|home\\.arpa)|[^.]+")

        fun isHome(host: String) = HOME.matches(host.lowercase())

        internal fun headers(emby: Boolean, device: String, token: String? = null): Map<String, String> {
            val who = "Client=\"CuttleCinema\", Device=\"Android\", DeviceId=\"$device\", Version=\"1\""
            return if (emby) listOfNotNull("X-Emby-Authorization" to "Emby $who", token?.let { "X-Emby-Token" to it }).toMap()
            else mapOf("Authorization" to "MediaBrowser $who" + token?.let { ", Token=\"$it\"" }.orEmpty())
        }
    }
}

/** A library on Jellyfin, Emby or Silo as a [Source]. */
class ServerSource(val server: SavedServer, private val client: AddonClient, private val log: ErrorLog) : Source {
    override val key get() = server.key
    override val name get() = server.name
    override val logo: String? get() = null
    private val host = server.base.toHttpUrlOrNull()!!.host
    override val place get() = host
    override val abilities get() = listOf("a media server's lists", "search", "descriptions", "streams")
    override val summary get() = "Your own films and shows, signed in as ${server.userName}."
    override val hasStreams get() = true
    override val canSearch get() = server.libraries.isNotEmpty()
    override val categories = server.libraries.map { Category(it.id, it.type, it.name, paged = true) }

    /** Which of its own ids has an IMDb id, once it's been looked for. Blank when it hasn't got it. */
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()

    private suspend fun ask(path: String, vararg query: Pair<String, String>): JsonObject =
        json(send("$path?" + (listOf("userId" to server.userId) + query).joinToString("&") { (k, v) -> "$k=${enc(v)}" })) as? JsonObject ?: throw unreadable()

    private suspend fun send(path: String, json: String? = null, delete: Boolean = false): String {
        val answer = client.ask("${server.base}/$path", MediaServers.headers(server.emby, server.device, server.token), json, delete)
        if (answer.code == 401) throw SourceException("${server.name} wants you to sign in again. Add it again in Sources.", Fault.SIGNED_OUT, 401)
        if (answer.code !in 200..299) throw client.refused(host, answer.code)
        return answer.text
    }

    /** Emby only takes the person in the address, and Jellyfin is leaving that way behind. */
    private val items = if (server.emby) "Users/${server.userId}/Items" else "Items"

    private suspend fun <T> doing(step: Step, type: String?, work: suspend () -> T) = noting(log, key, step, type, work)

    /** Asked again by "Check for changes". */
    suspend fun libraries(): List<ServerLibrary> = doing(Step.LISTS, null) { findLibraries() }

    internal suspend fun findLibraries(): List<ServerLibrary> =
        ask(if (server.emby) "Users/${server.userId}/Views" else "UserViews").rows("Items").flatMap { o ->
            val id = o.text("Id") ?: return@flatMap emptyList()
            val name = o.text("Name").orEmpty()
            when (o.text("CollectionType")?.lowercase()) {
                "movies" -> listOf(ServerLibrary(id, name, "movie"))
                "tvshows" -> listOf(ServerLibrary(id, name, "series"))
                // Both kinds in one library.
                null, "mixed", "unknown" -> listOf(ServerLibrary(id, name, "movie"), ServerLibrary(id, name, "series"))
                else -> emptyList()
            }
        }

    override suspend fun titles(category: Category, genre: String?, skip: Int): List<Title> = doing(Step.LISTS, category.type) {
        ask(
            items, "ParentId" to category.id, "Recursive" to "true", "IncludeItemTypes" to itemType(category.type), "Fields" to FIELDS,
            "SortBy" to "DateCreated,SortName", "SortOrder" to "Descending", "StartIndex" to "$skip", "Limit" to "$PAGE",
        ).rows("Items").mapNotNull(::title)
    }

    override suspend fun search(query: String): List<Title> = doing(Step.SEARCH, null) {
        ask(items, "SearchTerm" to query, "Recursive" to "true", "IncludeItemTypes" to "Movie,Series", "Fields" to FIELDS, "Limit" to "$PAGE").rows("Items").mapNotNull(::title)
    }

    override fun detailsKey(title: Title) = title.refs.firstOrNull { it.source == key }?.id

    override suspend fun details(title: Title): TitlePage? {
        val id = detailsKey(title) ?: return null
        return doing(Step.DETAILS, title.type) {
            val own = ask(items, "Ids" to id, "Fields" to "$FIELDS,Genres,People").rows("Items").firstOrNull()?.let(::title) ?: title
            TitlePage(own, if (title.type == "series") episodes(id) else emptyList())
        }
    }

    private suspend fun episodes(show: String): List<Episode> {
        val all = mutableListOf<JsonObject>()
        // Silo sends at most a thousand at a time.
        while (true) {
            val page = ask("Shows/$show/Episodes", "Fields" to "Overview,PremiereDate", "StartIndex" to "${all.size}", "Limit" to "1000")
            val rows = page.rows("Items")
            all += rows
            if (rows.isEmpty() || all.size >= (page.text("TotalRecordCount")?.toIntOrNull() ?: 0)) break
        }
        // Those the server only knows should exist.
        return all.filter { it.text("LocationType") != "Virtual" }.mapNotNull { o ->
            val id = o.text("Id") ?: return@mapNotNull null
            Episode(
                listOf(Ref(key, id)), o.text("Name").orEmpty(), o.text("ParentIndexNumber")?.toIntOrNull(), o.text("IndexNumber")?.toIntOrNull(),
                picture(id, "Primary", (o["ImageTags"] as? JsonObject)?.text("Primary"), 480), o.text("Overview"), o.text("PremiereDate")?.take(10),
                // Marked by hand, it can come without a date. Anything noted here is newer than that.
                watchedAt = (o["UserData"] as? JsonObject)?.takeIf { it.text("Played") == "true" }?.let { date(it) ?: 1 },
            )
        }.distinctBy { it.key }.sortedWith(compareBy({ it.season == 0 }, { it.season ?: Int.MAX_VALUE }, { it.number ?: Int.MAX_VALUE }))
    }

    override fun versionsKey(title: Title, episode: Episode?): String? {
        val own = title.refs.firstOrNull { it.source == key }
        // Its own show, but an episode only others know about.
        if (own != null) return if (episode == null) own.id else episode.refs.firstOrNull { it.source == key }?.id
        val type = if (episode != null) "series" else "movie"
        if (title.imdb == null || server.libraries.none { it.type == type }) return null
        if (episode != null && (episode.season == null || episode.number == null)) return null
        return "${title.imdb} ${episode?.key.orEmpty()}"
    }

    override suspend fun versions(title: Title, episode: Episode?): List<Version> = doing(Step.VERSIONS, title.type) {
        val own = title.refs.firstOrNull { it.source == key }
        val id = if (own != null) (if (episode == null) own.id else episode.refs.firstOrNull { it.source == key }?.id)
        else find(title, if (episode != null) "series" else "movie")?.let { found ->
            if (episode == null) found else episodes(found).firstOrNull { it.key == episode.key }?.refs?.first()?.id
        }
        if (id == null) return@doing emptyList()
        ask(items, "Ids" to id, "Fields" to "MediaSources,MediaStreams").rows("Items").firstOrNull()?.rows("MediaSources").orEmpty().mapNotNull { version(id, it) }
    }

    override suspend fun watching(): List<Watching> = doing(Step.PROGRESS, null) {
        ask(if (server.emby) "Users/${server.userId}/Items/Resume" else "UserItems/Resume", "MediaTypes" to "Video", "Recursive" to "true", "Fields" to "$FIELDS,UserDataLastPlayedDate", "Limit" to "25").rows("Items").mapNotNull { o ->
            val state = o["UserData"] as? JsonObject ?: return@mapNotNull null
            val at = date(state) ?: return@mapNotNull null
            val position = state.text("PlaybackPositionTicks")?.toLongOrNull()?.div(TICKS) ?: return@mapNotNull null
            val length = o.text("RunTimeTicks")?.toLongOrNull()?.div(TICKS) ?: return@mapNotNull null
            if (o.text("Type") != "Episode") return@mapNotNull title(o)?.let { Watching(it, null, "", position, length, at) }
            val show = o.text("SeriesId") ?: return@mapNotNull null
            val episode = Episode(emptyList(), "", o.text("ParentIndexNumber")?.toIntOrNull() ?: return@mapNotNull null, o.text("IndexNumber")?.toIntOrNull() ?: return@mapNotNull null)
            val title = Title("series", o.text("SeriesName").orEmpty(), listOf(Ref(key, show)), poster = picture(show, "Primary", o.text("SeriesPrimaryImageTag"), 400))
            Watching(title, episode.key, episode.label, position, length, at)
        }
    }

    private fun date(state: JsonObject) = state.text("LastPlayedDate")?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    override suspend fun mark(title: Title, episodes: List<Episode>, watched: Boolean) {
        val ids = episodes.mapNotNull { e -> e.refs.firstOrNull { it.source == key }?.id }
        if (ids.isEmpty()) return
        doing(Step.PROGRESS, title.type) {
            val old = "Users/${server.userId}/PlayedItems"
            ids.forEach { id ->
                val body = if (watched) "" else null
                if (server.emby) send("$old/$id", body, delete = !watched)
                else try { send("UserPlayedItems/$id?userId=${enc(server.userId)}", body, delete = !watched) } catch (e: SourceException) {
                    // Older ones only know the other address.
                    if (e.code != 404) throw e
                    send("$old/$id", body, delete = !watched)
                }
            }
        }
    }

    /** The server decides from this whether it counts as watched, as it does for its own apps. */
    override suspend fun report(playback: Playback) {
        val (item, version) = playback.version.own?.split('/', limit = 2) ?: return
        val path = when (playback.stage) { Playback.Stage.STARTED -> "Sessions/Playing"; Playback.Stage.GOING -> "Sessions/Playing/Progress"; Playback.Stage.STOPPED -> "Sessions/Playing/Stopped" }
        doing(Step.PROGRESS, playback.title.type) {
            send(path, buildJsonObject {
                put("ItemId", item); put("MediaSourceId", version); put("PlaySessionId", play?.takeIf { it.first == playback.version.own }?.second ?: UUID.randomUUID().toString()); put("PlayMethod", "DirectPlay"); put("CanSeek", true)
                put("PositionTicks", playback.positionMs * TICKS); put("RunTimeTicks", playback.durationMs * TICKS); put("IsPaused", playback.paused)
            }.toString())
        }
    }

    /** What's being played, and the server's own name for this play of it. */
    private var play: Pair<String, String>? = null

    /** Silo only keeps your place for a play that it named itself, and whose link says so. */
    override suspend fun start(version: Version): String {
        val (item, source) = version.own?.split('/', limit = 2) ?: return version.url
        val any = buildJsonObject { put("Type", "Video") }
        val profile = buildJsonObject { put("DirectPlayProfiles", JsonArray(listOf(any))); put("TranscodingProfiles", JsonArray(emptyList())) }
        val body = buildJsonObject { put("UserId", server.userId); put("MediaSourceId", source); put("DeviceProfile", profile) }
        val session = doing(Step.PLAYING, null) { (json(send("Items/$item/PlaybackInfo?userId=${enc(server.userId)}", body.toString())) as? JsonObject)?.text("PlaySessionId") } ?: return version.url
        play = version.own to session
        return "${version.url}&playSessionId=${enc(session)}"
    }

    /** What the server calls a title that came from somewhere else. Jellyfin can't be asked by IMDb id, so it's found by name and then checked. */
    private suspend fun find(title: Title, type: String): String? {
        val imdb = title.imdb ?: return null
        known[imdb]?.let { return it.ifEmpty { null } }
        val how = if (server.emby) "AnyProviderIdEquals" to "imdb.$imdb" else "SearchTerm" to title.name
        val found = ask(items, how, "Recursive" to "true", "IncludeItemTypes" to itemType(type), "Fields" to "ProviderIds", "Limit" to "$PAGE")
            .rows("Items").firstOrNull { imdb(it) == imdb }?.text("Id")
        known[imdb] = found.orEmpty()
        return found
    }

    private fun title(o: JsonObject): Title? {
        val id = o.text("Id") ?: return null
        val type = when (o.text("Type")) { "Movie" -> "movie"; "Series" -> "series"; else -> return null }
        val minutes = o.text("RunTimeTicks")?.toLongOrNull()?.div(600_000_000)
        val backdrop = (o["BackdropImageTags"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
        fun people(kind: String) = o.rows("People").filter { it.text("Type") == kind }.mapNotNull { it.text("Name") }.take(12)
        return Title(
            type, o.text("Name").orEmpty(), listOf(Ref(key, id)), imdb(o),
            poster = picture(id, "Primary", (o["ImageTags"] as? JsonObject)?.text("Primary"), 400),
            background = picture(id, "Backdrop/0", backdrop, 1280),
            logo = picture(id, "Logo", (o["ImageTags"] as? JsonObject)?.text("Logo"), 720),
            description = o.text("Overview"),
            releaseInfo = o.text("ProductionYear"),
            runtime = minutes?.takeIf { it > 0 && type == "movie" }?.let { "$it min" },
            rating = o.text("CommunityRating")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.ENGLISH, it) },
            genres = (o["Genres"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            cast = people("Actor"), directors = people("Director"),
        )
    }

    private fun imdb(o: JsonObject) = (o["ProviderIds"] as? JsonObject)?.entries?.firstOrNull { it.key.equals("imdb", true) }?.let { (it.value as? JsonPrimitive)?.contentOrNull }?.takeIf { it.startsWith("tt") }

    /** Pictures are open to anyone who has their tag, so these hold no sign-in. */
    private fun picture(id: String, kind: String, tag: String?, width: Int) = tag?.let { "${server.base}/Items/$id/Images/$kind?maxWidth=$width&quality=90&tag=${enc(it)}" }

    /** The file as it is: the player opens anything, so the server never has to convert it. */
    private fun version(item: String, o: JsonObject): Version? {
        val id = o.text("Id") ?: return null
        val streams = o.rows("MediaStreams")
        val video = streams.firstOrNull { it.text("Type") == "Video" }
        val sound = streams.filter { it.text("Type") == "Audio" }
        val quality = quality(video?.text("Width")?.toIntOrNull(), video?.text("Height")?.toIntOrNull())
        val size = o.text("Size")?.toLongOrNull()?.takeIf { it > 0 }
        val detail = listOfNotNull(
            o.text("Name")?.takeIf { it != quality },
            listOfNotNull(
                video?.text("Codec")?.uppercase(), video?.text("VideoRange")?.takeIf { it == "HDR" },
                size?.let { if (it >= 1_000_000_000) "%.1f GB".format(java.util.Locale.ENGLISH, it / 1e9) else "${(it / 1_000_000).coerceAtLeast(1)} MB" },
                sound.mapNotNull { it.text("Language") }.filter { it != "und" }.distinct().joinToString(", ").ifEmpty { null },
            ).joinToString(" · ").ifEmpty { null },
        ).joinToString("\n")
        return Version(
            quality ?: "Original", detail, Version.Kind.PLAY,
            url = "${server.base}/Videos/$item/stream?static=true&mediaSourceId=${enc(id)}",
            // In a header and not in the link, so the link can't give the sign-in away.
            headers = if (server.emby) mapOf("X-Emby-Token" to server.token) else mapOf("Authorization" to "MediaBrowser Token=\"${server.token}\""),
            subtitles = streams.filter { it.text("Type") == "Subtitle" && it.text("IsExternal") == "true" && it.text("IsTextSubtitleStream") != "false" }.mapNotNull { s ->
                val index = s.text("Index") ?: return@mapNotNull null
                val format = s.text("Codec")?.lowercase().takeIf { it == "ass" || it == "ssa" } ?: "srt"
                SubtitleLink("${server.base}/Videos/$item/${enc(id)}/Subtitles/$index/Stream.$format", s.text("Language").orEmpty())
            },
            videoSize = size,
            group = "$key ${quality.orEmpty()} ${video?.text("Codec").orEmpty()}",
            own = "$item/$id",
        )
    }

    private companion object {
        const val PAGE = 60
        /** Its clock counts ten-millionths of a second. */
        const val TICKS = 10_000L
        const val FIELDS = "ProviderIds,Overview,ProductionYear"
        fun itemType(type: String) = if (type == "series") "Series" else "Movie"

        /** By width as well, because wide films are cut short in height. */
        fun quality(width: Int?, height: Int?): String? {
            if (width == null || height == null || width <= 0) return null
            return listOf(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720, 854 to 480).firstOrNull { (w, h) -> width >= w * 95 / 100 || height >= h * 95 / 100 }?.let { "${it.second}p" } ?: "${height}p"
        }
    }
}

private val JSON = Json { ignoreUnknownKeys = true }
private fun json(text: String): JsonElement? = runCatching { JSON.parseToJsonElement(text) }.getOrNull()
private fun unreadable() = SourceException("The server sent something the app can't read.", Fault.UNREADABLE)
private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")
private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.rows(name: String) = (this[name] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
