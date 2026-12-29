package io.github.shoalapps.cuttlecinema

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Which build this is. */
val Version: String = System.getProperty("jpackage.app-version") ?: "dev"

private fun run(vararg command: String): Process? = runCatching {
    ProcessBuilder(*command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
}.getOrNull()

/** Keeps the screen on for as long as something plays. */
object Awake {
    private var on = false
    private var helper: Process? = null

    fun keep(on: Boolean) {
        if (on == this.on) return
        this.on = on
        when {
            // Counts for the thread that asks, and this is always the window's.
            Platform.isWindows() -> runCatching { Kernel32.INSTANCE.SetThreadExecutionState(if (on) 0x80000003.toInt() else 0x80000000.toInt()) }
            on -> {
                val mine = "${ProcessHandle.current().pid()}"
                // They end by themselves if the app is ended by force.
                helper = if (Platform.isMac()) run("caffeinate", "-di", "-w", mine)
                else if ("GNOME" in System.getenv("XDG_CURRENT_DESKTOP").orEmpty()) run("gnome-session-inhibit", "--inhibit", "idle", "--reason", "Playing a film", "tail", "--pid=$mine", "-f", "/dev/null")
                else run("systemd-inhibit", "--what=idle", "--who=CuttleCinema", "--why=Playing a film", "tail", "--pid=$mine", "-f", "/dev/null")
            }
            else -> { helper?.descendants()?.forEach { it.destroy() }; helper?.destroy(); helper = null }
        }
    }
}

/** Whether the computer is set to dark. Null when it doesn't say. */
fun systemIsDark(): Boolean? = when (org.jetbrains.skiko.currentSystemTheme) {
    org.jetbrains.skiko.SystemTheme.DARK -> true
    org.jetbrains.skiko.SystemTheme.LIGHT -> false
    else -> runCatching {
        val ask = ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.portal.Desktop", "--object-path", "/org/freedesktop/portal/desktop", "--method", "org.freedesktop.portal.Settings.Read", "org.freedesktop.appearance", "color-scheme").start()
        if (!ask.waitFor(700, TimeUnit.MILLISECONDS)) { ask.destroy(); return@runCatching null }
        when (Regex("uint32 (\\d)").find(ask.inputStream.bufferedReader().readText())?.groupValues?.get(1)) { "1" -> true; "2" -> false; else -> null }
    }.getOrNull()
}

/** One CuttleCinema at a time, as two would write over each other's settings. A second one gives its link to the first. */
class OnlyOne private constructor(@Suppress("unused") private val lock: FileLock, private val server: ServerSocket, private val secret: String) {
    /** [take] gets the link the other was opened with, if any. */
    fun listen(take: (String?) -> Unit) {
        thread(isDaemon = true, name = "Only one") {
            while (true) runCatching {
                server.accept().use { s ->
                    s.soTimeout = 2_000
                    val said = s.getInputStream().bufferedReader()
                    if (said.readLine() == secret) take(said.readLine()?.ifEmpty { null })
                }
            }
        }
    }

    companion object {
        /** Null when there's one already, which then comes to the front. */
        fun start(folder: File, link: String?): OnlyOne? {
            folder.mkdirs()
            val note = File(folder, "running")
            val lock = RandomAccessFile(File(folder, "lock"), "rw").channel.tryLock()
            if (lock == null) {
                runCatching {
                    val (port, secret) = note.readLines()
                    Socket(InetAddress.getLoopbackAddress(), port.toInt()).use { it.getOutputStream().write("$secret\n${link.orEmpty().replace("\n", "")}\n".toByteArray()) }
                }
                return null
            }
            val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
            val secret = UUID.randomUUID().toString()
            note.delete()
            note.createNewFile()
            note.setReadable(false, false)
            note.setReadable(true, true)
            note.writeText("${server.localPort}\n$secret")
            return OnlyOne(lock, server, secret)
        }
    }
}

/**
 * libtorrent puts its own answer in place of Java's for two kinds of fault that Java causes on purpose and mends by
 * itself, and then the next one ends the app. This puts Java's back. On Linux the app is also started
 * with Java's own guard against this, which leaves no moment in between.
 */
object Signals {
    private interface C : Library { fun sigaction(signal: Int, new: Pointer?, old: Pointer?): Int }
    private val c by lazy { Native.load(Platform.C_LIBRARY_NAME, C::class.java) }
    private val faults = if (Platform.isMac()) listOf(11, 10) else listOf(11, 7)
    private var javas: List<Memory> = emptyList()

    fun remember() {
        if (Platform.isWindows()) return
        javas = faults.map { f -> Memory(512).also { it.clear(); c.sigaction(f, null, it) } }
    }

    fun restore() = javas.forEachIndexed { i, java -> c.sigaction(faults[i], java, null) }
}

/** libtorrent comes inside the app's own files, where the computer can't load it from. */
object Libtorrent {
    fun unpack(into: File) {
        if (System.getProperty("libtorrent4j.jni.path") != null) return
        val type = if (System.getProperty("os.arch").lowercase() in setOf("aarch64", "arm64")) "arm64" else "x86_64"
        val found = listOf("so", "dll", "dylib").firstNotNullOfOrNull { Libtorrent::class.java.getResource("/lib/$type/libtorrent4j.$it") } ?: return
        runCatching {
            val size = found.openConnection().contentLengthLong
            // Named after its size, so another version doesn't fight over a file that's in use.
            val file = File(into, "$size-${found.path.substringAfterLast('/')}")
            if (file.length() != size) {
                into.mkdirs()
                into.listFiles()?.forEach { it.delete() }
                val part = File.createTempFile("part", null, into)
                found.openStream().use { from -> part.outputStream().use(from::copyTo) }
                java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            System.setProperty("libtorrent4j.jni.path", file.absolutePath)
        }
    }
}
