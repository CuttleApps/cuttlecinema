package io.github.shoalapps.cuttlecinema.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps where you got to the same here, on your media servers and in Nuvio. */
class WatchSync(private val scope: CoroutineScope, private val store: Store, private val nuvio: NuvioAccount) {
    private var askedAt = 0L
    /** One at a time, so that "stopped" can't overtake "started". */
    private val turn = Mutex()

    fun refresh() {
        askedAt = System.currentTimeMillis()
        nuvio.sync()
        askServers()
    }

    /** Now and then while the app is open. Each has its own idea of what's old. */
    fun refreshIfOld() {
        nuvio.syncIfOld()
        if (System.currentTimeMillis() - askedAt > 10 * 60_000) { askedAt = System.currentTimeMillis(); askServers() }
    }

    private fun askServers() = store.sources.value.forEach { (source) ->
        // Home does without it. The error log has why.
        scope.launch { try { store.mergeWatching(source.watching()) } catch (e: SourceException) { } }
    }

    /** Marked by hand, for whoever keeps track of these episodes. */
    fun mark(title: Title, episodes: List<Episode>, watched: Boolean) {
        nuvio.marked(title, episodes, watched)
        store.sources.value.forEach { (source) -> scope.launch { turn.withLock { try { source.mark(title, episodes, watched) } catch (e: SourceException) { } } } }
    }

    fun tell(playback: Playback) {
        nuvio.watched(playback)
        val source = playback.source ?: return
        if (playback.version.own != null) scope.launch { turn.withLock { try { source.report(playback) } catch (e: SourceException) { } } }
    }
}
