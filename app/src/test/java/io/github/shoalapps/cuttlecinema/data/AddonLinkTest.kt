package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonLinkTest {
    @Test fun takesEveryKindOfLinkPeopleCopy() {
        val base = "https://addon.example/key=abc"
        listOf("$base/manifest.json", " $base/manifest.json\n", "stremio://addon.example/key=abc/manifest.json", "$base/configure", "$base/", base, "addon.example/key=abc/manifest.json", "$base/manifest.json?x=1#y")
            .forEach { assertEquals(it, base, AddonLink.base(it)) }
        assertEquals("http://192.168.1.5:7000", AddonLink.base("http://192.168.1.5:7000/manifest.json"))
    }

    @Test fun turnsDownWhatIsNotALink() {
        listOf("", "   ", "hello", "two words.com", "file:///sdcard/manifest.json", "javascript://x.y/a", "https://", "https:///manifest.json").forEach { assertNull(it, AddonLink.base(it)) }
    }

    @Test fun showsOnlyTheSite() {
        assertEquals("addon.example:81", AddonLink.host("https://me:secret@addon.example:81/key"))
    }

    @Test fun writesRequestsAsAddonsExpect() {
        assertEquals("https://a.b/stream/series/tt1%3A2%3A3.json", AddonLink.request("https://a.b", "stream", "series", "tt1:2:3"))
        assertEquals(
            "https://a.b/catalog/movie/top/genre=Sci-Fi%20%26%20Fantasy&skip=100.json",
            AddonLink.request("https://a.b", "catalog", "movie", "top", listOf("genre" to "Sci-Fi & Fantasy", "skip" to "100")),
        )
    }
}
