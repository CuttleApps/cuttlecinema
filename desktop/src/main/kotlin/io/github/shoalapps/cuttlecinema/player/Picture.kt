package io.github.shoalapps.cuttlecinema.player

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Pixmap

/**
 * Has mpv draw into memory instead of a window of its own, in the size the picture has on screen. The graphics card
 * does it, which also brings the colours of HDR films into range. Without one that works, the processor does.
 */
internal class Picture(private val mpv: Mpv, private val show: (Image) -> Unit) {
    private val lib = LibMpv.it
    private val news = Semaphore(0)
    private val ready = CountDownLatch(1)
    @Volatile private var over = false
    @Volatile private var size = 0 to 0
    /** What draws, for the log and for tests. */
    @Volatile var by = "nothing"; private set

    // mpv holds on to this, so it has to stay.
    private val update = object : LibMpv.Update { override fun call(data: Pointer?) = news.release() }
    private val thread = Thread(::draw, "Picture").apply { isDaemon = true; start() }

    /** mpv gives up on a film's picture if it's opened before there's anything to draw it with. */
    fun awaitReady() { ready.await(10, TimeUnit.SECONDS) }

    fun resize(width: Int, height: Int) {
        val next = width.coerceIn(0, 7680) to height.coerceIn(0, 4320)
        if (next == size) return
        size = next
        news.release()
    }

    /** Draws the same picture once more. */
    fun again() { stale = true; news.release() }
    @Volatile private var stale = false

    fun close() {
        over = true
        news.release()
        thread.join(5_000)
    }

    private fun draw() {
        val way = System.getProperty("cinema.picture")
        var card = if (way == "processor") null else Offscreen.open()
        // A card that's only pretended by the processor is slower than asking the processor outright.
        if (card != null && way != "card" && PRETEND.any { it in card!!.card.lowercase() }) { card.close(); card = null }
        var context: Pointer? = null
        // Kept for as long as mpv may ask.
        val find = object : LibMpv.GetAddress { override fun call(data: Pointer?, name: String) = card?.address(name) }
        if (card != null) {
            val init = Memory(24).apply { clear(); setPointer(0, com.sun.jna.CallbackReference.getFunctionPointer(find)) }
            context = create(RenderParams(RenderParams.API_TYPE to RenderParams.text("opengl"), RenderParams.GL_INIT to init))
            // Works, but only just: some old drivers can't draw anywhere but in a window.
            if (context == null || runCatching { card!!.resize(16, 16) }.isFailure) {
                context?.let(lib::mpv_render_context_free)
                context = null
                runCatching { card!!.close() }
                card = null
            }
        }
        if (context == null) context = create(RenderParams(RenderParams.API_TYPE to RenderParams.text("sw")))
        by = card?.card ?: if (context != null) "processor" else "nothing"
        val made = context
        if (made != null) lib.mpv_render_context_set_update_callback(made, update, null)
        ready.countDown()
        if (made == null) return
        try { loop(made, card) } finally {
            lib.mpv_render_context_set_update_callback(made, null, null)
            lib.mpv_render_context_free(made)
            card?.close()
        }
    }

    private companion object { val PRETEND = listOf("llvmpipe", "softpipe", "swiftshader", "gdi generic", "software") }

    private fun create(params: RenderParams): Pointer? {
        val made = PointerByReference()
        return if (lib.mpv_render_context_create(made, mpv.handle, params.pointer) >= 0) made.value else null
    }

    private fun loop(context: Pointer, card: Offscreen?) {
        var drawn = 0 to 0
        var pixels = Memory(4)
        while (true) {
            news.acquire()
            news.drainPermits()
            if (over) return
            val fresh = lib.mpv_render_context_update(context) and 1L != 0L
            val (width, height) = size
            if (width < 2 || height < 2) {
                // Not on screen. mpv waits for each picture to be taken, so it's told that it was.
                if (fresh) { render(context, card, 2, 2, 8, pixels.takeIf { it.size() >= 16 } ?: Memory(16)); lib.mpv_render_context_report_swap(context) }
                continue
            }
            if (!fresh && !stale && drawn == size) continue
            stale = false
            // The processor's way is quicker with lines that start on a multiple of 64.
            val row = (width * 4 + 63) / 64 * 64
            val bytes = (if (card != null) width * 4L else row.toLong()) * height
            if (pixels.size() < bytes || pixels.size() > bytes * 4) pixels = Memory(bytes + 64)
            val at = pixels.share((64 - Pointer.nativeValue(pixels) % 64) % 64)
            if (!render(context, card, width, height, row, at)) continue
            lib.mpv_render_context_report_swap(context)
            drawn = width to height
            val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE, ColorSpace.sRGB)
            // Copied, so the next one can be drawn while this is still on screen.
            Pixmap.make(info, Pointer.nativeValue(at), if (card != null) width * 4 else row).use { show(Image.makeFromPixmap(it)) }
        }
    }

    private fun render(context: Pointer, card: Offscreen?, width: Int, height: Int, row: Int, into: Pointer): Boolean {
        if (card != null) {
            card.resize(width, height)
            val params = RenderParams(RenderParams.GL_FBO to RenderParams.numbers(card.target, width, height, 0x8058))
            if (lib.mpv_render_context_render(context, params.pointer) < 0) return false
            card.read(into)
            return true
        }
        val stride = Memory(8).apply { setLong(0, row.toLong()) }
        return lib.mpv_render_context_render(context, RenderParams(
            RenderParams.SW_SIZE to RenderParams.numbers(width, height), RenderParams.SW_FORMAT to RenderParams.text("rgb0"),
            RenderParams.SW_STRIDE to stride, RenderParams.SW_POINTER to into,
        ).pointer) >= 0
    }
}
