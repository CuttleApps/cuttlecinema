package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

class ChaptersTest {
    private fun skips(vararg chapters: Pair<String, Int>, minutes: Int = 24) =
        Chapters.skips(chapters.map { Chapters.Chapter(it.first, it.second * 1000L) }, minutes * 60_000L)

    @Test fun readsWhatMpvSays() = assertEquals(
        listOf(Chapters.Chapter("Prologue", 0), Chapters.Chapter("Opening", 85_500), Chapters.Chapter("", 175_500)),
        Chapters.parse("""[{"title":"Prologue","time":0.0},{"title":"Opening","time":85.5},{"time":175.5}]"""),
    )

    @Test fun nothingToRead() { assertEquals(emptyList<Any>(), Chapters.parse(null)); assertEquals(emptyList<Any>(), Chapters.parse("oops")) }

    @Test fun animeChapters() = assertEquals(
        listOf(Skip(Skip.Kind.INTRO, 85_000, 175_000), Skip(Skip.Kind.CREDITS, 1_320_000, 1_410_000)),
        skips("Prologue" to 0, "OP" to 85, "Part A" to 175, "Part B" to 700, "ED" to 1320, "Preview" to 1410),
    )

    @Test fun namesWithMore() {
        for (name in listOf("Opening 12", "OP1", "Opening Theme", "Intro", "Opening - We Are!", "opening credits", "NCOP 2")) assertEquals(name, 1, skips(name to 10, "Episode" to 100).size)
        for (name in listOf("Credits", "Ending", "End Credits", "Outro", "ED2", "Ending: Memories")) assertEquals(name, Skip.Kind.CREDITS, skips("Episode" to 0, name to 1300).single().kind)
        for (name in listOf("Operation", "Opening night at the harbour", "Edward", "Chapter 1", "Introducing Sam", "")) assertEquals(name, 0, skips(name to 10, "Episode" to 100).size)
    }

    @Test fun creditsToTheEnd() = assertEquals(null, skips("Episode" to 0, "Credits" to 1300).single().endMs)

    @Test fun anIntroAsLongAsAnActIsntOne() = assertEquals(0, skips("Intro" to 0, "Episode" to 600).size)
}
