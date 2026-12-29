package io.github.shoalapps.cuttlecinema.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SeenTest {
    private val show = Title("series", "Quay", listOf(Ref("a", "x1")), imdb = "tt9")
    private fun e(season: Int, number: Int, released: String? = null) = Episode(listOf(Ref("a", "$season-$number")), "", season, number, released = released)
    private val all = listOf(e(1, 1), e(1, 2), e(1, 3), e(2, 1), e(2, 2, "2027-05-01"), e(0, 1))
    private val today = "2026-12-29"
    private fun on(at: Long) = SeenMark(true, at)

    @Test fun theLaterMarkStays() {
        var list = SeenList.merge(emptyList(), show, mapOf("1:1" to on(5), "1:2" to on(5)))
        list = SeenList.merge(list, show, mapOf("1:1" to SeenMark(false, 9), "1:2" to SeenMark(false, 2)))
        assertEquals(setOf("1:2"), SeenList.watched(list, show))
        // An old "watched" from an account doesn't undo it, and a new one does.
        assertEquals(setOf("1:2"), SeenList.watched(SeenList.merge(list, show, mapOf("1:1" to on(8))), show))
        assertEquals(setOf("1:1", "1:2"), SeenList.watched(SeenList.merge(list, show, mapOf("1:1" to on(10))), show))
    }

    @Test fun knowsAShowFromNuviosHistory() {
        val shows = NuvioProgressReader.shows(listOf(NuvioSeen("tt9", 1, 1, 5), NuvioSeen("x7", 1, 1, 5)), emptyList())
        val list = shows.fold(emptyList<SeenShow>()) { l, s -> SeenList.merge(l, s.title, s.marks) }
        assertEquals(setOf("1:1"), SeenList.watched(list, show))
        // By the add-on's own id, for what has no IMDb id. Another cut of it stays apart.
        assertEquals(setOf("1:1"), SeenList.watched(list, Title("series", "Quay, recut", listOf(Ref("a", "x7")), linkedImdb = "tt9")))
        assertEquals(emptySet<String>(), SeenList.watched(list, Title("series", "Quay, dubbed", listOf(Ref("a", "x8")), linkedImdb = "tt9")))
    }

    @Test fun sendsThemAsNuvioNamesThem() {
        assertEquals(listOf(NuvioSeen("tt9", 1, 2, 5, "Quay")), NuvioProgressReader.seen(show, listOf(e(1, 2), Episode(emptyList(), "")), emptyList(), emptySet(), 5))
        assertEquals(emptyList<NuvioSeen>(), NuvioProgressReader.seen(show.copy(imdb = null), listOf(e(1, 2)), emptyList(), setOf("a"), 5))
    }

    @Test fun whatComesBeforeAndNext() {
        assertEquals(listOf("1:1", "1:2", "1:3"), SeenList.before(all[3], all, today).map { it.key })
        assertEquals(emptyList<Episode>(), SeenList.before(all[5], all, today))
        assertEquals("1:3", SeenList.next(all[0], all, setOf("1:1", "1:2"), today)?.key)
        // Not out yet.
        assertEquals(null, SeenList.next(all[3], all, emptySet(), today))
        assertEquals(listOf("2:1"), SeenList.out(all.filter { it.season == 2 }, today).map { it.key })
    }
}
