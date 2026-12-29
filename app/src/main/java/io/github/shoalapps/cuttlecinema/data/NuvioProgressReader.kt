package io.github.shoalapps.cuttlecinema.data

/** Turns Nuvio's record of what was watched into what this app keeps, and back. */
object NuvioProgressReader {
    /** Null when there's nothing to carry on with. */
    fun entry(p: NuvioProgress, title: Title, episodes: List<Episode>, today: String): Watching? {
        val finished = p.durationMs > 0 && p.positionMs >= p.durationMs * 9 / 10
        if (p.type == "movie") return if (finished || p.durationMs <= 0) null else Watching(title, null, "", p.positionMs, p.durationMs, p.at)
        val now = Episode(emptyList(), "", p.season ?: return null, p.episode ?: return null)
        if (!finished) return if (p.durationMs <= 0) null else Watching(title, now.key, now.label, p.positionMs, p.durationMs, p.at)
        val next = Episodes.after(now, episodes, today) ?: return null
        return Watching(title, next.key, next.label, 0, 0, p.at)
    }

    /**
     * What Nuvio would call this, or null when it can't know it: something that's only on a media server at home,
     * or an episode without a number. [library] is what's in the account, whose own ids come first.
     */
    fun record(p: Playback, library: List<Title>, servers: Set<String>, at: Long): NuvioProgress? {
        if (p.durationMs <= 0 || p.positionMs < 10_000 || p.title.type !in setOf("movie", "series")) return null
        val refs = p.title.refs.filter { it.source !in servers }
        val id = library.firstOrNull { it.sameAs(p.title) }?.refs?.first()?.id ?: p.title.imdb ?: refs.firstOrNull()?.id ?: return null
        val e = p.episode ?: return if (p.title.type == "movie") NuvioProgress(id, "movie", null, null, p.positionMs, p.durationMs, at, refs.firstOrNull { it.id == id }?.videoId ?: id) else null
        if (e.season == null || e.number == null) return null
        val video = e.refs.firstOrNull { r -> r.source !in servers && refs.any { it.source == r.source && it.id == id } }?.id ?: "$id:${e.season}:${e.number}"
        return NuvioProgress(id, "series", e.season, e.number, p.positionMs, p.durationMs, at, video)
    }

    /** What's still worth sending: not what was watched more recently somewhere else. */
    fun toSend(mine: List<NuvioProgress>, theirs: List<NuvioProgress>) = mine.filter { m -> theirs.none { it.sameAs(m) && it.at >= m.at } }
}
