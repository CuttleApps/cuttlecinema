package io.github.shoalapps.cuttlecinema.player

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.io.File

/** mpv's own interface for other programs, as far as it's used here. */
internal interface LibMpv : Library {
    fun mpv_client_api_version(): Long
    fun mpv_create(): Pointer?
    fun mpv_initialize(handle: Pointer): Int
    fun mpv_terminate_destroy(handle: Pointer)
    fun mpv_wakeup(handle: Pointer)
    fun mpv_free(data: Pointer)
    fun mpv_set_option_string(handle: Pointer, name: String, value: String): Int
    fun mpv_set_property_string(handle: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(handle: Pointer, name: String): Pointer?
    fun mpv_observe_property(handle: Pointer, id: Long, name: String, format: Int): Int
    fun mpv_command_async(handle: Pointer, id: Long, args: Array<String?>): Int
    fun mpv_wait_event(handle: Pointer, timeout: Double): Pointer

    fun mpv_render_context_create(result: PointerByReference, handle: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(context: Pointer, callback: Update?, data: Pointer?)
    fun mpv_render_context_update(context: Pointer): Long
    fun mpv_render_context_render(context: Pointer, params: Pointer): Int
    fun mpv_render_context_report_swap(context: Pointer)
    fun mpv_render_context_free(context: Pointer)

    interface Update : Callback { fun call(data: Pointer?) }
    interface GetAddress : Callback { fun call(data: Pointer?, name: String): Pointer? }

    interface C : Library { fun setlocale(category: Int, locale: String): Pointer? }

    companion object {
        /** The copy that comes with the app, or else the computer's own. */
        val it: LibMpv by lazy {
            System.getProperty("compose.application.resources.dir")?.let { File(it, "mpv") }?.takeIf { it.isDirectory }?.let {
                NativeLibrary.addSearchPath("mpv", it.path)
                NativeLibrary.addSearchPath("libmpv-2", it.path)
            }
            val names = if (Platform.isWindows()) listOf("libmpv-2", "mpv-2", "mpv-1") else listOf("mpv", "libmpv.so.2", "libmpv.so.1", "libmpv.2.dylib")
            val options = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
            var problem: Throwable? = null
            names.firstNotNullOfOrNull { name -> runCatching { Native.load(name, LibMpv::class.java, options) }.onFailure { problem = problem ?: it }.getOrNull() }
                ?: throw IllegalStateException("mpv is missing", problem)
        }

        const val FORMAT_NONE = 0
        const val FORMAT_FLAG = 3
        const val FORMAT_DOUBLE = 5

        const val EVENT_SHUTDOWN = 1
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_PLAYBACK_RESTART = 21
        const val EVENT_PROPERTY_CHANGE = 22

        const val END_EOF = 0
        const val END_ERROR = 4
    }
}

/** One mpv. What it reports comes on a thread of its own. */
internal class Mpv(private val watcher: Watcher) {
    interface Watcher {
        fun loaded() {}
        fun drawing() {}
        fun ended(reason: Int, error: Int) {}
        fun changed(property: String, value: Double?) {}
    }

    private val lib = LibMpv.it
    val handle: Pointer
    private var thread: Thread? = null
    @Volatile private var over = false

    init {
        // mpv refuses to start where a decimal point could be a comma, and Java sets that from the computer's language.
        if (!Platform.isWindows()) Native.load(Platform.C_LIBRARY_NAME, LibMpv.C::class.java).setlocale(if (Platform.isMac()) 4 else 1, "C")
        handle = checkNotNull(lib.mpv_create()) { "mpv didn't start" }
    }

    fun option(name: String, value: String) { lib.mpv_set_option_string(handle, name, value) }

    fun start(vararg observed: Pair<String, Int>) {
        val code = lib.mpv_initialize(handle)
        if (code < 0) { lib.mpv_terminate_destroy(handle); error("mpv didn't start: $code") }
        observed.forEach { (name, format) -> lib.mpv_observe_property(handle, 0, name, format) }
        thread = Thread(::listen, "mpv reports").apply { isDaemon = true; start() }
    }

    fun set(name: String, value: String) = command("set", name, value)
    /** Waits for it, for what has to be so before the next thing is done. */
    fun setNow(name: String, value: String) { if (!over) lib.mpv_set_property_string(handle, name, value) }
    fun get(name: String): String? {
        if (over) return null
        val text = lib.mpv_get_property_string(handle, name) ?: return null
        return text.getString(0, "UTF-8").also { lib.mpv_free(text) }
    }
    /** Done in order, without waiting. */
    fun command(vararg args: String) { if (!over) lib.mpv_command_async(handle, 0, arrayOf(*args, null)) }

    /** [options] is mpv's own list, such as "start=10.0". */
    fun open(url: String, options: String) {
        // From version 0.38 on, there's a place in the playlist before the options.
        if (lib.mpv_client_api_version() >= 0x20003) command("loadfile", url, "replace", "-1", options) else command("loadfile", url, "replace", options)
    }

    fun close() {
        if (over) return
        over = true
        lib.mpv_wakeup(handle)
        thread?.join(5_000)
        lib.mpv_terminate_destroy(handle)
    }

    private fun listen() {
        while (!over) {
            val event = lib.mpv_wait_event(handle, 1.0)
            val data = event.getPointer(16)
            when (event.getInt(0)) {
                LibMpv.EVENT_SHUTDOWN -> return
                LibMpv.EVENT_FILE_LOADED -> watcher.loaded()
                LibMpv.EVENT_PLAYBACK_RESTART -> watcher.drawing()
                LibMpv.EVENT_END_FILE -> watcher.ended(data.getInt(0), data.getInt(4))
                LibMpv.EVENT_PROPERTY_CHANGE -> {
                    val value = data.getPointer(16)
                    watcher.changed(data.getPointer(0).getString(0), when (data.getInt(8)) {
                        LibMpv.FORMAT_FLAG -> value.getInt(0).toDouble()
                        LibMpv.FORMAT_DOUBLE -> value.getDouble(0)
                        else -> null
                    })
                }
            }
        }
    }
}

/** A list of settings for mpv's drawing, laid out as it wants them. Keeps what it points at. */
internal class RenderParams(vararg params: Pair<Int, Pointer>) {
    private val kept = params.toList()
    val pointer = Memory(16L * (params.size + 1)).apply {
        clear()
        kept.forEachIndexed { i, (type, data) -> setInt(16L * i, type); setPointer(16L * i + 8, data) }
    }

    companion object {
        const val API_TYPE = 1
        const val GL_INIT = 2
        const val GL_FBO = 3
        const val SW_SIZE = 17
        const val SW_FORMAT = 18
        const val SW_STRIDE = 19
        const val SW_POINTER = 20

        fun text(value: String): Memory = Memory(value.length + 1L).apply { setString(0, value) }
        fun numbers(vararg values: Int): Memory = Memory(4L * values.size).apply { write(0, values, 0, values.size) }
    }
}
