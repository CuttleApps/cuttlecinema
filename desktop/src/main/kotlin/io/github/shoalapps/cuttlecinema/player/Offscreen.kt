package io.github.shoalapps.cuttlecinema.player

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.GDI32
import com.sun.jna.platform.win32.OpenGL32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinGDI
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * The graphics card, without a window to draw in. mpv draws each picture with it, and it's read back
 * for the app's own window, so the buttons can be on top of it. All of it belongs to one thread.
 */
internal abstract class Offscreen {
    abstract fun address(name: String): Pointer?
    abstract fun close()

    private val functions = HashMap<String, Function>()
    private fun gl(name: String, vararg args: Any?) { function(name).invoke(Void.TYPE, args) }
    private fun function(name: String) = functions.getOrPut(name) { Function.getFunction(checkNotNull(address(name)) { "$name is missing" }, if (Platform.isWindows() && !Platform.is64Bit()) Function.ALT_CONVENTION else Function.C_CONVENTION) }

    val card: String get() = (function("glGetString").invoke(Pointer::class.java, arrayOf<Any>(0x1F01)) as Pointer?)?.getString(0).orEmpty()

    var target = 0; private set
    private var texture = 0
    private var width = 0
    private var height = 0

    fun resize(width: Int, height: Int) {
        if (width == this.width && height == this.height) return
        val name = IntByReference()
        if (texture == 0) {
            gl("glGenTextures", 1, name); texture = name.value
            gl("glGenFramebuffers", 1, name); target = name.value
        }
        gl("glBindTexture", TEXTURE_2D, texture)
        gl("glTexImage2D", TEXTURE_2D, 0, RGBA8, width, height, 0, RGBA, UNSIGNED_BYTE, null)
        gl("glTexParameteri", TEXTURE_2D, 0x2801, 0x2601)
        gl("glTexParameteri", TEXTURE_2D, 0x2800, 0x2601)
        gl("glBindTexture", TEXTURE_2D, 0)
        gl("glBindFramebuffer", FRAMEBUFFER, target)
        gl("glFramebufferTexture2D", FRAMEBUFFER, 0x8CE0, TEXTURE_2D, texture, 0)
        val state = function("glCheckFramebufferStatus").invokeInt(arrayOf<Any>(FRAMEBUFFER))
        gl("glBindFramebuffer", FRAMEBUFFER, 0)
        check(state == 0x8CD5) { "No room for a picture: $state" }
        this.width = width
        this.height = height
    }

    fun read(into: Pointer) {
        gl("glBindFramebuffer", FRAMEBUFFER, target)
        gl("glPixelStorei", 0x0D05, 4)
        gl("glReadPixels", 0, 0, width, height, RGBA, UNSIGNED_BYTE, into)
        gl("glBindFramebuffer", FRAMEBUFFER, 0)
    }

    companion object {
        private const val TEXTURE_2D = 0x0DE1
        private const val FRAMEBUFFER = 0x8D40
        private const val RGBA = 0x1908
        private const val RGBA8 = 0x8058
        private const val UNSIGNED_BYTE = 0x1401

        /** Null when there's no card, or none that can be used like this. */
        fun open(): Offscreen? = runCatching {
            when {
                Platform.isWindows() -> OnWindows()
                Platform.isMac() -> OnMac()
                else -> WithEgl()
            }
        }.getOrNull()
    }
}

/** Linux, on X11 and Wayland alike. */
private class WithEgl : Offscreen() {
    private val egl = NativeLibrary.getInstance("libEGL.so.1")
    private fun int(name: String, vararg args: Any?) = egl.getFunction(name).invokeInt(args)
    private fun pointer(name: String, vararg args: Any?) = egl.getFunction(name).invokePointer(args)
    private val display: Pointer
    private val surface: Pointer
    private val context: Pointer

    init {
        display = checkNotNull(pointer("eglGetDisplay", Pointer.NULL))
        check(int("eglInitialize", display, null, null) != 0)
        check(int("eglBindAPI", 0x30A2) != 0)
        val config = PointerByReference()
        val count = IntByReference()
        // Somewhere to draw that isn't on screen, with OpenGL.
        val wanted = intArrayOf(0x3033, 0x0001, 0x3040, 0x0008, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3038)
        check(int("eglChooseConfig", display, wanted, config, 1, count) != 0 && count.value > 0)
        surface = checkNotNull(pointer("eglCreatePbufferSurface", display, config.value, intArrayOf(0x3057, 16, 0x3056, 16, 0x3038)))
        // 3.2 or newer, without what's out of date; or whatever there is.
        val modern = pointer("eglCreateContext", display, config.value, null, intArrayOf(0x3098, 3, 0x30FB, 2, 0x30FD, 1, 0x3038))
        context = checkNotNull(modern ?: pointer("eglCreateContext", display, config.value, null, intArrayOf(0x3038)))
        check(int("eglMakeCurrent", display, surface, surface, context) != 0)
    }

    override fun address(name: String): Pointer? = pointer("eglGetProcAddress", name)

    // The display is shared with whatever else in the app uses it, so it's left open.
    override fun close() {
        int("eglMakeCurrent", display, null, null, null)
        int("eglDestroyContext", display, context)
        int("eglDestroySurface", display, surface)
    }
}

private class OnWindows : Offscreen() {
    private val own = NativeLibrary.getInstance("opengl32")
    // Windows only gives a card to a window, so there's a small one that's never shown.
    private val window = checkNotNull(User32.INSTANCE.CreateWindowEx(0, "STATIC", "", 0, 0, 0, 16, 16, null, null, null, null))
    private val place = User32.INSTANCE.GetDC(window)
    private val context = run {
        val kind = WinGDI.PIXELFORMATDESCRIPTOR.ByReference().apply {
            nVersion = 1
            dwFlags = WinGDI.PFD_DRAW_TO_WINDOW or WinGDI.PFD_SUPPORT_OPENGL
            iPixelType = WinGDI.PFD_TYPE_RGBA.toByte()
            cColorBits = 32.toByte()
        }
        check(GDI32.INSTANCE.SetPixelFormat(place, GDI32.INSTANCE.ChoosePixelFormat(place, kind), kind))
        checkNotNull(OpenGL32.INSTANCE.wglCreateContext(place)).also { check(OpenGL32.INSTANCE.wglMakeCurrent(place, it)) }
    }

    // The oldest functions are only in Windows' own library, and the rest only in the card's.
    override fun address(name: String): Pointer? =
        OpenGL32.INSTANCE.wglGetProcAddress(name)?.takeIf { Pointer.nativeValue(it) !in -1L..3L } ?: runCatching { own.getGlobalVariableAddress(name) }.getOrNull()

    override fun close() {
        OpenGL32.INSTANCE.wglMakeCurrent(null, null)
        OpenGL32.INSTANCE.wglDeleteContext(context)
        User32.INSTANCE.ReleaseDC(window, place)
        User32.INSTANCE.DestroyWindow(window)
    }
}

private class OnMac : Offscreen() {
    private val gl = NativeLibrary.getInstance("/System/Library/Frameworks/OpenGL.framework/OpenGL")
    private fun int(name: String, vararg args: Any?) = gl.getFunction(name).invokeInt(args)
    private val context: Pointer

    init {
        val format = PointerByReference()
        // OpenGL 3.2, the card's own, any card.
        check(int("CGLChoosePixelFormat", intArrayOf(99, 0x3200, 73, 96, 0), format, IntByReference()) == 0 && format.value != null)
        val made = PointerByReference()
        check(int("CGLCreateContext", format.value, null, made) == 0)
        int("CGLDestroyPixelFormat", format.value)
        context = made.value
        check(int("CGLSetCurrentContext", context) == 0)
    }

    override fun address(name: String): Pointer? = runCatching { gl.getGlobalVariableAddress(name) }.getOrNull()
    override fun close() { int("CGLSetCurrentContext", Pointer.NULL); int("CGLDestroyContext", context) }
}
