package io.github.shoalapps.cuttlecinema.data

/**
 * Somewhere films and shows come from. The screens only know about this, never about what's behind
 * it: Stremio and Nuvio add-ons are the first kind ([AddonSource]), and Jellyfin, Emby and Silo fit
 * in here later.
 *
 * Anything that asks the network throws [SourceException] with words to show when it can't answer.
 */
interface Source {
    /** Never changes for as long as the source is set up. Not for showing: it can hold the user's keys. */
    val key: String
    val name: String
    val logo: String?
    /** Who answers, such as "example.com". Safe to show. */
    val place: String
    /** What it's for, in a sentence. */
    val summary: String
    /** The same for the error log, so only in the app's own words. */
    val abilities: List<String>
    /** Has streams for something, though maybe not for everything. */
    val hasStreams: Boolean
    /** What it has to browse. Each one is a row on Home. */
    val categories: List<Category>
    val canSearch: Boolean

    /** One page of a category, starting after the first [skip] titles. */
    suspend fun titles(category: Category, genre: String? = null, skip: Int = 0): List<Title>

    suspend fun search(query: String): List<Title>

    /**
     * What [details] would ask for, or null when this source has none for [title]. A title can
     * become better known while its page is open, and a different answer here means it's worth asking again.
     */
    fun detailsKey(title: Title): String?
    suspend fun details(title: Title): TitlePage?

    /** The same, for [versions]. */
    fun versionsKey(title: Title, episode: Episode?): String?
    /**
     * Has streams for this kind of title but can't ask for this one, because it only takes ids that
     * nobody gave. What it takes, for the error log, or null when that isn't what's wrong.
     */
    fun missingIds(title: Title, episode: Episode?): List<String>? = null
    suspend fun versions(title: Title, episode: Episode?): List<Version>

    /** Subtitles kept apart from the versions themselves. */
    suspend fun subtitles(title: Title, episode: Episode?, playing: Version): List<SubtitleLink> = emptyList()

    /** Called when one of its own [Version]s is about to play. Gives the link to play. */
    suspend fun start(version: Version): String = version.url

    /** Where you got to with things watched elsewhere, for sources that keep track. */
    suspend fun watching(): List<Watching> = emptyList()

    /** Marks its own episodes as watched or not, for sources that keep track. */
    suspend fun mark(title: Title, episodes: List<Episode>, watched: Boolean) {}

    /** Tells it how far you are in one of its own [Version]s. */
    suspend fun report(playback: Playback) {}
}

/** How far something has been watched, to tell whoever keeps track. */
data class Playback(
    val title: Title, val episode: Episode?, val source: Source?, val version: Version,
    val positionMs: Long, val durationMs: Long, val paused: Boolean, val stage: Stage,
) {
    enum class Stage { STARTED, GOING, STOPPED }
}

/** Something wrong with a source, in words for the person adding or using it. */
class SourceException(message: String, val fault: Fault, val code: Int? = null) : Exception(message)

data class Category(
    val id: String,
    /** "movie", "series", or a kind of the source's own. */
    val type: String,
    val name: String,
    val genres: List<String> = emptyList(),
    /** Has more pages after the first. */
    val paged: Boolean = false,
    /** Has no list of everything, so it starts on the first of its [genres]. */
    val needsGenre: Boolean = false,
) {
    val key get() = "$type|$id"
}

/** A source as it's set up in the app: its place in the list, and what to leave out of Home. */
data class SourceEntry(val source: Source, val hidden: Set<String>) {
    val shown get() = source.categories.filter { it.key !in hidden }
}
