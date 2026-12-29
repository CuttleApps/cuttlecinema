package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip

/**
 * Looks for what an episode has in common with [earlier] ones while its sound comes in. The same sound at the
 * start of two episodes is an opening, and at the end it's an ending. When [known] says where it is already,
 * all that's left to find out is whether it has been on before.
 */
class SoundHunt(private val kind: Skip.Kind, private val startMs: Long, earlier: List<SoundRecord>, private val known: Mark? = null) {
    private class Other(val record: SoundRecord, val stretch: Stretch)

    private val others = earlier.flatMap { r -> r.stretches.filter { it.kind == kind }.map { Other(r, it) } }.toMutableList()
    private var list = IntArray(4096)
    private var size = 0
    private var at = 0

    val prints: IntArray get() = list.copyOf(size)
    @Volatile var found: Mark? = known; private set
    /** Whether it has been on before. Null while that isn't known. */
    @Volatile var seen: Boolean? = if (known != null && earlier.isEmpty()) false else null; private set
    val settled get() = found != null && seen != null

    fun add(print: Int) {
        if (size == list.size) list = list.copyOf(size * 2)
        list[size++] = print
    }

    /** [ended] says nothing more is coming. */
    fun look(ended: Boolean) {
        while (!settled && at + Alikeness.PROBE <= size) {
            val same = others.mapNotNull { o -> Alikeness.find(list, size, at, o.stretch.prints)?.let { o to it } }
            if (known != null) {
                // The first seconds can be the same in two different openings, so that isn't enough.
                val enough = if (ended) minOf(ENOUGH, size * 3 / 5) else ENOUGH
                if (same.any { (o, m) -> m.length >= enough && wasOn(o, m) }) seen = true
            } else {
                // It goes on as far as the sound that's here, so where it ends isn't known yet.
                if (!ended && same.any { (_, m) -> m.mine + m.length + BEYOND > size }) return
                // Nearly all of it is the same, so it's another copy of the same episode.
                same.filter { (_, m) -> m.length > LONGEST }.forEach { (o, _) -> others.remove(o) }
                val good = same.filter { (_, m) -> m.length in SHORTEST..LONGEST }
                if (good.isNotEmpty()) {
                    val best = good.maxBy { (_, m) -> m.length }.second
                    found = Mark(kind, startMs + SoundPrints.toMs(best.mine), startMs + SoundPrints.toMs(best.mine + best.length))
                    seen = good.any { (o, m) -> wasOn(o, m) }
                }
            }
            at += Alikeness.PROBE / 2
        }
        // With no sound of the others to go by, it stays unknown.
        if (ended && known != null && seen == null && others.isNotEmpty()) seen = false
    }

    private fun wasOn(o: Other, m: Alikeness.Match) =
        o.record.wasOn(o.stretch.startMs + SoundPrints.toMs(m.theirs), o.stretch.startMs + SoundPrints.toMs(m.theirs + m.length))

    private companion object {
        /** 12 seconds. */
        const val ENOUGH = 130
        /** 20 seconds, so a jingle or a studio's logo isn't taken for an opening. */
        const val SHORTEST = 216
        /** Three and a half minutes. */
        const val LONGEST = 2260
        const val BEYOND = 90
    }
}
