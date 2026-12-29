package android.content

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json

/*
 * The phone app's own files are built here too, unchanged, so whatever is improved there is improved on
 * computers as well. A few of them ask Android for a folder, a place for settings, or what kind of network it
 * is. This is all of Android they need, made for a computer. It isn't Android's code.
 */

/** Where things are kept. */
class Context(val filesDir: File, val cacheDir: File) {
    /** A computer has no backup that leaves things out, so these are the same. */
    val noBackupFilesDir: File get() = filesDir
    val applicationContext get() = this
    private val open = HashMap<String, SharedPreferences>()

    @Synchronized
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = open.getOrPut(name) { SharedPreferences(File(filesDir, "$name.json")) }

    @Suppress("UNCHECKED_CAST")
    fun <T> getSystemService(kind: Class<T>): T = when (kind) {
        android.net.ConnectivityManager::class.java -> android.net.ConnectivityManager() as T
        else -> error("There's no $kind on a computer")
    }

    companion object { const val MODE_PRIVATE = 0 }
}

/** Names and texts in one file, which only this user can read: some of them are keys. */
class SharedPreferences internal constructor(private val file: File) {
    private val values: MutableMap<String, String> =
        runCatching { Json.decodeFromString<Map<String, String>>(file.readText()) }.getOrElse {
            // Something is wrong with it, so it's put aside rather than written over.
            if (file.length() > 0) runCatching { Files.move(file.toPath(), File(file.path + ".broken").toPath(), REPLACE_EXISTING) }
            emptyMap()
        }.toMutableMap()

    @Synchronized fun getString(name: String, other: String?): String? = values[name] ?: other
    fun edit() = Editor()

    inner class Editor internal constructor() {
        private val changes = LinkedHashMap<String, String?>()
        fun putString(name: String, value: String?) = apply { changes[name] = value }
        fun remove(name: String) = apply { changes[name] = null }
        fun apply() {
            synchronized(this@SharedPreferences) { changes.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v } }
            writer.execute { runCatching { write() } }
        }
    }

    private fun write() {
        val text = synchronized(this) { Json.encodeToString<Map<String, String>>(values) }
        file.parentFile.mkdirs()
        val part = File(file.path + ".part")
        part.delete()
        // Closed to others before there's anything in it.
        runCatching { Files.createFile(part.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
        part.writeText(text)
        // Whole or not at all, even if the computer goes off half way.
        Files.move(part.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    companion object {
        private val writer = Executors.newSingleThreadExecutor { Thread(it, "Settings").apply { isDaemon = true } }
        /** Waits until everything is on the disk. */
        fun finish() { writer.shutdown(); writer.awaitTermination(5, TimeUnit.SECONDS) }
    }
}
