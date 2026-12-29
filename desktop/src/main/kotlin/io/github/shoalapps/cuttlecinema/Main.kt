@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.shoalapps.cuttlecinema

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.shoalapps.cuttlecinema.data.CategoryRow
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.ui.CategoryPage
import io.github.shoalapps.cuttlecinema.ui.CinemaTheme
import io.github.shoalapps.cuttlecinema.ui.LogPage
import io.github.shoalapps.cuttlecinema.ui.NuvioPage
import io.github.shoalapps.cuttlecinema.ui.SearchPage
import io.github.shoalapps.cuttlecinema.ui.ServerPage
import io.github.shoalapps.cuttlecinema.ui.SettingsPage
import io.github.shoalapps.cuttlecinema.ui.Shelves
import io.github.shoalapps.cuttlecinema.ui.SmallFilm
import io.github.shoalapps.cuttlecinema.ui.SourcesPage
import io.github.shoalapps.cuttlecinema.ui.Theatre
import io.github.shoalapps.cuttlecinema.ui.TheatreView
import io.github.shoalapps.cuttlecinema.ui.TitlePage
import io.github.shoalapps.cuttlecinema.ui.whenPicked
import java.awt.Dimension
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.delay
import okio.Path.Companion.toOkioPath

/** Where you are. Tabs are the ones on the left; the others are opened from them. */
sealed interface Place {
    enum class Tab(val label: String, val on: ImageVector, val off: ImageVector) : Place {
        HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home), FILMS("Films", Icons.Rounded.Movie, Icons.Outlined.Movie), SHOWS("Shows", Icons.Rounded.Tv, Icons.Outlined.Tv),
        SEARCH("Search", Icons.Rounded.Search, Icons.Rounded.Search), SOURCES("Sources", Icons.Rounded.Extension, Icons.Outlined.Extension), SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
    }
    data class Category(val key: String) : Place
    data object Server : Place
    data object Nuvio : Place
    data object Log : Place
}

/** What the window shows. The film and its page come over whatever place is behind them. */
class Cinema(val vm: PlayerModel) {
    val places = mutableStateListOf<Place>(Place.Tab.HOME)
    val place get() = places.last()
    var query by mutableStateOf("")
    /** The page of what's open in the player. */
    var page by mutableStateOf(false)
    /** The film fills the window. */
    var theatre by mutableStateOf(false)
    var small by mutableStateOf(false)
    var full by mutableStateOf(false)
    var link by mutableStateOf<String?>(null)
    val controls = Theatre(vm)

    init { whenPicked = { theatre = true } }

    /** Something is on or about to be. */
    val watching get() = vm.started || vm.playWhenFound

    fun go(tab: Place.Tab) { places.clear(); places += tab; leave() }
    fun open(place: Place) { places += place }

    fun open(title: Title, episode: String? = null) { small = false; vm.open(title, episode); page = true }

    /** The page goes, and what's playing carries on in the corner. */
    private fun leave() {
        theatre = false
        full = false
        page = false
        if (!watching) vm.close()
    }

    fun back() {
        when {
            small -> { small = false; theatre = watching }
            full -> full = false
            theatre && controls.side != null -> controls.side = null
            theatre -> theatre = false
            page -> leave()
            places.size > 1 -> places.removeLast()
            place != Place.Tab.HOME -> go(Place.Tab.HOME)
        }
    }

    fun close() { small = false; theatre = false; full = false; page = false; vm.close() }

    /** True when the key was for us. */
    fun key(e: KeyEvent): Boolean {
        if (theatre && controls.menus > 0) return false
        if (e.type != KeyEventType.KeyDown) return false
        if ((e.isCtrlPressed || e.isMetaPressed) && e.key == Key.F) { go(Place.Tab.SEARCH); return true }
        if (e.key == Key.F5) { AppGraph.catalogues.refresh(); AppGraph.sync.refresh(); return true }
        if (e.isCtrlPressed || e.isMetaPressed) return false
        if (e.key == Key.Escape) { back(); return true }
        when (e.key) {
            Key.MediaPlayPause -> { if (watching) vm.togglePlay(); return watching }
            Key.MediaNext -> { controls.next(); return watching }
        }
        // Elsewhere these are for whatever is being typed in.
        if (!theatre) return false
        when (e.key) {
            Key.Spacebar, Key.K -> { vm.togglePlay(); controls.touch() }
            Key.DirectionLeft -> controls.jump(if (e.isShiftPressed) -60 else -10)
            Key.DirectionRight -> controls.jump(if (e.isShiftPressed) 60 else 10)
            Key.DirectionUp -> controls.volume(5f)
            Key.DirectionDown -> controls.volume(-5f)
            Key.M -> controls.mute()
            Key.F -> full = !full
            Key.S -> vm.skip?.let(vm::skip) ?: if (vm.skipped != null) vm.unskip() else return false
            Key.N -> controls.next()
            Key.C -> controls.subtitles()
            Key.LeftBracket -> controls.speed(-0.1f)
            Key.RightBracket -> controls.speed(0.1f)
            Key.Z -> controls.fill()
            Key.P -> { full = false; small = true }
            else -> return false
        }
        return true
    }
}

private fun picture(name: String) = BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Cinema::class.java.getResourceAsStream("/$name")!!.readBytes()).toComposeImageBitmap())

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--check") return SelfCheck.run(File(args[1]), File(args[2]))
    val link = args.firstOrNull { "://" in it }
    val only = OnlyOne.start(Folders.kept, link) ?: return
    Signals.remember()
    Libtorrent.unpack(File(Folders.kept, "libtorrent"))
    // Linux gives the window this name to group it by.
    System.setProperty("apple.awt.application.name", "CuttleCinema")
    runCatching {
        val kit = java.awt.Toolkit.getDefaultToolkit()
        kit.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(kit, "cuttlecinema")
    }
    val before = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e -> runCatching { AppGraph.log.crashed(e) }; if (before != null) before.uncaughtException(t, e) else e.printStackTrace() }
    thread(isDaemon = true) {
        // Left behind if the app was ended by force.
        File(Folders.cache, "torrents").deleteRecursively()
        File(Folders.cache, "films").deleteRecursively()
        Folders.cache.listFiles { f -> f.name.startsWith("sound-") }?.forEach { it.delete() }
    }
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { AppGraph.http })) }
            .diskCache { DiskCache.Builder().directory(File(Folders.cache, "pictures").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
            .crossfade(true).build()
    }
    val dark = systemIsDark() ?: true
    application {
        val cinema = remember { Cinema(AppGraph.player).also { it.link = link } }
        val icon = remember { picture("icon.png") }
        val settings by AppGraph.store.settings.collectAsState()
        val memory = AppGraph.window
        val state = rememberWindowState(
            if (memory.state.maximised) WindowPlacement.Maximized else WindowPlacement.Floating, position = WindowPosition(Alignment.Center),
            size = DpSize(memory.state.width.dp, memory.state.height.dp),
        )
        val leave = {
            cinema.vm.close()
            Awake.keep(false)
            SharedPreferences.finish()
            exitApplication()
        }
        Follow(cinema)
        Window(leave, state, visible = !cinema.small, title = "CuttleCinema", icon = icon, onPreviewKeyEvent = cinema::key) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(720, 480)
                only.listen { said -> java.awt.EventQueue.invokeLater { cinema.small = false; if (said != null) cinema.link = said; state.isMinimized = false; window.toFront(); window.requestFocus() } }
            }
            var was by remember { mutableStateOf(state.placement) }
            LaunchedEffect(cinema.full) {
                if (cinema.full) { was = state.placement; state.placement = WindowPlacement.Fullscreen } else if (state.placement == WindowPlacement.Fullscreen) state.placement = was
            }
            LaunchedEffect(Unit) {
                // Some desktops count the frame and some don't, so it would shrink a little at every start.
                fun near(size: DpSize, it: WindowMemory.State) = abs(size.width.value - it.width) < 48 && abs(size.height.value - it.height) < 48
                snapshotFlow { state.placement to state.size }.collect { (placement, size) ->
                    if (placement == WindowPlacement.Floating && size.isSpecified()) memory.change { if (near(size, it)) it.copy(maximised = false) else it.copy(width = size.width.value.toInt(), height = size.height.value.toInt(), maximised = false) }
                    if (placement == WindowPlacement.Maximized) memory.change { it.copy(maximised = true) }
                }
            }
            // Back to the window after a while elsewhere: what was watched on the phone meanwhile belongs here too.
            val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(focused) { if (focused) AppGraph.sync.refreshIfOld() }
            CinemaTheme(settings, dark) { Inside(cinema) }
        }
        if (cinema.small) Window(
            { cinema.close() }, rememberWindowState(size = DpSize(480.dp, 270.dp), position = WindowPosition(Alignment.BottomEnd)),
            title = "CuttleCinema", icon = icon, undecorated = true, alwaysOnTop = true, onPreviewKeyEvent = cinema::key,
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(240, 135) }
            CinemaTheme(settings, dark) { WindowDraggableArea { SmallFilm(cinema.vm, Modifier.fillMaxSize(), { cinema.small = false; cinema.theatre = true }, cinema::close) } }
        }
    }
    // What's left are mpv's and libtorrent's own threads, and there's nothing for them to do.
    Runtime.getRuntime().halt(0)
}

private fun DpSize.isSpecified() = this != DpSize.Unspecified && width.value.isFinite() && height.value.isFinite()

/** Keeps the window in step with what plays. */
@Composable
private fun Follow(cinema: Cinema) {
    val vm = cinema.vm
    LaunchedEffect(Unit) {
        AppGraph.sync.refreshIfOld()
        while (true) { delay(5 * 60_000); AppGraph.sync.refreshIfOld() }
    }
    LaunchedEffect(cinema.watching) {
        // Whatever starts to play takes the window, unless it's the next episode in a small one.
        if (cinema.watching) { if (!cinema.small) { cinema.page = true; cinema.theatre = true } }
        else { cinema.theatre = false; cinema.full = false; cinema.small = false }
    }
    // A film that ended leaves the corner. An episode may be followed by the next.
    val over = vm.started && !cinema.theatre && !vm.buffering && !vm.isPlaying && !vm.playWhenFound && vm.error == null && !vm.player.loaded
    LaunchedEffect(over, cinema.page) { if (over) { delay(4_000); if (!cinema.page) cinema.close() } }
    LaunchedEffect(vm.awake) { Awake.keep(vm.awake) }
    val torrent = vm.torrentStatus
    LaunchedEffect(torrent) { if (torrent != null) Signals.restore() }
    LaunchedEffect(cinema.link) { if (cinema.link != null) cinema.go(Place.Tab.SOURCES) }
}

@Composable
private fun Inside(cinema: Cinema) {
    val vm = cinema.vm
    Box(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { if (it.button == PointerButton.Back) cinema.back() }) {
        if (cinema.theatre && cinema.watching) TheatreView(vm, cinema.controls, cinema.full, { cinema.full = !cinema.full }, { cinema.full = false; cinema.small = true }, { cinema.full = false; cinema.theatre = false })
        else {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Image(remember { picture("mark.png") }, "CuttleCinema", Modifier.padding(top = 20.dp, bottom = 12.dp).size(40.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary))
                    Place.Tab.entries.forEach { tab ->
                        if (tab == Place.Tab.SETTINGS) Spacer(Modifier.weight(1f))
                        val on = cinema.places.first() == tab && !cinema.page
                        NavigationRailItem(on, { cinema.go(tab) }, { Icon(if (on) tab.on else tab.off, null) }, Modifier.padding(vertical = 2.dp).testTag("tab-${tab.name.lowercase()}"), label = { Text(tab.label) })
                    }
                    Spacer(Modifier.height(12.dp))
                }
                val shown = if (cinema.page && vm.title != null) null else cinema.place
                val kept = rememberSaveableStateHolder()
                AnimatedContent(shown, Modifier.weight(1f).fillMaxHeight(), transitionSpec = { fadeIn(tween(200, 60)) togetherWith fadeOut(tween(90)) }) { place ->
                    if (place == null) TitlePage(vm, { cinema.theatre = true }, cinema::back) else kept.SaveableStateProvider(place.toString()) { Shown(cinema, place) }
                }
            }
            if (vm.started && !cinema.small) Surface(Modifier.align(Alignment.BottomEnd).padding(24.dp).size(384.dp, 216.dp), RoundedCornerShape(16.dp), shadowElevation = 12.dp) {
                SmallFilm(vm, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)), { cinema.page = true; cinema.theatre = true }, cinema::close)
            }
        }
        if (vm.torrentAsk != null) AlertDialog(
            { vm.answerTorrentNotice(false) }, title = { Text("Before your first torrent") },
            text = { Text("A torrent comes from other people instead of a site. They can see your internet address, and your computer sends them parts of the video while you watch. It stops when you close the video.\n\nOnly play what you're allowed to share. You can turn torrents off in Settings.") },
            confirmButton = { Button({ vm.answerTorrentNotice(true) }) { Text("Play") } }, dismissButton = { TextButton({ vm.answerTorrentNotice(false) }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Shown(cinema: Cinema, place: Place) {
    val open: (Title, String?) -> Unit = cinema::open
    val all: (CategoryRow) -> Unit = { cinema.open(Place.Category(it.key)) }
    val sources = { cinema.go(Place.Tab.SOURCES) }
    when (place) {
        Place.Tab.HOME -> Shelves(null, open, sources, all)
        Place.Tab.FILMS -> Shelves("movie", open, sources, all)
        Place.Tab.SHOWS -> Shelves("series", open, sources, all)
        Place.Tab.SEARCH -> SearchPage(cinema.query, { cinema.query = it }) { open(it, null) }
        Place.Tab.SOURCES -> SourcesPage(cinema.link, { cinema.link = null }) { cinema.open(Place.Server) }
        Place.Tab.SETTINGS -> SettingsPage({ cinema.open(Place.Nuvio) }) { cinema.open(Place.Log) }
        is Place.Category -> AppGraph.catalogues.row(place.key)?.let { CategoryPage(it, cinema::back) { t -> open(t, null) } }
        Place.Server -> ServerPage(cinema::back)
        Place.Nuvio -> NuvioPage(cinema::back)
        Place.Log -> LogPage(cinema::back)
    }
}
