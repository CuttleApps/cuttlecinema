package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

class ForesightTest {
    private val id = EpisodeId(listOf("show"), "1:2", 1)
    private fun record(start: Long, watched: Set<Int>, episode: String = "1:2") =
        SoundRecord(episode, 1, 1_400_000, marks = listOf(Mark(Skip.Kind.INTRO, start, start + 90_000)), watched = watched)
    private val recap = Skip(Skip.Kind.RECAP, 0, 60_000)
    private val intro = Skip(Skip.Kind.INTRO, 61_000, 150_000)

    @Test fun itBeginsAfterAnOpeningThatHasBeenOn() {
        val known = Foresight.opening(listOf(record(2_000, setOf(1))), id, emptyList(), always = false)!!
        assertEquals(92_000L to 1_400_000L, known.endMs to known.lengthMs)
        // Never on, or not at the start, or another episode's.
        assertEquals(null, Foresight.opening(listOf(record(2_000, emptySet())), id, emptyList(), always = false))
        assertEquals(null, Foresight.opening(listOf(record(200_000, setOf(41))), id, emptyList(), always = true))
        assertEquals(null, Foresight.opening(listOf(record(2_000, setOf(1), "1:1")), id, emptyList(), always = true))
    }

    @Test fun sharedTimesAreOnlyEnoughWhenEverythingIsSkipped() {
        assertEquals(null, Foresight.opening(emptyList(), id, listOf(recap, intro), always = false))
        val both = Foresight.opening(emptyList(), id, listOf(recap, intro), always = true)!!
        assertEquals(listOf(recap, intro) to 150_000L, both.parts to both.endMs)
        assertEquals(null, both.lengthMs)
    }
}
