package io.github.shoalapps.cuttlecinema.torrent

/** Works out which file in a torrent to play. */
internal object TorrentFiles {
    data class Entry(val index: Int, val path: String, val size: Long)

    private val VIDEOS = setOf("mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "mts", "wmv", "flv", "mpg", "mpeg", "ogv", "ogm", "vob", "3gp", "divx", "rmvb")

    private fun video(e: Entry) = e.path.substringAfterLast('.', "").lowercase() in VIDEOS

    /** The one the add-on asked for, or the biggest video, which is what add-ons expect when they don't say. */
    fun choose(files: List<Entry>, index: Int?, name: String?): Int? {
        files.firstOrNull { it.index == index && video(it) }?.let { return it.index }
        if (name != null) files.firstOrNull { video(it) && it.path.substringAfterLast('/').equals(name.substringAfterLast('/'), true) }?.let { return it.index }
        return files.filter(::video).maxByOrNull { it.size }?.index
    }
}

/** The part of a file asked for by an HTTP "Range" header. */
internal object ByteRange {
    /** Null when there's no such part. The whole file when nothing, or something unknown, is asked for. */
    fun of(header: String?, size: Long): LongRange? {
        val text = header?.trim()?.takeIf { it.startsWith("bytes=") && ',' !in it }?.removePrefix("bytes=") ?: return 0 until size
        val from = text.substringBefore('-').toLongOrNull()
        val to = text.substringAfter('-', "").toLongOrNull()
        val range = when {
            from != null -> from..minOf(to ?: (size - 1), size - 1)
            to != null -> maxOf(0, size - to) until size
            else -> return 0 until size
        }
        return range.takeIf { !it.isEmpty() && it.first < size }
    }
}
