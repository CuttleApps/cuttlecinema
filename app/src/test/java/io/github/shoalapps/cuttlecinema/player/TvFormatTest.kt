package io.github.shoalapps.cuttlecinema.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TvFormatTest {
    @Test fun aTvIsToldWhatAFileIs() {
        assertEquals("video/mp4", TvFormat.of("mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("video/x-matroska", TvFormat.of("mkv"))
        assertEquals("application/x-mpegURL", TvFormat.of("hls"))
        assertEquals("video/mp2t", TvFormat.of("mpegts"))
        assertEquals(null, TvFormat.of("avi"))
        assertEquals(null, TvFormat.of(null))
    }
}
