package io.github.shoalapps.cuttlecinema.data

import kotlinx.serialization.Serializable

/** Whether an episode has been watched, and since when that's so. "Not watched" is noted too, so an older "watched" from elsewhere doesn't undo it. */
@Serializable
data class SeenMark(val on: Boolean, val at: Long)

/** The marks of one show, by [Episode.key]. */
@Serializable
data class SeenShow(val title: Title, val marks: Map<String, SeenMark>) {
    /** Nuvio's history has a show's id without saying which add-on it's from. */
    fun isFor(other: Title) = title.sameAs(other) || (title.type == other.type &&
        title.refs.any { a -> other.refs.any { b -> a.id == b.id && (a.source == NuvioApi.SOURCE || b.source == NuvioApi.SOURCE) } })
}

/** An episode in Nuvio's watch history. */
@Serializable
data class NuvioSeen(val contentId: String, val season: Int, val episode: Int, val at: Long, val title: String = "") {
    val key get() = "$season:$episode"
}

object SeenList {
    private const val KEEP = 1_000

    fun marks(list: List<SeenShow>, title: Title): Map<String, SeenMark> =
        list.filter { it.isFor(title) }.fold(emptyMap()) { all, show -> later(all, show.marks) }

    fun watched(list: List<SeenShow>, title: Title): Set<String> = marks(list, title).filterValues { it.on }.keys

    /** Puts [new] with what's known. For an episode that's in both, the later one stays. */
    fun merge(list: List<SeenShow>, title: Title, new: Map<String, SeenMark>): List<SeenShow> {
        if (new.isEmpty()) return list
        val (same, others) = list.partition { it.isFor(title) }
        val slim = Title(title.type, title.name, title.refs, title.imdb, title.linkedImdb)
        val known = same.fold(slim) { a, b -> Merge.titles(a, b.title) }
        return (listOf(SeenShow(known, later(same.fold(emptyMap()) { all, show -> later(all, show.marks) }, new))) + others).take(KEEP)
    }

    private fun later(a: Map<String, SeenMark>, b: Map<String, SeenMark>) = a + b.filter { (key, mark) -> a[key].let { it == null || it.at < mark.at } }

    /** The first one after [last] that hasn't been watched and is out. */
    fun next(last: Episode, all: List<Episode>, watched: Set<String>, today: String): Episode? {
        var now = last
        while (true) {
            now = Episodes.after(now, all, today) ?: return null
            if (now.key !in watched) return now
        }
    }

    /** What can be marked as watched: everything that's out. */
    fun out(episodes: List<Episode>, today: String) = episodes.filter { it.released == null || it.released <= today }

    /** Everything that comes before [episode]. Specials don't belong anywhere in the order, so they're left out. */
    fun before(episode: Episode, all: List<Episode>, today: String): List<Episode> =
        if (episode.season == 0) emptyList() else out(all.takeWhile { it.key != episode.key }, today).filter { it.season != 0 }
}
