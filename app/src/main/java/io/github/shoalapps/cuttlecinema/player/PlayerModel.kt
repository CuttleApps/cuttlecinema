package io.github.shoalapps.cuttlecinema.player

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.shoalapps.cuttlecinema.data.SourceException
import io.github.shoalapps.cuttlecinema.data.Episode
import io.github.shoalapps.cuttlecinema.data.ErrorLog
import io.github.shoalapps.cuttlecinema.data.Fault
import io.github.shoalapps.cuttlecinema.data.Merge
import io.github.shoalapps.cuttlecinema.data.Source
import io.github.shoalapps.cuttlecinema.data.Step
import io.github.shoalapps.cuttlecinema.data.Store
import io.github.shoalapps.cuttlecinema.data.SubtitleLink
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.data.TitlePage
import io.github.shoalapps.cuttlecinema.data.Version
import io.github.shoalapps.cuttlecinema.data.Watching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What's open in the player sheet: the title, its episodes and versions, and the playback itself. */
class PlayerModel(context: Context, private val scope: CoroutineScope, private val store: Store, private val log: ErrorLog) : MpvEngine.Events {
    // ---------------- The sheet, as in CuttleTube ----------------
    /** 0 is the mini player, 1 is the open page. */
    val expand = Animatable(0f)
    var sheetVisible by mutableStateOf(false); private set
    var sheetTarget = 1f; private set
    var sheetNonce by mutableIntStateOf(0); private set
    var fullscreen by mutableStateOf(false)

    fun showSheet(target: Float) { sheetVisible = true; sheetTarget = target; sheetNonce++ }
    fun collapse() { fullscreen = false; showSheet(0f) }
    /** The finger already moved the sheet; just remember where it's heading. */
    fun restSheet(target: Float) { sheetTarget = target }

    // ---------------- What's open ----------------
    /** Everything the sources know about it, merged. */
    var title by mutableStateOf<Title?>(null); private set
    var episodes by mutableStateOf<List<Episode>>(emptyList()); private set
    private var episodeKey by mutableStateOf<String?>(null)
    val episode: Episode? get() = episodeKey?.let { k -> episodes.firstOrNull { it.key == k } }
    /** Sources still to say what they know about it. */
    private var detailsWaiting by mutableIntStateOf(0)
    val loadingPage get() = detailsWaiting > 0
    /** Each source's versions, in the order the sources are in. */
    var versions by mutableStateOf<List<SourceVersions>>(emptyList()); private set
    val loadingVersions get() = versions.any { it.loading }
    /** What's in the player. Null until something is played. */
    var playing by mutableStateOf<Version?>(null); private set
    var subtitles by mutableStateOf<List<SubtitleLink>>(emptyList()); private set
    /** Play was pressed before there was a version to play. */
    var playWhenFound by mutableStateOf(false); private set

    private val detailJobs = mutableListOf<Job>()
    private val pages = HashMap<String, TitlePage>()
    private val versionJobs = HashMap<String, Job>()
    private var subtitleJob: Job? = null
    private var saver: Job? = null

    private var engine: MpvEngine? by mutableStateOf(null)
    private val app = context
    /** Started when first needed: it's a lot to load for someone who's only browsing. */
    val player: MpvEngine get() = engine ?: MpvEngine(app, this).also { engine = it }

    var onSessionChange: () -> Unit = {}

    val isPlaying get() = engine?.isPlaying == true
    val started get() = playing != null
    val error get() = engine?.error
    val positionMs get() = engine?.positionMs ?: 0
    val durationMs get() = engine?.durationMs ?: 0
    val bufferedMs get() = engine?.bufferedMs ?: 0
    val buffering get() = playWhenFound || engine?.buffering == true
    val firstFrame get() = engine?.firstFrame == true
    val speed get() = engine?.speed ?: 1f
    val tracks get() = engine?.tracks.orEmpty()
    val paused get() = engine?.paused ?: true
    val opening get() = engine?.opening == true

    val resume: Watching? get() = title?.let { store.position(it, episodeKey) }

    /** The picture shown where the video will be. */
    val artwork get() = episode?.thumbnail ?: title?.let { it.background ?: it.poster }
    /** Something can be played, or might be once the sources have answered. */
    val canPlay get() = loadingPage || loadingVersions || firstPlayable() != null

    /** Opens a title's page, at the episode with key [at] or where you left off. */
    fun open(next: Title, at: String? = null) {
        val same = title?.sameAs(next) == true
        showSheet(1f)
        // Opening what's already there brings it back rather than starting again.
        if (same && (at == null || at == episodeKey)) return
        stopPlayback()
        clear()
        title = next
        episodeKey = at ?: store.watching.value.firstOrNull { it.title.sameAs(next) }?.episodeKey
        findDetails(next)
        findVersions()
    }

    /** Asks every source at once. The page fills in as they answer, so a slow one holds nothing up. */
    private fun findDetails(opened: Title) {
        val sources = store.sources.value.map { it.source }
        val able = sources.filter { it.detailsKey(opened) != null }
        detailsWaiting = able.size
        able.forEach { source ->
            detailJobs += scope.launch {
                try {
                    source.details(opened)?.let { pages[source.key] = it }
                } catch (e: SourceException) {
                    // The page does without it. Its versions say what's wrong, if it has any.
                } finally {
                    if (isActive) {
                        detailsWaiting--
                        // Always merged in the sources' order, so who answers first makes no difference.
                        val known = sources.mapNotNull { pages[it.key] }
                        if (known.isNotEmpty()) {
                            val page = known.reduce(Merge::pages)
                            // It keeps the name you tapped, whatever the others call it.
                            title = Merge.titles(page.title, opened).copy(name = opened.name.ifEmpty { page.title.name })
                            episodes = page.episodes
                        }
                        // Where you left off may be an episode that only a slower source knows about.
                        if (episode == null && (episodeKey == null || !loadingPage)) episodeKey = episodes.firstOrNull()?.key
                        findVersions()
                    }
                }
            }
        }
    }

    fun choose(next: Episode) {
        if (next.key == episodeKey) return
        stopPlayback()
        clearVersions()
        episodeKey = next.key
        findVersions()
    }

    val nextEpisode: Episode? get() = episode?.let { now -> episodes.getOrNull(episodes.indexOf(now) + 1) }

    private fun clearVersions() {
        versionJobs.values.forEach { it.cancel() }
        versionJobs.clear()
        subtitleJob?.cancel()
        versions = emptyList()
        subtitles = emptyList()
        playWhenFound = false
    }

    private fun clear() {
        detailJobs.forEach { it.cancel() }
        detailJobs.clear()
        pages.clear()
        detailsWaiting = 0
        clearVersions()
        episodes = emptyList()
        episodeKey = null
    }

    /**
     * Asks each source for its versions, each on its own. Called again whenever more is known about
     * the title, and then only asks the sources that can now be asked something new.
     */
    private fun findVersions() {
        val title = title ?: return
        val episode = episode
        // A show is watched an episode at a time, and its episodes aren't known yet.
        if (episode == null && (title.type == "series" || episodeKey != null)) return
        val before = versions.associateBy { it.source.key }
        val asks = mutableListOf<SourceVersions>()
        versions = store.sources.value.mapNotNull { (source) ->
            val ask = source.versionsKey(title, episode)
            // Sent along with the details, so there's nothing to wait for.
            val sent = pages[source.key]?.episodes?.firstOrNull { it.key == episode?.key }?.versions.orEmpty()
            val known = before[source.key]
            when {
                ask == null -> if (sent.isEmpty()) null else SourceVersions(source, null, sent)
                known?.ask == ask -> known
                else -> SourceVersions(source, ask, sent, loading = true).also { asks += it }
            }
        }
        asks.forEach { entry ->
            versionJobs.remove(entry.source.key)?.cancel()
            versionJobs[entry.source.key] = scope.launch {
                val answer = try {
                    entry.copy(versions = (entry.versions + entry.source.versions(title, episode)).distinct(), loading = false)
                } catch (e: SourceException) { entry.copy(problem = e.message, loading = false) }
                versions = versions.map { if (it.source.key == entry.source.key) answer else it }
                playIfWaiting()
            }
        }
        if (versions.isEmpty() && !loadingPage) log.failed(null, Step.VERSIONS, title.type, Fault.NO_ADDON)
        playIfWaiting()
    }

    /** Why nothing was asked for streams. */
    val noStreams get() =
        if (store.sources.value.none { it.source.hasStreams }) "None of your add-ons give streams. They only have lists, descriptions or subtitles, so add one that gives streams too."
        else "None of your add-ons that give streams cover this one."

    fun retry(entry: SourceVersions) {
        versions = versions.filterNot { it.source.key == entry.source.key }
        findVersions()
    }

    private fun firstPlayable() = versions.firstNotNullOfOrNull { s -> s.versions.firstOrNull { it.kind == Version.Kind.PLAY } }

    private fun playIfWaiting() {
        if (!playWhenFound) return
        val first = firstPlayable()
        if (first != null) play(first) else if (!canPlay) playWhenFound = false
    }

    /** The big play button: the first version there is, or the first to arrive. */
    fun playFirst() { playWhenFound = true; playIfWaiting() }

    fun play(next: Version) {
        if (next.kind != Version.Kind.PLAY) return
        val title = title ?: return
        // Changing version part way through carries on from the same place.
        val at = if (playing != null && positionMs > 0 && !finished) positionMs else resume?.positionMs ?: 0
        savePosition()
        finished = false
        playWhenFound = false
        playing = next
        subtitles = next.subtitles
        player.play(next.url, next.headers, at)
        subtitleJob?.cancel()
        subtitleJob = scope.launch {
            store.sources.value.forEach { (source) ->
                launch {
                    try { subtitles = (subtitles + source.subtitles(title, episode, next)).distinctBy { it.url } } catch (e: SourceException) { }
                }
            }
        }
        saver?.cancel()
        saver = scope.launch {
            while (isActive) { delay(10_000); if (isPlaying) savePosition() }
        }
    }

    /** Played to the end, so playing it again starts from the beginning. */
    private var finished = false

    fun togglePlay() {
        when {
            playing == null -> playFirst()
            isPlaying || (opening && !paused) -> { player.pause(); savePosition() }
            // Finished, or failed: start the same version again.
            !player.loaded && !opening -> playing?.let(::play)
            else -> player.resume()
        }
    }

    fun pause() { if (started) { player.pause(); savePosition() } }
    fun seekTo(ms: Long) { player.seekTo(ms); savePosition() }
    fun seekBy(ms: Long) { player.seekTo(positionMs + ms, exact = true) }
    fun changeSpeed(value: Float) = player.changeSpeed(value)

    private var speedBeforeHold: Float? = null
    /** Double speed for as long as a finger is held on the video. */
    fun holdFast(held: Boolean): Boolean {
        if (held) {
            if (!isPlaying) return false
            speedBeforeHold = speed
            player.changeSpeed(2f)
            return true
        }
        speedBeforeHold?.let { player.changeSpeed(it) }
        speedBeforeHold = null
        return false
    }

    fun selectAudio(track: Track) = player.selectAudio(track.id)
    fun selectSubtitles(track: Track?) = player.selectSubtitles(track?.id)
    fun addSubtitles(link: SubtitleLink) = player.addSubtitles(link.url, Tracks.languageName(link.lang))

    fun savePosition() {
        val title = title ?: return
        if (engine?.loaded != true) return
        store.watched(Watching(title, episodeKey, episode?.label.orEmpty(), positionMs, durationMs))
    }

    private fun stopPlayback() {
        savePosition()
        saver?.cancel()
        subtitleJob?.cancel()
        playing = null
        engine?.stop()
        onSessionChange()
    }

    fun close() {
        stopPlayback()
        clear()
        fullscreen = false
        sheetVisible = false
        title = null
        scope.launch { expand.snapTo(0f) }
    }

    override fun onFailed(code: Int) {
        val from = versions.firstOrNull { s -> s.versions.any { it == playing } }
        log.failed(from?.source?.key, Step.PLAYING, title?.type, Fault.PLAYER, code)
    }

    override fun onChanged() = onSessionChange()

    override fun onEnded() {
        finished = true
        saver?.cancel()
        title?.let(store::forget)
        // The next episode is lined up but waits for a tap: its first version isn't always the kind that was playing.
        nextEpisode?.let(::choose)
    }
}

/** What one source has to watch. */
data class SourceVersions(
    val source: Source,
    /** What it was asked, so it isn't asked the same thing twice. */
    val ask: String?,
    val versions: List<Version> = emptyList(),
    val loading: Boolean = false,
    val problem: String? = null,
)
