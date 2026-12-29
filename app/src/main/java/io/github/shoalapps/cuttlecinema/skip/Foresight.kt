package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip

/** Where an episode really begins, when what it opens with is to be skipped. */
data class Opening(
    /** Everything that's left out, in order. */
    val parts: List<Skip>,
    val endMs: Long,
    /** How long the episode was that this was learnt from. Another cut of it could begin elsewhere. */
    val lengthMs: Long?,
)

/** Knows before an episode is opened that it starts with something that would be skipped, so that part needn't be loaded. */
object Foresight {
    /** A studio's name or a moment of black before it doesn't matter. */
    private const val START_MS = 5_000L

    /**
     * [all] is what's remembered of the show and [timed] what people have shared. With [always] everything that
     * can be skipped is. Otherwise it's only an opening that's sure to have been on before.
     */
    fun opening(all: List<SoundRecord>, id: EpisodeId, timed: List<Skip>, always: Boolean): Opening? {
        val own = all.firstOrNull { it.episode == id.episode }
        val parts = mutableListOf<Skip>()
        var at = 0L
        var learnt = false
        while (parts.size < 2) {
            val next = listOf(Skip.Kind.RECAP, Skip.Kind.INTRO).filter { kind -> parts.none { it.kind == kind } }.firstNotNullOfOrNull { kind ->
                val mark = own?.marks?.firstOrNull { it.kind == kind }
                val skip = mark?.let { Skip(kind, it.startMs, it.endMs) } ?: timed.firstOrNull { it.kind == kind }
                val seen = mark != null && own.wasOn(mark.startMs, mark.endMs)
                skip?.takeIf { it.startMs in at - START_MS..at + START_MS && (it.endMs ?: 0) > at && (always || (kind == Skip.Kind.INTRO && seen)) }?.also { if (mark != null) learnt = true }
            } ?: break
            parts += next
            at = next.endMs!!
        }
        return if (parts.isEmpty()) null else Opening(parts, at, own?.durationMs?.takeIf { learnt })
    }

    /** Its sound has been gone through already, whatever came of it. */
    fun studied(all: List<SoundRecord>, id: EpisodeId) =
        all.any { r -> r.episode == id.episode && (r.marks.any { it.kind == Skip.Kind.INTRO } || r.stretches.any { it.kind == Skip.Kind.INTRO && it.whole }) }

    /** There's another episode to compare it with. */
    fun comparable(all: List<SoundRecord>, id: EpisodeId) = all.any { r -> r.episode != id.episode && r.stretches.any { it.kind == Skip.Kind.INTRO } }
}
