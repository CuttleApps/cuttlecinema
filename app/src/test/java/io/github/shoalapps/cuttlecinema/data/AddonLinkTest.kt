package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddonLinkTest {
    @Test fun takesEveryKindOfLinkPeopleCopy() {
        val base = "https://addon.example/key=abc"
        listOf("$base/manifest.json", " $base/manifest.json\n", "stremio://addon.example/key=abc/manifest.json", "$base/configure", "$base/", base, "addon.example/key=abc/manifest.json", "$base/configure?x=1", "$base/manifest.json#y")
            .forEach { assertEquals(it, base, AddonLink.base(it)) }
        assertEquals("http://192.168.1.5:7000", AddonLink.base("http://192.168.1.5:7000/manifest.json"))
    }

    @Test fun turnsDownWhatIsNotALink() {
        listOf("", "   ", "hello", "two words.com", "file:///sdcard/manifest.json", "javascript://x.y/a", "https://", "https:///manifest.json").forEach { assertNull(it, AddonLink.base(it)) }
    }

    @Test fun keepsAKeyAfterTheQuestionMark() {
        val base = AddonLink.base("https://addon.example/v1/manifest.json?token=abc#y")!!
        assertEquals("https://addon.example/v1?token=abc", base)
        assertEquals("https://addon.example/v1/manifest.json?token=abc", AddonLink.at(base, "manifest.json"))
        assertEquals("https://addon.example/v1/stream/movie/tt1.json?token=abc", AddonLink.request(base, "stream", "movie", "tt1"))
        assertEquals("addon.example", AddonLink.host(AddonLink.base("https://addon.example/manifest.json?token=abc")!!))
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
