package io.github.shoalapps.cuttlecinema.data

import kotlinx.serialization.Serializable

/** A sound or subtitle track that was picked by hand, described well enough to find its like in another file. */
@Serializable
data class TrackPick(
    /** A two-letter code, or null when the file didn't say. */
    val language: String? = null,
    /** What the file calls it, such as "Commentary". */
    val name: String? = null,
    val forced: Boolean = false,
    /** Subtitles from a source rather than from the file. */
    val fromSource: Boolean = false,
)

/** What was picked for a show or film. Null is for what was left alone. */
@Serializable
data class Choice(val title: Title, val sound: TrackPick? = null, val subtitles: TrackPick? = null, val noSubtitles: Boolean = false)

object Choices {
    private const val KEEP = 200

    fun of(list: List<Choice>, title: Title): Choice? = list.firstOrNull { it.title.sameAs(title) }

    fun update(list: List<Choice>, title: Title, change: (Choice) -> Choice): List<Choice> {
        // Only what it takes to know it again.
        val slim = Title(title.type, title.name, title.refs, title.imdb, title.linkedImdb)
        val next = change(of(list, title) ?: Choice(slim)).copy(title = slim)
        return (listOf(next) + list.filterNot { it.title.sameAs(title) }).take(KEEP)
    }
}
