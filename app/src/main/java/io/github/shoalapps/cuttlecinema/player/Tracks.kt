package io.github.shoalapps.cuttlecinema.player

import io.github.shoalapps.cuttlecinema.data.Choice
import io.github.shoalapps.cuttlecinema.data.SubtitleLink
import io.github.shoalapps.cuttlecinema.data.TrackPick
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A sound or subtitle track in what's playing, as mpv numbers them. */
data class Track(val id: Int, val kind: Kind, val label: String, val selected: Boolean, val language: String? = null, val forced: Boolean = false,
    /** What the file calls it. */
    val name: String? = null,
    /** Added from outside the file. */
    val external: Boolean = false,
) {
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
            Track(id, kind, label, value("selected") == "true", Languages.code(value("lang")), value("forced") == "true", value("title"), value("external") == "true")
        }
    }

    /** What was picked for this show comes first, then the languages from the settings in their order. */
    fun wishes(choice: Choice?, sound: List<String>, subtitles: List<String>, mode: Int) = MpvEngine.Wishes(
        (listOf(choice?.sound?.language.orEmpty()) + sound).filter { it.isNotEmpty() }.distinct(),
        (listOf(choice?.subtitles?.language.orEmpty()) + subtitles).filter { it.isNotEmpty() }.distinct(),
        when { choice?.noSubtitles == true -> 2; choice?.subtitles != null -> 0; else -> mode },
        choice?.subtitles?.fromSource == true,
    )

    fun pick(track: Track) = TrackPick(track.language, track.name, track.forced, track.external)

    /**
     * The track most like [pick], which was picked in another file. The same language is a must, and then the
     * name says which it is where there are several, such as a dub and a commentary.
     */
    fun like(pick: TrackPick, tracks: List<Track>, kind: Track.Kind): Track? {
        val same = tracks.filter { it.kind == kind && !it.external && it.language == pick.language && it.forced == pick.forced }
        same.firstOrNull { it.name.equals(pick.name, true) }?.let { return it }
        // Without a language there's only the name to go by.
        if (pick.language == null) return null
        val words = words(pick.name)
        return same.maxByOrNull { t -> words(t.name).let { w -> (w intersect words).size * 10 - (w - words).size } }
    }

    private fun words(name: String?) = name.orEmpty().lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()

    sealed interface Add {
        /** The file has what was asked for, or the sound makes it unnecessary. */
        data object Nothing : Add
        data object NotYet : Add
        data class One(val link: SubtitleLink) : Add
    }

    /** [all] is true once every source has answered. Until then only the first language will do. */
    fun subtitlesToAdd(tracks: List<Track>, links: List<SubtitleLink>, wishes: MpvEngine.Wishes, all: Boolean = false): Add {
        val heard = tracks.firstOrNull { it.kind == Track.Kind.AUDIO && it.selected }?.language
        if (wishes.mode == 1 && heard != null && heard in wishes.subtitles) return Add.Nothing
        fun has(want: String) = tracks.any { it.kind == Track.Kind.SUBTITLES && !it.external && it.language == want && !it.forced }
        for (want in if (all) wishes.subtitles else wishes.subtitles.take(1)) {
            // The file's own do, unless a source's were picked last time.
            if (has(want) && (!wishes.fromSource || all && links.none { Languages.code(it.lang) == want })) return Add.Nothing
            links.firstOrNull { Languages.code(it.lang) == want }?.let { return Add.One(it) }
        }
        return if (all) Add.Nothing else Add.NotYet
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
