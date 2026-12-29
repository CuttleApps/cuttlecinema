package io.github.shoalapps.cuttlecinema.data

import java.net.URI
import java.net.URLEncoder

/** Turns whatever someone pastes into an add-on's address. */
object AddonLink {
    /**
     * The add-on's address without "/manifest.json" but with anything after a question mark, or null when [pasted] isn't a link.
     * Takes manifest links, stremio:// install links, "configure" pages and bare addresses.
     */
    fun base(pasted: String): String? {
        val text = pasted.trim().takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) } ?: return null
        val scheme = text.substringBefore("://", "").lowercase()
        val rest = if (scheme.isEmpty()) text else text.substringAfter("://")
        val web = when (scheme) {
            "", "stremio", "https" -> "https"
            "http" -> "http"
            else -> return null
        }
        val address = rest.substringBefore('#').substringBefore('?').trimEnd('/')
        val path = address.removeSuffix("/manifest.json").removeSuffix("/configure").trimEnd('/')
        // Some add-ons keep their key after the question mark, and expect it on every request.
        val query = rest.substringBefore('#').substringAfter('?', "").takeIf { it.isNotEmpty() && address.endsWith("/manifest.json") }
        val host = path.substringBefore('/')
        // "localhost" is fine with a scheme or port, but a lone word is more likely a mistake.
        if (host.isEmpty() || (scheme.isEmpty() && '.' !in host && ':' !in host)) return null
        val base = "$web://$path" + query?.let { "?$it" }.orEmpty()
        return base.takeIf { runCatching { URI("$web://$host").host }.getOrNull() != null }
    }

    /** What's safe to show on screen: the rest of the link can hold keys and passwords. */
    fun host(base: String): String = base.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')

    /** [path] under the add-on's address, with the address's own query put back at the end. */
    fun at(base: String, path: String): String {
        val query = base.substringAfter('?', "")
        return base.substringBefore('?') + "/" + path + if (query.isEmpty()) "" else "?$query"
    }

    fun request(base: String, resource: String, type: String, id: String, extra: List<Pair<String, String>> = emptyList()): String {
        val more = if (extra.isEmpty()) "" else "/" + extra.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        return at(base, "${encode(resource)}/${encode(type)}/${encode(id)}$more.json")
    }

    /** Like JavaScript's encodeURIComponent, which add-ons are written against. */
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        .replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")
}
