package io.github.shoalapps.cuttlecinema.data

/** Makes one title out of what several sources know about it. */
object Merge {
    /** [first] wins wherever both have something, and [second] fills the gaps. */
    fun titles(first: Title, second: Title) = first.copy(
        refs = refs(first.refs, second.refs),
        imdb = first.imdb ?: second.imdb,
        linkedImdb = first.linkedImdb ?: second.linkedImdb,
        poster = first.poster ?: second.poster,
        background = first.background ?: second.background,
        logo = first.logo ?: second.logo,
        description = first.description ?: second.description,
        releaseInfo = first.releaseInfo ?: second.releaseInfo,
        runtime = first.runtime ?: second.runtime,
        rating = first.rating ?: second.rating,
        genres = first.genres.ifEmpty { second.genres },
        cast = first.cast.ifEmpty { second.cast },
        directors = first.directors.ifEmpty { second.directors },
    )

    private fun refs(first: List<Ref>, second: List<Ref>): List<Ref> {
        val byId = LinkedHashMap<Pair<String, String>, Ref>()
        (first + second).forEach { r ->
            val known = byId[r.source to r.id]
            byId[r.source to r.id] = known?.copy(videoId = known.videoId ?: r.videoId) ?: r
        }
        return byId.values.toList()
    }

    /** One entry for each title, in the order they first appear. */
    fun list(all: List<Title>): List<Title> {
        val titles = editions(all)
        val merged = mutableListOf<Title>()
        val byImdb = HashMap<Pair<String, String>, Int>()
        val byRef = HashMap<Triple<String, String, String>, Int>()
        titles.forEach { t ->
            val at = t.imdb?.let { byImdb[t.type to it] }
                ?.takeIf { merged[it].sameAs(t) }
                ?: t.refs.firstNotNullOfOrNull { byRef[Triple(t.type, it.source, it.id)] }?.takeIf { merged[it].sameAs(t) }
            val index = if (at == null) { merged += t; merged.lastIndex } else { merged[at] = titles(merged[at], t); at }
            merged[index].imdb?.let { byImdb[t.type to it] = index }
            merged[index].refs.forEach { byRef[Triple(t.type, it.source, it.id)] = index }
        }
        return merged
    }

    /**
     * When one source lists several titles under one IMDb id, they're versions of it, such as another cut
     * or a dub. The id then can't tell which is which, so it's kept only as a link.
     */
    private fun editions(all: List<Title>): List<Title> {
        val ids = HashMap<Triple<String, String, String>, MutableSet<String>>()
        all.forEach { t -> (t.imdb ?: t.linkedImdb)?.let { imdb -> t.refs.forEach { ids.getOrPut(Triple(t.type, imdb, it.source), ::mutableSetOf) += it.id } } }
        return all.map { t ->
            val imdb = t.imdb
            // The one that has the IMDb id as its own is the real thing.
            if (imdb == null || t.refs.any { it.id == imdb } || t.refs.none { ids[Triple(t.type, imdb, it.source)]!!.size > 1 }) t
            else t.copy(imdb = null, linkedImdb = imdb)
        }
    }

    fun pages(first: TitlePage, second: TitlePage): TitlePage =
        TitlePage(titles(first.title, second.title), sorted(episodes(first.episodes + second.episodes)))

    /** Episodes are the same when their season and number are: the title is already known to match. */
    fun episodes(all: List<Episode>): List<Episode> {
        val merged = LinkedHashMap<String, Episode>()
        all.forEach { e ->
            val known = merged[e.key]
            merged[e.key] = if (known == null) e else known.copy(
                refs = refs(known.refs, e.refs),
                thumbnail = known.thumbnail ?: e.thumbnail,
                overview = known.overview ?: e.overview,
                released = known.released ?: e.released,
                versions = known.versions + e.versions,
                watchedAt = listOfNotNull(known.watchedAt, e.watchedAt).maxOrNull(),
            )
        }
        return merged.values.toList()
    }

    /** Specials (season 0) go last, as every other app has them. */
    fun sorted(episodes: List<Episode>) = episodes.sortedWith(
        compareBy({ e -> e.season?.let { if (it == 0) Int.MAX_VALUE else it } ?: 0 }, { it.number ?: 0 }),
    )
}
