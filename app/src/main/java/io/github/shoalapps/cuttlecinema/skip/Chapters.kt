package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** What a file's own chapters say about it. They were made for that very file, so nothing is more exact. */
object Chapters {
    data class Chapter(val name: String, val startMs: Long)

    /** Reads mpv's "chapter-list" property, which it gives as JSON. */
    fun parse(text: String?): List<Chapter> {
        val list = runCatching { Json.parseToJsonElement(text.orEmpty()) }.getOrNull() as? JsonArray ?: return emptyList()
        return list.filterIsInstance<JsonObject>().mapNotNull { o ->
            val at = (o["time"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            Chapter((o["title"] as? JsonPrimitive)?.content.orEmpty().trim(), (at * 1000).toLong().coerceAtLeast(0))
        }.sortedBy { it.startMs }
    }

    fun skips(chapters: List<Chapter>, durationMs: Long): List<Skip> {
        val found = chapters.mapIndexedNotNull { i, chapter ->
            val kind = kind(chapter.name) ?: return@mapIndexedNotNull null
            val end = chapters.getOrNull(i + 1)?.startMs ?: durationMs.takeIf { it > 0 }
            val length = (end ?: return@mapIndexedNotNull null) - chapter.startMs
            // "Intro" can also be what someone calls the whole first act.
            val most = if (kind == Skip.Kind.CREDITS) 20 * 60_000L else 5 * 60_000L
            // An opening doesn't come at the end. Some files have a song there with the same name.
            if (length !in 5_000..most || (kind == Skip.Kind.INTRO && chapter.startMs > durationMs * 2 / 3)) return@mapIndexedNotNull null
            Skip(kind, chapter.startMs, if (kind == Skip.Kind.CREDITS && end >= durationMs - 1_000) null else end)
        }
        // One of each: the first opening, and the last credits.
        return listOfNotNull(
            found.firstOrNull { it.kind == Skip.Kind.RECAP },
            found.firstOrNull { it.kind == Skip.Kind.INTRO },
            found.lastOrNull { it.kind == Skip.Kind.CREDITS },
        )
    }

    private fun kind(name: String): Skip.Kind? = when {
        RECAP.matches(name) -> Skip.Kind.RECAP
        INTRO.matches(name) -> Skip.Kind.INTRO
        CREDITS.matches(name) -> Skip.Kind.CREDITS
        else -> null
    }

    private fun named(words: String) = Regex("(?:the )?(?:$words)(?: ?#?\\d{1,3}[a-z]?)?(?: ?[-:~(\"“].*)?", RegexOption.IGNORE_CASE)
    private val RECAP = named("recap|previously(?: on.*)?|last time(?: on.*)?|story so far")
    private val INTRO = named("op|ncop|opening(?: (?:theme|song|credits|titles?|sequence|animation))?|intro(?:duction)?|(?:main |opening )?title sequence|main titles?|theme song")
    private val CREDITS = named("ed|nced|ending(?: (?:theme|song|credits|sequence|animation))?|outro|(?:end |closing |final )?credits|closing(?: theme| song)?|end titles?")
}
