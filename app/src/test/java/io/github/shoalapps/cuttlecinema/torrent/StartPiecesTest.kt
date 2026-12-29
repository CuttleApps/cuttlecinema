package io.github.shoalapps.cuttlecinema.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartPiecesTest {
    private val mb = 1024L * 1024

    @Test fun fromTheStartItIsTheStartAndTheEnd() =
        assertEquals(listOf(0..10 * mb, 1000 * mb - 1..1000 * mb - 1), StartPieces.of(1000 * mb, 10 * mb, 0f))

    @Test fun partWayInItIsAroundThereToo() {
        val (head, middle, end) = StartPieces.of(1000 * mb, 10 * mb, 0.5f)
        assertEquals(0..2 * mb, head)
        assertEquals(495 * mb..510 * mb, middle)
        assertEquals(1000 * mb - 1, end.first)
    }

    @Test fun neverPastTheEnd() =
        listOf(0f, 0.001f, 0.999f, 1f).forEach { from -> assertTrue(StartPieces.of(5 * mb, 8 * mb, from).all { it.first >= 0 && it.last < 5 * mb && it.first <= it.last }) }

    @Test fun theStartEndAndPlaceComeFirst() {
        assertEquals(listOf(0L, 99L), StartPieces.first(100, 0f))
        assertEquals(listOf(0L, 99L, 50L), StartPieces.first(100, 0.5f))
        assertEquals(listOf(0L, 99L, 99L), StartPieces.first(100, 1f))
    }
}
