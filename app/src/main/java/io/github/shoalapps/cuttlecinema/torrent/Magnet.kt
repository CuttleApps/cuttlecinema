package io.github.shoalapps.cuttlecinema.torrent

import java.net.URLEncoder

/** Makes the link a torrent is found by out of what an add-on sends. */
object Magnet {
    private val HASH = Regex("[0-9a-fA-F]{40}|[A-Za-z2-7]{32}")
    private val IN_LINK = Regex("(?i)[?&]xt=urn:btih:($HASH)(?=&|$)")

    fun of(hash: String, sources: List<String>): String? {
        if (!hash.matches(HASH)) return null
        val trackers = sources.map { it.removePrefix("tracker:") }.filter(::tracker).distinct().take(40)
        return "magnet:?xt=urn:btih:$hash" + trackers.joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
    }

    /** A magnet link as an add-on wrote it, if it's one that can be used. */
    fun link(url: String): String? = url.takeIf { it.startsWith("magnet:?", true) && IN_LINK.containsMatchIn(it) && it.none { c -> c.isISOControl() || c == ' ' } }

    private fun tracker(url: String) = listOf("udp://", "http://", "https://").any { url.startsWith(it, true) } && url.none { it.isISOControl() || it == ' ' }
}
