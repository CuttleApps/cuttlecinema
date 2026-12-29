package io.github.shoalapps.common.player.cast

/*
 * The phone app can play on a TV, with a library that's only built for Android. This stands in for it until
 * there's one for computers: there's never a TV.
 */

class WebFile(val url: String, val headers: Map<String, String>)

sealed interface CastSource {
    class Web(val url: String, val mimeType: String, val headers: Map<String, String> = emptyMap()) : CastSource
    class File(val file: WebFile, val mimeType: String) : CastSource
}

class CastVideo(val title: String, val source: CastSource, val subtitle: String? = null, val artwork: String? = null)

object Casting {
    class Left(val key: Any, val positionMs: Long)

    val on get() = false
    val key: Any? get() = null
    var left: Left? = null
    var onEnded: ((key: Any) -> Unit)? = null
    fun play(key: Any, video: CastVideo, startMs: Long = 0) {}
    fun refuse() {}
    fun leave() {}

    val remote = Remote()
    class Remote {
        val playing get() = false
        val waiting get() = false
        val ended get() = false
        val positionMs get() = 0L
        val durationMs get() = 0L
        fun toggle() {}
        fun pause() {}
        fun seekTo(ms: Long) {}
        fun hold(fast: Boolean) = false
    }
}
