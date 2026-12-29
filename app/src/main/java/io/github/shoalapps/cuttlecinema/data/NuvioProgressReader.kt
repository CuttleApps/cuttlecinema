package io.github.shoalapps.cuttlecinema.data

/** Turns Nuvio's record of what was watched into what this app keeps. */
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
}
