package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up episodes with made-up music, heard one after the other. */
class SkipFinderTest {
    private val dir = File.createTempFile("sounds", null).apply { delete() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val records = SoundRecords(dir)
    @Volatile private var parts: List<Part> = emptyList()

    @After fun tidy() { scope.cancel(); dir.deleteRecursively() }

    /** Notes picked by [seed], so the same seed is the same music. */
    private fun music(seed: Int, seconds: Int): FloatArray {
        val random = Random(seed.toLong())
        val out = FloatArray(seconds * SoundPrints.RATE)
        var at = 0
        while (at < out.size) {
            val length = (0.15 + random.nextInt(4) * 0.12).times(SoundPrints.RATE).toInt()
            repeat(3) {
                val step = 2 * PI * (250 + random.nextInt(1700)) / SoundPrints.RATE
                for (i in 0 until minOf(length, out.size - at)) out[at + i] += (sin(step * i) * exp(-2.0 * i / length) * 4000).toFloat()
            }
            at += length
        }
        return out
    }

    /** As another release would have it: another loudness, and some hiss. */
    private fun episode(seed: Int, vararg pieces: FloatArray): ShortArray {
        val random = Random(seed * 31L)
        val all = pieces.fold(FloatArray(0)) { a, b -> a + b }
        val loud = 0.5f + random.nextFloat()
        return ShortArray(all.size) { (all[it] * loud + random.nextGaussian() * 120).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private class Film(val samples: ShortArray, override val chapters: List<Chapters.Chapter> = emptyList(), readable: Boolean = true) : NowPlaying {
        override val ready = true
        override val moving = true
        @Volatile override var positionMs = 0L
        override val durationMs = samples.size * 1000L / SoundPrints.RATE
        override val spare = true
        override val sound = if (readable) SoundSource("", emptyMap(), 1) else null
    }

    private fun finder(film: Film) = SkipFinder(scope, records, object : SoundReader {
        override suspend fun read(from: SoundSource, startMs: Long, endMs: Long, hold: () -> Boolean, take: suspend (ShortArray, Int) -> Unit): Boolean {
            var at = (startMs * SoundPrints.RATE / 1000).toInt()
            val end = minOf(film.samples.size, (endMs * SoundPrints.RATE / 1000).toInt())
            while (at < end) {
                val n = minOf(5000, end - at)
                take(film.samples.copyOfRange(at, at + n), n)
                at += n
            }
            return true
        }
    }, tickMs = 10) { parts = it }

    /** Plays [film] quickly, stopping where [watch] doesn't go. Gives what was found. */
    private fun play(number: Int, film: Film, watch: LongRange = 0L..film.durationMs, times: List<Skip> = emptyList(), season: Int = 1): List<Part> = runBlocking {
        val finder = finder(film)
        film.positionMs = watch.first
        finder.start(EpisodeId(listOf("show"), "$season:$number", season), film)
        finder.times(times)
        delay(700)
        var at = watch.first
        while (at <= watch.last) { film.positionMs = at; delay(25); at += 5_000 }
        film.positionMs = watch.last
        delay(1_000)
        parts.also { finder.stop(); delay(100) }
    }

    private fun near(expected: Long, actual: Long?) = assertTrue("$expected $actual", actual != null && kotlin.math.abs(expected - actual) < 1_500)

    private val first = music(1, 60)
    private val second = music(2, 60)
    private val ending = music(3, 45)

    @Test fun eachOpeningPlaysOnceWhereverItIs() {
        // Nothing to compare it with.
        assertEquals(emptyList<Part>(), play(1, Film(episode(1, music(101, 30), first, music(102, 240), ending, music(103, 10)))))
        // The same opening and ending at other times, as in a show that was cut again.
        val two = play(2, Film(episode(2, music(201, 47), first, music(202, 230), ending, music(203, 25))))
        assertEquals(listOf(Skip.Kind.INTRO, Skip.Kind.CREDITS), two.map { it.skip.kind })
        near(47_000, two[0].skip.startMs); near(107_000, two[0].skip.endMs)
        near(337_000, two[1].skip.startMs); near(382_000, two[1].skip.endMs)
        assertEquals(listOf<Boolean?>(true, true), two.map { it.seen })
        // A new opening.
        assertEquals(listOf(Skip.Kind.CREDITS), play(3, Film(episode(3, music(301, 12), second, music(302, 260), ending, music(303, 5)))).map { it.skip.kind })
        val four = play(4, Film(episode(4, second, music(402, 260), ending)))
        near(0, four[0].skip.startMs); near(60_000, four[0].skip.endMs)
        assertEquals(true, four[0].seen)
        // The first one again, which was in an older episode.
        assertEquals(true, play(5, Film(episode(5, music(501, 5), first, music(502, 260)))).first().seen)
    }

    /** A minute and a half in different places, credits that aren't always there, and story after them. */
    @Test fun aRecutShow() {
        val opening = music(7, 90)
        play(1, Film(episode(1, music(101, 5), opening, music(102, 700), ending, music(103, 80))))
        val two = play(2, Film(episode(2, music(201, 200), opening, music(202, 650), ending, music(203, 8))))
        near(200_000, two[0].skip.startMs); near(290_000, two[0].skip.endMs)
        near(940_000, two[1].skip.startMs); near(985_000, two[1].skip.endMs)
        // No credits, so nothing to skip there.
        val three = play(3, Film(episode(3, opening, music(302, 800))))
        assertEquals(listOf(Skip.Kind.INTRO), three.map { it.skip.kind })
        near(90_000, three[0].skip.endMs)
        // Neither.
        assertEquals(emptyList<Part>(), play(4, Film(episode(4, music(401, 800)))))
        val five = play(5, Film(episode(5, music(501, 61), opening, music(502, 600), ending, music(503, 150))))
        near(61_000, five[0].skip.startMs); near(151_000, five[0].skip.endMs)
        near(751_000, five[1].skip.startMs); near(796_000, five[1].skip.endMs)
        assertEquals(listOf<Boolean?>(true, true), five.map { it.seen })
    }

    @Test fun anOpeningThatWasNeverOnPlays() {
        // Carried on from after it.
        play(1, Film(episode(1, music(101, 30), first, music(102, 200))), watch = 100_000L..290_000L)
        val two = play(2, Film(episode(2, music(201, 10), first, music(202, 200))))
        assertTrue("$two", two.none { it.seen == true })
        assertEquals(true, play(3, Film(episode(3, music(301, 20), first, music(302, 200)))).first().seen)
    }

    @Test fun knownTimesOnlyNeedToHaveBeenOn() {
        fun chapters(at: Int) = listOf(Chapters.Chapter("Prologue", 0), Chapters.Chapter("Opening", at * 1000L), Chapters.Chapter("Episode", at * 1000L + 60_000))
        assertEquals(false, play(1, Film(episode(1, music(101, 30), first, music(102, 200)), chapters(30))).single().seen)
        assertEquals(Part(Skip(Skip.Kind.INTRO, 50_000, 110_000), true), play(2, Film(episode(2, music(201, 50), first, music(202, 200)), chapters(50))).single())
        // Exactly as long, and yet another one.
        assertEquals(false, play(3, Film(episode(3, music(301, 20), second, music(302, 200)), chapters(20))).single().seen)
        // Times from people, not quite on the spot.
        assertEquals(true, play(4, Film(episode(4, music(401, 40), second, music(402, 200))), times = listOf(Skip(Skip.Kind.INTRO, 38_500, 101_000))).single().seen)
    }

    @Test fun withoutTheSoundTheSeasonAndLengthHaveToDo() {
        fun film(seed: Int) = Film(episode(seed, music(seed, 300)), listOf(Chapters.Chapter("Opening", 10_000), Chapters.Chapter("Episode", 70_000)), readable = false)
        assertEquals(false, play(1, film(11)).single().seen)
        assertEquals(true, play(2, film(12)).single().seen)
        assertEquals(false, play(1, film(13), season = 2).single().seen)
    }

    @Test fun recordsSurviveAndNeverNameTheShow() = runBlocking {
        val record = SoundRecord("1:1", 1, 5, listOf(Stretch(Skip.Kind.INTRO, 7, intArrayOf(1, -2, 0), true)), listOf(Mark(Skip.Kind.CREDITS, 1, 2)), setOf(3, 4))
        records.keep(listOf("Harbour Lights"), record)
        repeat(9) { records.keep(listOf("other", "Harbour Lights"), SoundRecord("2:$it", 2, 5)) }
        records.keep(listOf("Harbour Lights"), record)
        val back = SoundRecords(dir).of(listOf("Harbour Lights"))
        assertEquals(8, back.size)
        assertEquals(record.marks, back[0].marks)
        assertEquals(record.watched, back[0].watched)
        assertEquals(listOf(1, -2, 0), back[0].stretches.single().prints.toList())
        assertTrue(dir.listFiles()!!.none { "Harbour" in it.name || "Harbour" in it.readText(Charsets.ISO_8859_1) })
        dir.listFiles()!!.single().writeText("oops")
        assertEquals(emptyList<SoundRecord>(), records.of(listOf("Harbour Lights")))
    }
}
