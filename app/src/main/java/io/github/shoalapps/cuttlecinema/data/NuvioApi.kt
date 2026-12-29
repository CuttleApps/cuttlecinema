package io.github.shoalapps.cuttlecinema.data

import io.github.shoalapps.cuttlecinema.player.Languages
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What proves who's signed in. [refresh] works once, and gives the next pair. */
@Serializable
data class NuvioSession(val access: String, val refresh: String, val endsAt: Long)

data class NuvioProfile(val index: Int, val name: String, val sharesAddons: Boolean, val locked: Boolean)
/** What Nuvio's settings say about languages. Null is for what they don't say. */
data class NuvioLanguages(val sound: String? = null, val soundSecond: String? = null, val subtitles: String? = null, val subtitleSecond: String? = null, val noSubtitles: Boolean = false)
data class NuvioAddon(val url: String, val enabled: Boolean)
@Serializable
data class NuvioProgress(val contentId: String, val type: String, val season: Int?, val episode: Int?, val positionMs: Long, val durationMs: Long, val at: Long, val videoId: String = "") {
    fun sameAs(o: NuvioProgress) = contentId == o.contentId && season == o.season && episode == o.episode
}

/**
 * Nuvio's own interface for other apps, as its guide describes it (nuvio.tv/docs/server-api). It only reads,
 * apart from [push] and [pushHistory]. Several of its calls replace a whole list and delete what's left out, so those must never be added.
 */
class NuvioApi(http: OkHttpClient, private val now: () -> Long = System::currentTimeMillis) {
    private val http = http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    /** Changed only by tests. */
    var base = "https://api.nuvio.tv"

    /** The password goes to Nuvio here and nowhere else, and isn't kept. */
    suspend fun signIn(email: String, password: String): NuvioSession =
        session(call("/auth/v1/token?grant_type=password", null, buildJsonObject { put("email", email); put("password", password) }, signingIn = true))

    suspend fun refresh(old: NuvioSession): NuvioSession =
        session(call("/auth/v1/token?grant_type=refresh_token", null, buildJsonObject { put("refresh_token", old.refresh) }))

    suspend fun signOut(session: NuvioSession) { call("/auth/v1/logout", session, JsonObject(emptyMap())) }

    suspend fun profiles(session: NuvioSession): List<NuvioProfile> = rows(rpc("sync_pull_profiles", session)).mapNotNull { o ->
        NuvioProfile(o.long("profile_index")?.toInt() ?: return@mapNotNull null, o.text("name") ?: "Profile", o.text("uses_primary_addons") == "true", o.text("pin_enabled") == "true")
    }.sortedBy { it.index }

    suspend fun addons(session: NuvioSession, profile: Int): List<NuvioAddon> =
        rows(call("/rest/v1/addons?select=*&profile_id=eq.$profile&order=sort_order", session, null)).mapNotNull { o -> o.text("url")?.let { NuvioAddon(it, o.text("enabled") != "false") } }

    suspend fun library(session: NuvioSession, profile: Int): List<Title> {
        val all = mutableListOf<Title>()
        // A stop, in case it never sends a short page.
        for (page in 0 until 20) {
            val rows = rows(rpc("sync_pull_library", session) { put("p_profile_id", profile); put("p_limit", PAGE); put("p_offset", page * PAGE) })
            all += rows.mapNotNull(::title)
            if (rows.size < PAGE) break
        }
        return all
    }

    /** Newest first. With [since], only what has been watched after it. */
    suspend fun progress(session: NuvioSession, profile: Int, since: Long?): List<NuvioProgress> =
        rows(rpc("sync_pull_watch_progress", session) { put("p_profile_id", profile); if (since != null) put("p_since_last_watched", since); put("p_limit", 200) }).mapNotNull { o ->
            NuvioProgress(
                o.text("content_id") ?: return@mapNotNull null, o.text("content_type") ?: return@mapNotNull null,
                o.long("season")?.toInt(), o.long("episode")?.toInt(), o.long("position") ?: 0, o.long("duration") ?: 0, o.long("last_watched") ?: 0,
            )
        }.sortedByDescending { it.at }

    /** Adds where you got to, or moves it on. Nuvio leaves everything else as it is, and counts something as watched by itself. */
    suspend fun push(session: NuvioSession, profile: Int, entries: List<NuvioProgress>) {
        rpc("sync_push_watch_progress", session) {
            put("p_profile_id", profile)
            put("p_entries", JsonArray(entries.map { e ->
                buildJsonObject {
                    put("content_id", e.contentId); put("content_type", e.type); put("video_id", e.videoId)
                    if (e.season != null && e.episode != null) { put("season", e.season); put("episode", e.episode) }
                    put("position", e.positionMs); put("duration", e.durationMs); put("last_watched", e.at)
                }
            }))
        }
    }

    /** Episodes that have been watched, newest first, as far back as [since]. */
    suspend fun history(session: NuvioSession, profile: Int, since: Long): List<NuvioSeen> {
        val all = mutableListOf<NuvioSeen>()
        // A stop, in case it never sends a short page.
        for (page in 1..40) {
            val rows = rows(rpc("sync_pull_watched_items", session) { put("p_profile_id", profile); put("p_page", page); put("p_page_size", PAGE) })
            all += rows.filter { it.text("content_type") == "series" }.mapNotNull { o ->
                NuvioSeen(o.text("content_id") ?: return@mapNotNull null, o.long("season")?.toInt() ?: return@mapNotNull null, o.long("episode")?.toInt() ?: return@mapNotNull null, o.long("watched_at") ?: 0)
            }
            if (rows.size < PAGE || rows.any { (it.long("watched_at") ?: 0) < since }) break
        }
        return all.filter { it.at >= since }
    }

    /** Adds to what has been watched. Nuvio leaves everything else as it is. */
    suspend fun pushHistory(session: NuvioSession, profile: Int, episodes: List<NuvioSeen>) {
        rpc("sync_push_watched_items", session) {
            put("p_profile_id", profile)
            put("p_items", JsonArray(episodes.map { e ->
                buildJsonObject { put("content_id", e.contentId); put("content_type", "series"); put("title", e.title); put("season", e.season); put("episode", e.episode); put("watched_at", e.at) }
            }))
        }
    }

    /** The languages for sound and subtitles, as far as they can be told. The TV app's settings first, then the phone's. */
    suspend fun languages(session: NuvioSession, profile: Int): NuvioLanguages {
        suspend fun on(platform: String) =
            languagesIn(rows(rpc("sync_pull_profile_settings_blob", session) { put("p_profile_id", profile); put("p_platform", platform) }).firstOrNull()?.get("settings_json"))
        return on("tv").takeIf { it != NuvioLanguages() } ?: on("mobile")
    }

    // ---------------- Asking ----------------

    private suspend fun rpc(name: String, session: NuvioSession, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
        call("/rest/v1/rpc/$name", session, buildJsonObject(body))

    private suspend fun call(path: String, session: NuvioSession?, body: JsonObject?, signingIn: Boolean = false): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(base + path).header("apikey", KEY).header("User-Agent", "CuttleCinema")
        if (session != null) request.header("Authorization", "Bearer ${session.access}")
        if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        try {
            http.newCall(request.build()).execute().use { answer ->
                if (answer.isSuccessful) return@withContext answer.body!!.string()
                throw SourceException(
                    when {
                        signingIn && answer.code in listOf(400, 401, 403, 422) -> "Nuvio didn't accept that email and password."
                        answer.code == 429 -> "Nuvio has had too many requests. Try again in a while."
                        answer.code >= 500 -> "Nuvio is having trouble (${answer.code}). Try again later."
                        else -> "Nuvio answered with an error (${answer.code})."
                    },
                    Fault.ERROR_CODE, answer.code,
                )
            }
        } catch (e: IOException) {
            throw SourceException("Couldn't reach Nuvio. Check your connection.", Fault.CUT_OFF)
        }
    }

    private fun session(text: String): NuvioSession {
        val o = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        val access = o?.text("access_token"); val refresh = o?.text("refresh_token")
        if (o == null || access == null || refresh == null) throw SourceException("Nuvio sent something the app can't read.", Fault.UNREADABLE)
        return NuvioSession(access, refresh, now() + (o.long("expires_in") ?: 3600) * 1000)
    }

    private fun rows(text: String): List<JsonObject> =
        (runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray)?.filterIsInstance<JsonObject>()
            ?: throw SourceException("Nuvio sent something the app can't read.", Fault.UNREADABLE)

    companion object {
        /** Where titles from Nuvio's own lists are noted as coming from. */
        const val SOURCE = "nuvio"
        /** Nuvio prints this in its guide for every app to use. It isn't a secret. */
        private const val KEY = "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN"
        private const val PAGE = 500
        private val IMDB = Regex("tt\\d+")

        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
        private fun JsonObject.long(key: String) = text(key)?.toDoubleOrNull()?.toLong()

        private fun title(o: JsonObject): Title? {
            val id = o.text("content_id") ?: return null
            return Title(
                type = o.text("content_type") ?: return null,
                name = o.text("name") ?: return null,
                refs = listOf(Ref(o.text("addon_base_url")?.let(AddonLink::base) ?: SOURCE, id)),
                imdb = id.takeIf(IMDB::matches),
                poster = AddonParser.web(o.text("poster")),
                background = AddonParser.web(o.text("background")),
                description = o.text("description"),
                releaseInfo = o.text("release_info"),
                rating = o.text("imdb_rating"),
                genres = (o["genres"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
            )
        }

        /**
         * Nuvio's guide says any names can be used for settings, so this looks for ones that say "audio" or
         * "subtitle" and "language", and only believes values that are languages or that turn them off.
         */
        internal fun languagesIn(settings: JsonElement?): NuvioLanguages {
            val found = mutableListOf<Pair<String, String>>()
            fun look(at: JsonElement?, path: String) {
                when (at) {
                    is JsonObject -> at.forEach { (k, v) -> look(v, "$path.${k.lowercase()}") }
                    is JsonArray -> look(at.firstOrNull(), path)
                    is JsonPrimitive -> if (at.isString) found += path to at.content.trim()
                    else -> Unit
                }
            }
            look(settings, "")
            fun values(second: Boolean, vararg words: String) = found.filter { (path, _) ->
                words.any(path::contains) && "lang" in path && second == ("second" in path || "fallback" in path)
            }.map { it.second }
            fun language(values: List<String>) = values.firstNotNullOfOrNull { v ->
                if (v.lowercase() in setOf("device", "system")) Languages.code(Locale.getDefault().language) else Languages.code(v)
            }
            val subtitles = values(false, "subtitle", "caption")
            return NuvioLanguages(
                language(values(false, "audio", "sound")), language(values(true, "audio", "sound")),
                language(subtitles), language(values(true, "subtitle", "caption")),
                noSubtitles = subtitles.firstOrNull()?.lowercase() in setOf("none", "off", "disabled"),
            )
        }
    }
}
