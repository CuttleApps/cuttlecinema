package io.github.shoalapps.cuttlecinema.skip

/** Finds the same sound in two lists of [SoundPrints]. */
internal object Alikeness {
    /** About six seconds. Different sounds never agree for that long. */
    const val PROBE = 64
    private const val WINDOW = 32
    private const val STEP = 4
    /** Bits of 32. The same sound differs in fewer, and unrelated sounds in more. */
    private const val ALIKE = 11

    /** The same from [mine] here and [theirs] there, for [length] prints. */
    data class Match(val mine: Int, val theirs: Int, val length: Int)

    /** Silence agrees with nothing, as every film has it. Unrelated sounds differ in half their bits. */
    private fun apart(a: Int, b: Int) = if (a == 0 || b == 0) 16 else Integer.bitCount(a xor b)

    /** Where [theirs] has what's in [mine] from [at] on, and how far that goes on both sides. */
    fun find(mine: IntArray, size: Int, at: Int, theirs: IntArray): Match? {
        if (at < 0 || at + PROBE > size) return null
        // A pause or one long note is too little to go by.
        if ((at until at + PROBE).map { mine[it] }.filter { it != 0 }.toSet().size < PROBE / 2) return null
        var best = PROBE * 32 * 32 / 100
        var where = -1
        for (j in 0..theirs.size - PROBE) {
            var sum = 0
            var k = 0
            while (k < PROBE && sum < best) { sum += apart(mine[at + k], theirs[j + k]); k++ }
            if (sum < best) { best = sum; where = j }
        }
        return if (where < 0) null else extend(mine, size, at, theirs, where)
    }

    private fun extend(mine: IntArray, size: Int, at: Int, theirs: IntArray, where: Int): Match {
        fun same(i: Int): Boolean {
            val j = i - at + where
            if (i < 0 || j < 0 || i + WINDOW > size || j + WINDOW > theirs.size) return false
            var sum = 0
            for (k in 0 until WINDOW) sum += apart(mine[i + k], theirs[j + k])
            return sum < WINDOW * 32 * 38 / 100
        }
        // A moment that differs, such as a sound over the music, doesn't end it.
        var from = at
        var misses = 0
        var i = at - STEP
        while (misses < 12 && i >= 0) { if (same(i)) { from = i; misses = 0 } else misses++; i -= STEP }
        var to = at + PROBE
        misses = 0
        i = at + PROBE - WINDOW + STEP
        while (misses < 12 && i + WINDOW <= size) { if (same(i)) { to = i + WINDOW; misses = 0 } else misses++; i += STEP }
        // The windows reach a little past where the two part, and so can the probe. Its middle is always the same in both.
        val middle = at + PROBE / 2
        // The best place to cut is where the most agreement is kept.
        fun gain(i: Int) = ALIKE - apart(mine[i], theirs[i - at + where])
        var sum = 0
        var best = 0
        var first = middle
        for (k in middle - 1 downTo from) { sum += gain(k); if (sum > best) { best = sum; first = k } }
        sum = 0
        best = 0
        var last = middle
        for (k in middle until to) { sum += gain(k); if (sum > best) { best = sum; last = k + 1 } }
        return Match(first, first - at + where, last - first)
    }
}
