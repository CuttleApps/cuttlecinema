package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Something to skip, and whether it has been on before. Null while that isn't known. */
data class Part(val skip: Skip, val seen: Boolean?)

/** What to read the sound from. */
data class SoundSource(val url: String, val headers: Map<String, String>, val track: Int?)

/** What a file says about itself. */
data class FileFacts(val durationMs: Long, val chapters: List<Chapters.Chapter>)

interface SoundReader {
    /** Opens it only to see how long it is and what chapters it has. */
    suspend fun look(from: SoundSource): FileFacts? = null

    /** Hands over the sound from [startMs] to [endMs] as [SoundPrints] takes it, faster than it plays. False when it stopped short. */
    suspend fun read(from: SoundSource, startMs: Long, endMs: Long, hold: () -> Boolean, take: suspend (ShortArray, Int) -> Unit): Boolean
}

/** What's in the player, as far as this needs to know. */
interface NowPlaying {
    /** The file is under way, so its length and chapters are known. */
    val ready: Boolean
    val moving: Boolean
    val positionMs: Long
    val durationMs: Long
    val chapters: List<Chapters.Chapter>
    /** Null when it shouldn't be read a second time. */
    val sound: SoundSource?
    /** The player has enough saved that reading something else won't make it wait. */
    val spare: Boolean
}

/** An episode, by names that stay the same. */
data class EpisodeId(val show: List<String>, val episode: String, val season: Int)

/**
 * Finds the openings, recaps and credits of what's playing: from the file's own chapters, from the times
 * people have shared, and otherwise by hearing what this episode has in common with the ones before it.
 */
class SkipFinder(private val scope: CoroutineScope, private val records: SoundRecords, private val reader: SoundReader, /** How often it looks where the film is. */ private val tickMs: Long = 500, private val changed: (List<Part>) -> Unit) {
    private var job: Job? = null
    private var timed: List<Skip>? = emptyList()
    private var chapters: List<Skip> = emptyList()
    private val heard = mutableMapOf<Skip.Kind, Mark>()
    private val seen = mutableMapOf<Skip.Kind, Boolean>()
    /** All that can be found out about its opening is known. */
    @Volatile var openingDone = false; private set

    /**
     * Goes through the opening of an episode that isn't playing yet, so that it's known by the time it does.
     * What it finds is kept in the records.
     */
    suspend fun study(id: EpisodeId, source: SoundSource, timed: List<Skip>, hold: () -> Boolean) {
        val facts = reader.look(source) ?: return
        times(timed)
        start(id, object : NowPlaying {
            override val ready = true
            override val moving = false
            override val positionMs = 0L
            override val durationMs = facts.durationMs
            override val chapters = facts.chapters
            override val sound = source
            override val spare get() = !hold()
        })
        try { while (!openingDone) delay(tickMs) } finally { stop() }
    }

    /** Times from people who know this episode. Null while they're being asked. */
    fun times(list: List<Skip>?) { timed = list; tell() }

    fun stop() {
        job?.cancel()
        job = null
        openingDone = false
        timed = emptyList()
        chapters = emptyList()
        heard.clear()
        seen.clear()
        tell()
    }

    /** [id] is null for what has no other episodes to compare it with. */
    fun start(id: EpisodeId?, now: NowPlaying) {
        job?.cancel()
        openingDone = false
        chapters = emptyList()
        heard.clear()
        seen.clear()
        tell()
        job = scope.launch {
            while (!now.ready || now.durationMs <= 0) delay(100)
            val length = now.durationMs
            chapters = Chapters.skips(now.chapters, length)
            tell()
            if (id == null) { openingDone = true; return@launch }
            val all = records.of(id.show)
            val before = all.firstOrNull { it.episode == id.episode && kotlin.math.abs(it.durationMs - length) < 2_000 }
            val others = all.filterNot { it.episode == id.episode }
            val episode = Listening(id, now, length, before, others)
            launch { episode.follow() }
            withTimeoutOrNull(TIMES_MS) { while (timed == null) delay(50) }
            episode.listen(Skip.Kind.INTRO)
            openingDone = true
            // The end is only read once it's getting near. Most of it wouldn't be here yet, and it may never be watched.
            while (now.positionMs < length - endOf(length) - NEAR_MS) delay(tickMs)
            episode.listen(Skip.Kind.CREDITS)
        }
    }

    private fun parts(): List<Part> = Skip.Kind.entries.mapNotNull { kind ->
        val skip = chapters.firstOrNull { it.kind == kind } ?: timed?.firstOrNull { it.kind == kind } ?: heard[kind]?.let { Skip(kind, it.startMs, it.endMs) }
        skip?.let { Part(it, seen[kind]) }
    }

    private fun tell() = changed(parts())

    private inner class Listening(val id: EpisodeId, val now: NowPlaying, val length: Long, before: SoundRecord?, val others: List<SoundRecord>) {
        private val stretches = before?.stretches.orEmpty().associateBy { it.kind }.toMutableMap()
        private val marks = before?.marks.orEmpty().associateBy { it.kind }.toMutableMap()
        private val watched = before?.watched.orEmpty().toMutableSet()
        /** As it was before today, so that going back to an opening just watched doesn't skip it. */
        private val earlier = before

        private suspend fun keep() = records.keep(id.show, SoundRecord(id.episode, id.season, length, stretches.values.toList(), marks.values.toList(), watched.toSet()))

        /** Notes which parts have been on. */
        suspend fun follow() {
            var news = 0
            while (scope.isActive) {
                delay(tickMs)
                if (now.moving && watched.add((now.positionMs / SoundRecord.BLOCK_MS).toInt()) && ++news % 4 == 0) keep()
            }
        }

        suspend fun listen(kind: Skip.Kind) {
            val known = parts().firstOrNull { it.skip.kind == kind }?.skip?.let { Mark(kind, it.startMs, it.endMs ?: length) }
            val last = marks[kind]
            // Watched before, so there's nothing to find out.
            if (earlier != null && last != null && earlier.wasOn(last.startMs, last.endMs)) return settle(known ?: last, true)
            val from = known?.startMs ?: if (kind == Skip.Kind.INTRO) 0 else length - endOf(length)
            val to = when {
                known != null -> minOf(known.endMs, known.startMs + KNOWN_MS)
                kind == Skip.Kind.INTRO -> minOf(length / 2, START_MS)
                else -> length
            }
            // Carrying on from further in.
            if (now.positionMs >= to) return
            val hunt = SoundHunt(kind, from, others, known)
            if (hunt.settled) settle(known, hunt.seen)
            val kept = stretches[kind]?.takeIf { it.whole && kotlin.math.abs(it.startMs - from) < 100 }
            val source = now.sound
            var whole = false
            if (kept != null) {
                withContext(Dispatchers.Default) { kept.prints.forEach(hunt::add); hunt.look(true) }
                whole = true
            } else if (source != null) {
                val prints = SoundPrints()
                val job = scope.launch(Dispatchers.Default) {
                    whole = reader.read(source, from, to, { !now.spare }) { samples, count ->
                        prints.add(samples, count, hunt::add)
                        val before = hunt.settled
                        hunt.look(false)
                        // An opening that's been found is all there was to look for. One nobody has heard yet is kept whole.
                        if (known == null && !before && hunt.settled) throw Enough()
                    }
                    if (whole) hunt.look(true)
                }
                try {
                    while (job.isActive) {
                        delay(minOf(tickMs, 100))
                        if (hunt.settled && seen[kind] == null) settle(hunt.found, hunt.seen)
                        // Stuck on a part that isn't here yet, and there's no more use for it.
                        if (kind == Skip.Kind.INTRO && now.positionMs > length - endOf(length) - NEAR_MS && now.positionMs > to) break
                    }
                } finally { job.cancel() }
                job.join()
                if (hunt.settled) whole = true
            }
            if (whole && kept == null) stretches[kind] = Stretch(kind, from, hunt.prints, true)
            settle(hunt.found, hunt.seen ?: known?.let(::likelySeen))
        }

        /** Without the sound to go by: one as long, in the same season, that has been on. */
        private fun likelySeen(mark: Mark) = others.any { r ->
            r.season == id.season && r.marks.any { it.kind == mark.kind && kotlin.math.abs((it.endMs - it.startMs) - (mark.endMs - mark.startMs)) < 3_000 && r.wasOn(it.startMs, it.endMs) }
        }

        private suspend fun settle(mark: Mark?, on: Boolean?) {
            if (mark != null) { heard[mark.kind] = mark; marks[mark.kind] = mark; if (on != null) seen[mark.kind] = on; tell() }
            // Handed on from episode to episode, as the one it was watched in is forgotten in time.
            if (mark != null && on == true) for (block in mark.startMs / SoundRecord.BLOCK_MS..(mark.endMs - 1) / SoundRecord.BLOCK_MS) watched += block.toInt()
            keep()
        }
    }

    /** Thrown to stop reading once there's nothing left to find. */
    class Enough : kotlinx.coroutines.CancellationException("found")

    private companion object {
        /** How long to wait for times before listening for what they may not have. */
        const val TIMES_MS = 4_000L
        const val START_MS = 10 * 60_000L
        const val KNOWN_MS = 40_000L
        const val NEAR_MS = 60_000L
        fun endOf(length: Long) = minOf(length / 4, 6 * 60_000L)
    }
}
