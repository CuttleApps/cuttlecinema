package io.github.shoalapps.cuttlecinema.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** A part that people often jump over. [endMs] is null when it lasts until the end. */
data class Skip(val kind: Kind, val startMs: Long, val endMs: Long?) {
    enum class Kind(val label: String, /** Undoes it. */ val back: String) {
        RECAP("Skip recap", "Watch recap"), INTRO("Skip intro", "Watch intro"), CREDITS("Skip credits", "Watch credits")
    }

    /** It runs to the end of the video, give or take a few seconds. */
    fun toEnd(durationMs: Long) = endMs == null || (durationMs > 0 && endMs >= durationMs - 10_000)

    /** Not in its last second, when there's nothing left to skip. */
    fun covers(positionMs: Long) = positionMs >= startMs && (endMs == null || positionMs < endMs - 1_000)
}

/**
 * When intros, recaps and credits are, from IntroDB (introdb.app). People time them there, anyone can
 * read them without an account or a key, and its terms allow players to use them. It's asked only when
 * something is played, and only gets the IMDb id, season and episode.
 */
class SkipTimes(private val client: AddonClient, private val log: ErrorLog) {
    /** Changed only by tests. */
    var base = "https://api.introdb.app"
    private val known = HashMap<String, List<Skip>>()

    /** What to ask, or null when it's something IntroDB can't look up. */
    fun question(title: Title, episode: Episode?): String? {
        val id = title.imdb?.takeIf { it.matches(IMDB) } ?: return null
        // Cut again by its fans, so the times of the show it was made from would be wrong.
        if (RECUT.containsMatchIn(title.name)) return null
        if (episode == null) return if (title.type == "movie") "imdb_id=$id&is_movie=true" else null
        val season = episode.season?.takeIf { it > 0 } ?: return null
        val number = episode.number?.takeIf { it > 0 } ?: return null
        return "imdb_id=$id&season=$season&episode=$number"
    }

    /** Empty when nobody has timed it, or when IntroDB can't be reached: the video plays all the same. */
    suspend fun find(question: String, type: String): List<Skip> {
        known[question]?.let { return it }
        return try {
            parse(client.get("$base/segments?$question")).also { known[question] = it }
        } catch (e: SourceException) {
            // Nobody has timed it, which won't change while it's on.
            if (e.code == 404) known[question] = emptyList() else log.failed(null, Step.SKIPS, type, e.fault, e.code)
            emptyList()
        }
    }

    companion object {
        private val IMDB = Regex("tt\\d{7,8}")
        private val RECUT = Regex("\\bpace\\b|\\bfan[ -]?(edit|cut)|\\bre-?cut\\b|\\babridged\\b", RegexOption.IGNORE_CASE)

        fun parse(text: String): List<Skip> {
            val root = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
                ?: throw SourceException("The skip times couldn't be read.", Fault.UNREADABLE)
            val credits = part(root["outro"], Skip.Kind.CREDITS)
            // Straight to the scene after a film's credits, if there is one.
            val scene = part(root["post_credits"], Skip.Kind.CREDITS)?.startMs
            return listOfNotNull(
                part(root["recap"], Skip.Kind.RECAP),
                part(root["intro"], Skip.Kind.INTRO),
                if (credits != null && scene != null && scene > credits.startMs) credits.copy(endMs = scene) else credits,
            )
        }

        private fun part(from: JsonElement?, kind: Skip.Kind): Skip? {
            val o = from as? JsonObject ?: return null
            fun ms(name: String) = (o[name] as? JsonPrimitive)?.doubleOrNull?.toLong()
            val end = ms("end_ms")
            // Only credits can go on until the end. Anything too short to be worth a button is left out.
            if (end == null && kind != Skip.Kind.CREDITS) return null
            val start = ms("start_ms") ?: if (kind == Skip.Kind.CREDITS) return null else 0
            return Skip(kind, start, end).takeIf { start >= 0 && (end == null || end - start >= 3_000) }
        }
    }
}
