package io.github.shoalapps.cuttlecinema.player

import io.github.shoalapps.cuttlecinema.data.SubtitleLink
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A sound or subtitle track in what's playing, as mpv numbers them. */
data class Track(val id: Int, val kind: Kind, val label: String, val selected: Boolean, val language: String? = null, val forced: Boolean = false) {
    enum class Kind { VIDEO, AUDIO, SUBTITLES }
}

object Tracks {
    /** Reads mpv's "track-list" property, which it gives as JSON. */
    fun parse(text: String?): List<Track> {
        val list = runCatching { Json.parseToJsonElement(text.orEmpty()) }.getOrNull() as? JsonArray ?: return emptyList()
        return list.filterIsInstance<JsonObject>().mapNotNull { o ->
            fun value(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
            // Cover art counts as a video track, but nobody wants to watch it.
            if (value("albumart") == "true") return@mapNotNull null
            val kind = when (value("type")) {
                "video" -> Track.Kind.VIDEO
                "audio" -> Track.Kind.AUDIO
                "sub" -> Track.Kind.SUBTITLES
                else -> return@mapNotNull null
            }
            val id = value("id")?.toIntOrNull() ?: return@mapNotNull null
            val codec = value("codec")?.let(::codecName)
            val channels = value("demux-channel-count")?.toIntOrNull()?.let(::channelName)
            val label = listOfNotNull(
                value("lang")?.let(::languageName),
                value("title"),
                if (kind == Track.Kind.AUDIO) listOfNotNull(codec, channels).joinToString(" ").ifEmpty { null } else null,
                "Forced".takeIf { value("forced") == "true" },
            ).distinct().joinToString(" · ").ifEmpty { "Track $id" }
            Track(id, kind, label, value("selected") == "true", Languages.code(value("lang")), value("forced") == "true")
        }
    }

    sealed interface Add {
        /** The file has what was asked for, or the sound makes it unnecessary. */
        data object Nothing : Add
        data object NotYet : Add
        data class One(val link: SubtitleLink) : Add
    }

    fun subtitlesToAdd(tracks: List<Track>, links: List<SubtitleLink>, wishes: MpvEngine.Wishes): Add {
        val want = wishes.subtitles
        if (tracks.any { it.kind == Track.Kind.SUBTITLES && it.language == want && !it.forced }) return Add.Nothing
        if (wishes.mode == 1 && tracks.any { it.kind == Track.Kind.AUDIO && it.selected && it.language == want }) return Add.Nothing
        return links.firstOrNull { Languages.code(it.lang) == want }?.let { Add.One(it) } ?: Add.NotYet
    }

    /** "eng", "en" and "en-GB" as "English"; anything unknown as it was written. */
    fun languageName(code: String): String {
        val name = Locale.forLanguageTag(code.replace('_', '-')).getDisplayLanguage(Locale.getDefault())
        return if (name.isBlank() || name.equals(code, true)) code else name.replaceFirstChar { it.titlecase() }
    }

    private fun codecName(codec: String) = when (codec) {
        "eac3" -> "Dolby Digital Plus"
        "ac3" -> "Dolby Digital"
        "truehd" -> "Dolby TrueHD"
        "dts" -> "DTS"
        else -> codec.uppercase()
    }

    private fun channelName(count: Int) = when (count) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$count channels"
    }
}
