package io.github.shoalapps.cuttlecinema.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class KeptTest {
    private val dir = File.createTempFile("kept", null).apply { delete() }
    private val kept = Kept(dir)
    private val title = Title("series", "Harbour Lights", listOf(Ref("s", "tt9")))

    @After fun clean() { dir.deleteRecursively() }

    @Test fun listsAndPagesComeBackAsTheyWere() = runBlocking {
        val page = TitlePage(title, listOf(Episode(listOf(Ref("s", "tt9:1:1")), "Moorings", 1, 1)))
        kept.keep("a", listOf(title))
        kept.keep("a", page)
        assertEquals(listOf(title), kept.titles("a"))
        assertEquals(page, kept.page("a"))
        assertEquals(null, kept.titles("b"))
        kept.clear()
        assertEquals(null, kept.titles("a"))
    }

    @Test fun streamsAndTheUsersKeysAreNotWritten() = runBlocking {
        val stream = Version("One", "", Version.Kind.PLAY, "https://example.com/secret-link")
        kept.keep("https://example.com/secret-key", TitlePage(title, listOf(Episode(listOf(Ref("s", "1")), "Moorings", versions = listOf(stream)))))
        val written = dir.walk().filter { it.isFile }.joinToString { it.name + it.readText() }
        assertFalse(written, "secret" in written)
        assertEquals(emptyList<Version>(), kept.page("https://example.com/secret-key")!!.episodes.single().versions)
    }

    @Test fun somethingBrokenIsTheSameAsNothing() = runBlocking {
        kept.keep("a", listOf(title))
        dir.listFiles()!!.forEach { it.writeText("[{") }
        assertEquals(null, kept.titles("a"))
    }

    @Test fun itDoesNotGrowForEver() = runBlocking {
        repeat(420) { kept.keep("$it", emptyList<Title>()) }
        assert(dir.list()!!.size <= 400)
    }
}
