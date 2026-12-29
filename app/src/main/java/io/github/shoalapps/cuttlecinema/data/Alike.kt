package io.github.shoalapps.cuttlecinema.data

/** Finds the version of the next episode that's most like the one being watched. */
object Alike {
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val EPISODE = Regex("s?\\d{1,2}[ex]\\d{1,3}|e?\\d{1,3}", RegexOption.IGNORE_CASE)

    fun pick(playing: Version, from: List<Version>): Version? = from.maxByOrNull { score(playing, it) }

    private fun score(a: Version, b: Version): Double {
        // The add-on's own word for "the same kind of file as the last one".
        var score = if (a.group != null && a.group == b.group) 4.0 else 0.0
        if (a.torrent == b.torrent) score += 1
        if (a.name == b.name) score += 1
        val x = words(a); val y = words(b)
        if (x.isNotEmpty() || y.isNotEmpty()) score += 2.0 * x.intersect(y).size / x.union(y).size
        return score
    }

    /** Quality, language and who made it stay the same from one episode to the next. Its number doesn't. */
    private fun words(v: Version) = WORD.findAll("${v.name} ${v.detail} ${v.filename.orEmpty()}").map { it.value.lowercase() }.filterNot(EPISODE::matches).toSet()
}
