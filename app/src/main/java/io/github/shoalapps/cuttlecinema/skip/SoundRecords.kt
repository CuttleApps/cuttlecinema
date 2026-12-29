package io.github.shoalapps.cuttlecinema.skip

import io.github.shoalapps.cuttlecinema.data.Skip
import io.github.shoalapps.cuttlecinema.data.replaces
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where something was in an episode. */
data class Mark(val kind: Skip.Kind, val startMs: Long, val endMs: Long)

/** The prints of one part of an episode. [kind] is what was looked for in it. */
class Stretch(val kind: Skip.Kind, val startMs: Long, val prints: IntArray, /** Read as far as it was meant to be. */ val whole: Boolean)

/** What's remembered of an episode, to know its opening and ending again in the next. */
class SoundRecord(
    val episode: String, val season: Int, val durationMs: Long,
    val stretches: List<Stretch> = emptyList(), val marks: List<Mark> = emptyList(),
    /** Which parts were on, in blocks of [BLOCK_MS]. */
    val watched: Set<Int> = emptySet(),
) {
    fun wasOn(fromMs: Long, toMs: Long) = (fromMs / BLOCK_MS..maxOf(fromMs, toMs - 1) / BLOCK_MS).any { it.toInt() in watched }

    companion object { const val BLOCK_MS = 5_000L }
}

/** Keeps the last few episodes of each show in [dir], on this phone only. The files don't say which show they're for. */
class SoundRecords(private val dir: File) {
    private val turn = Mutex()

    /** Newest first. [keys] are the names the show goes by. */
    suspend fun of(keys: List<String>): List<SoundRecord> = withContext(Dispatchers.IO) { turn.withLock { read(file(keys)) } }

    suspend fun keep(keys: List<String>, record: SoundRecord) { withContext(Dispatchers.IO) { turn.withLock {
        val file = file(keys)
        val all = (listOf(record) + read(file).filterNot { it.episode == record.episode }).take(EPISODES)
        runCatching {
            dir.mkdirs()
            val part = File(dir, "new.part")
            DataOutputStream(part.outputStream().buffered()).use { write(it, all) }
            if (!part.replaces(file)) part.delete()
            val files = dir.listFiles().orEmpty()
            if (files.size > SHOWS) files.sortedBy { it.lastModified() }.take(files.size - SHOWS).forEach { it.delete() }
        }
    } } }

    suspend fun clear() { withContext(Dispatchers.IO) { turn.withLock { dir.deleteRecursively() } } }

    private fun file(keys: List<String>): File {
        val files = keys.map { key -> File(dir, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }) }
        return files.firstOrNull { it.isFile } ?: files.first()
    }

    private fun write(out: DataOutputStream, all: List<SoundRecord>) {
        out.writeInt(FORMAT)
        out.writeInt(all.size)
        all.forEach { r ->
            out.writeUTF(r.episode); out.writeInt(r.season); out.writeLong(r.durationMs)
            out.writeInt(r.stretches.size)
            r.stretches.forEach { s ->
                out.writeUTF(s.kind.name); out.writeLong(s.startMs); out.writeBoolean(s.whole); out.writeInt(s.prints.size)
                s.prints.forEach(out::writeInt)
            }
            out.writeInt(r.marks.size)
            r.marks.forEach { out.writeUTF(it.kind.name); out.writeLong(it.startMs); out.writeLong(it.endMs) }
            out.writeInt(r.watched.size)
            r.watched.forEach(out::writeInt)
        }
    }

    // Cut short, or from another version of the app: the same as knowing nothing.
    private fun read(file: File): List<SoundRecord> = if (!file.isFile) emptyList() else runCatching {
        DataInputStream(file.inputStream().buffered()).use { from ->
            check(from.readInt() == FORMAT)
            List(from.readInt()) {
                SoundRecord(
                    from.readUTF(), from.readInt(), from.readLong(),
                    List(from.readInt()) {
                        val kind = Skip.Kind.valueOf(from.readUTF())
                        val start = from.readLong()
                        val whole = from.readBoolean()
                        Stretch(kind, start, IntArray(from.readInt()) { from.readInt() }, whole)
                    },
                    List(from.readInt()) { Mark(Skip.Kind.valueOf(from.readUTF()), from.readLong(), from.readLong()) },
                    List(from.readInt()) { from.readInt() }.toSet(),
                )
            }
        }
    }.getOrDefault(emptyList())

    private companion object {
        /** Goes up whenever the prints or the file change. */
        const val FORMAT = 1
        const val EPISODES = 8
        const val SHOWS = 80
    }
}
