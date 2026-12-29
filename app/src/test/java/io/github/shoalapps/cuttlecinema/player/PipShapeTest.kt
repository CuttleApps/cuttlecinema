package io.github.shoalapps.cuttlecinema.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PipShapeTest {
    @Test fun theWindowHasTheFilmsShapeWithinWhatAndroidAllows() {
        assertEquals(16 to 9, PipShape.ratio(0f))
        assertEquals(16 to 9, PipShape.ratio(Float.NaN))
        assertEquals(1333 to 1000, PipShape.ratio(4 / 3f))
        PipShape.ratio(2.76f).let { (w, h) -> assertTrue(w / h.toFloat() < 2.39f) }
        PipShape.ratio(0.3f).let { (w, h) -> assertTrue(h / w.toFloat() < 2.39f) }
    }

    @Test fun theWindowGrowsOutOfThePictureAndNotItsBlackBars() {
        assertEquals(listOf(0, 150, 1000, 650), PipShape.source(listOf(0f, 100f, 1000f, 700f), 2f))
        assertEquals(listOf(200, 0, 800, 600), PipShape.source(listOf(0f, 0f, 1000f, 600f), 1f))
        assertEquals(null, PipShape.source(listOf(5f, 5f, 5f, 5f), 1.78f))
    }
}
