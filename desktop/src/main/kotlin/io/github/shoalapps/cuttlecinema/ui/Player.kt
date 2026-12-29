@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.shoalapps.cuttlecinema.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.player.Track
import io.github.shoalapps.cuttlecinema.player.Tracks
import io.github.shoalapps.cuttlecinema.player.formatDuration
import io.github.shoalapps.cuttlecinema.player.formatSpeed
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** The picture itself, as large as the room it's given. mpv draws it in exactly that size. */
@Composable
fun Film(vm: PlayerModel, modifier: Modifier = Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val engine = if (vm.started) vm.player else null
    DisposableEffect(engine, size) {
        engine?.resize(size.width, size.height)
        onDispose { }
    }
    DisposableEffect(engine) { onDispose { engine?.resize(0, 0) } }
    Canvas(modifier.onSizeChanged { size = it }.testTag("film")) {
        drawRect(Color.Black)
        // Only read here, so a new picture draws this and nothing else.
        val frame = engine?.frame ?: return@Canvas
        if (frame.isClosed) return@Canvas
        // While the window changes size the last picture still has the old one.
        val scale = minOf(this.size.width / frame.width, this.size.height / frame.height)
        val w = frame.width * scale
        val h = frame.height * scale
        val x = (this.size.width - w) / 2
        val y = (this.size.height - h) / 2
        drawIntoCanvas { it.nativeCanvas.drawImageRect(frame, Rect.makeWH(frame.width.toFloat(), frame.height.toFloat()), Rect.makeXYWH(x, y, w, h), SamplingMode.LINEAR, null, true) }
    }
}

private val noCursor by lazy { PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none")) }

enum class Side { EPISODES, STREAMS }

/** What the keys do, as well as the buttons. Goes up whenever one is used, to bring the controls up. */
class Theatre(private val vm: PlayerModel) {
    var touched by mutableIntStateOf(0); private set
    /** A word or two about what a key just did, such as "Volume 80%". */
    var said by mutableStateOf<String?>(null); private set
    var fills by mutableStateOf(false); private set

    /** Lists that are open. Until they close, keys are theirs. */
    var menus by mutableIntStateOf(0)
    /** What's beside the film. */
    var side by mutableStateOf<Side?>(null)

    fun touch() { touched++ }
    fun say(what: String) { said = what; touched++ }
    fun silent() { said = null }

    fun volume(by: Float) {
        vm.player.changeVolume(vm.player.volume + by)
        AppGraph.window.change { it.copy(volume = vm.player.volume) }
        say("Volume ${vm.player.volume.roundToInt()}%")
    }
    fun mute() { vm.player.mute(!vm.player.muted); say(if (vm.player.muted) "Muted" else "Sound on") }
    fun jump(seconds: Int) { vm.seekBy(seconds * 1000L); say(if (seconds > 0) "+$seconds s" else "−${-seconds} s") }
    fun speed(by: Float) { vm.changeSpeed((vm.speed + by).coerceIn(0.25f, 3f)); say("Speed ${formatSpeed((vm.speed + by).coerceIn(0.25f, 3f))}") }
    fun fill() { fills = !fills; vm.fill(if (fills) 1f else 0f); say(if (fills) "Fills the window" else "Whole picture") }
    fun next() { vm.nextEpisode?.let(vm::playEpisode) }
    /** Goes through the subtitles, and then none. */
    fun subtitles() {
        val all = vm.tracks.filter { it.kind == Track.Kind.SUBTITLES }
        if (all.isEmpty()) return say("No subtitles")
        val next = all.getOrNull(all.indexOfFirst { it.selected } + 1)
        vm.selectSubtitles(next)
        say(next?.let { "Subtitles: ${it.label}" } ?: "Subtitles off")
    }
}

/** The film with its controls on top, which go away when nobody touches anything. */
@Composable
fun TheatreView(vm: PlayerModel, theatre: Theatre, fullscreen: Boolean, onFullscreen: () -> Unit, onSmall: () -> Unit, onBack: () -> Unit) {
    val side = theatre.side
    DisposableEffect(theatre) { onDispose { theatre.side = null; theatre.menus = 0 } }
    var mouse by remember { mutableStateOf(Offset.Zero) }
    var awake by remember { mutableStateOf(true) }
    val over = vm.started && !vm.buffering && !vm.isPlaying && vm.error == null && !vm.player.loaded
    val stays = vm.paused || vm.buffering || vm.error != null || theatre.menus > 0 || side != null
    LaunchedEffect(theatre.touched, stays) {
        awake = true
        if (!stays) { delay(2_500); awake = false }
    }
    LaunchedEffect(theatre.said, theatre.touched) { if (theatre.said != null) { delay(1_200); theatre.silent() } }
    // Words move up out of the controls' way.
    var height by remember { mutableIntStateOf(0) }
    val low = with(LocalDensity.current) { 96.dp.toPx() }
    if (vm.started) {
        val engine = vm.player
        LaunchedEffect(engine, awake, height) { engine.raiseSubtitles(if (awake && height > 0) low / height else 0f) }
        DisposableEffect(engine) { onDispose { engine.raiseSubtitles(0f) } }
    }
    Row(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.weight(1f).fillMaxHeight().onSizeChanged { height = it.height }
                .pointerHoverIcon(if (awake) PointerIcon.Default else noCursor)
                .onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) {
                    // It's also said to have moved when only what's under it did.
                    val now = it.changes.first().position
                    if ((now - mouse).getDistance() > 1f) { mouse = now; theatre.touch() }
                }
                .onPointerEvent(PointerEventType.Scroll) { theatre.volume(if (it.changes.first().scrollDelta.y > 0) -5f else 5f) }
                .pointerInput(vm) { detectTapGestures(onDoubleTap = { onFullscreen() }, onTap = { if (theatre.side != null) theatre.side = null else vm.togglePlay() }) }
                .testTag("theatre"),
        ) {
            Film(vm, Modifier.fillMaxSize())
            if (!vm.firstFrame && vm.heldFrame == null) {
                AsyncImage(vm.artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.45f)
            }
            if (vm.buffering && !over) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(56.dp), color = Color.White)
                vm.torrentStatus?.let { Text(it, color = Color.White, modifier = Modifier.padding(top = 16.dp)) }
            }
            vm.error?.let { problem ->
                Column(Modifier.align(Alignment.Center).widthIn(max = 460.dp).testTag("problem"), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(problem, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(vm::togglePlay) { Text("Try again") }
                        OutlinedButton({ theatre.side = Side.STREAMS }) { Text("Other streams", color = Color.White) }
                    }
                }
            }
            if (over) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(vm::togglePlay, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Rounded.Replay, "Play again", Modifier.padding(20.dp).size(40.dp)) }
            }
            Fading(awake) { Controls(vm, theatre, fullscreen, onFullscreen, onSmall, onBack, { theatre.side = if (theatre.side == it) null else it }) { theatre.menus += if (it) 1 else -1 } }
            SkipButton(vm, Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (awake) 132.dp else 40.dp))
            Fading(theatre.said != null, Modifier.align(Alignment.TopCenter).padding(top = 72.dp)) {
                Surface(shape = RoundedCornerShape(20.dp), color = Color.Black.copy(alpha = 0.7f), contentColor = Color.White) { Text(theatre.said.orEmpty(), Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.titleMedium) }
            }
        }
        AnimatedVisibility(side != null, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            Surface(Modifier.width(400.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                val shown = remember(side != null) { side }
                Box {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        if ((side ?: shown) == Side.STREAMS) streams(vm)
                        else {
                            item { Text("Episodes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, top = 22.dp, bottom = 8.dp)) }
                            items(vm.episodes, key = { it.key }) { e ->
                                val chosen = e.key == vm.episode?.key
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(14.dp)).clickable { vm.playEpisode(e) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Picture(e.thumbnail, e.label, Modifier.width(112.dp).height(63.dp), 8.dp)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(e.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    IconButton({ theatre.side = null }, Modifier.align(Alignment.TopEnd).padding(12.dp)) { Icon(Icons.Rounded.Close, "Close") }
                }
            }
        }
    }
}

@Composable
private fun Fading(shown: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) = AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) { content() }

/** Skips an intro, recap or credits, or goes back to what was skipped by itself. */
@Composable
private fun SkipButton(vm: PlayerModel, modifier: Modifier) {
    val skip = vm.skip
    val skipped = vm.skipped
    if (skipped != null) Surface(vm::unskip, modifier.testTag("unskip"), shape = RoundedCornerShape(14.dp), color = Color.Black.copy(alpha = 0.7f), contentColor = Color.White) { Text(skipped.kind.back, Modifier.padding(horizontal = 22.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium) }
    else if (skip != null) Surface({ vm.skip(skip) }, modifier.testTag("skip"), shape = RoundedCornerShape(14.dp), color = Color.White, contentColor = Color.Black) { Text(if (vm.leadsOn(skip)) "Next episode" else skip.kind.label, Modifier.padding(horizontal = 22.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun Knob(icon: ImageVector, name: String, size: Int = 26, onClick: () -> Unit) = IconButton(onClick, Modifier.size((size + 18).dp)) { Icon(icon, name, Modifier.size(size.dp), tint = Color.White) }

@Composable
private fun Controls(vm: PlayerModel, theatre: Theatre, fullscreen: Boolean, onFullscreen: () -> Unit, onSmall: () -> Unit, onBack: () -> Unit, onSide: (Side) -> Unit, onMenu: (Boolean) -> Unit) = Box(Modifier.fillMaxSize().testTag("controls")) {
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent))))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(300.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
    Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Knob(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Spacer(Modifier.weight(1f))
        vm.torrentStatus?.takeIf { !vm.buffering }?.let { Text(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium) }
    }
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
        vm.title?.let { NameOrLogo(it, 64.dp, Color.White) }
        val episode = vm.episode?.takeIf { vm.episodes.size > 1 }
        val line = if (episode != null) listOf(episode.label, episode.title).filter(String::isNotBlank).joinToString(" · ") else vm.title?.let { listOfNotNull(it.releaseInfo, it.runtime).joinToString(" · ") }.orEmpty()
        if (line.isNotEmpty()) Text(line, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        SeekBar(vm, Modifier.fillMaxWidth().padding(top = 10.dp))
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Knob(if (vm.isPlaying || (vm.opening && !vm.paused)) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (vm.isPlaying) "Pause" else "Play", 34, vm::togglePlay)
            Knob(Icons.Rounded.Replay10, "Back 10 seconds") { theatre.jump(-10) }
            Knob(Icons.Rounded.Forward10, "On 10 seconds") { theatre.jump(10) }
            if (vm.nextEpisode != null) Knob(Icons.Rounded.SkipNext, "Next episode", onClick = theatre::next)
            Volume(vm, theatre)
            Text("${formatDuration(vm.positionMs / 1000)} / ${formatDuration(vm.durationMs / 1000)}", color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.padding(start = 18.dp))
            Spacer(Modifier.weight(1f))
            Menu(Icons.Rounded.MusicNote, "Sound", onMenu) { close ->
                vm.tracks.filter { it.kind == Track.Kind.AUDIO }.ifEmpty { null }?.forEach { t -> Pick(t.label, t.selected) { close(); vm.selectAudio(t) } } ?: Pick("No sound tracks", false, close)
            }
            Menu(Icons.Rounded.Subtitles, "Subtitles", onMenu) { close ->
                val all = vm.tracks.filter { it.kind == Track.Kind.SUBTITLES }
                Pick("Off", all.none { it.selected }) { close(); vm.selectSubtitles(null) }
                all.forEach { t -> Pick(t.label, t.selected) { close(); vm.selectSubtitles(t) } }
                if (vm.subtitles.isNotEmpty()) Text("From your sources", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                // There can be dozens in every language there is.
                vm.subtitles.groupBy { Tracks.languageName(it.lang) }.toSortedMap().forEach { (language, links) -> links.take(5).forEachIndexed { i, link -> Pick(if (links.size > 1) "$language ${i + 1}" else language, false) { close(); vm.addSubtitles(link) } } }
            }
            Menu(Icons.Rounded.Speed, "Speed", onMenu) { close -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s -> Pick(formatSpeed(s), vm.speed == s) { close(); vm.changeSpeed(s) } } }
            if (vm.episodes.size > 1) Knob(Icons.AutoMirrored.Rounded.PlaylistPlay, "Episodes") { onSide(Side.EPISODES) }
            Knob(Icons.Rounded.Tune, "Streams") { onSide(Side.STREAMS) }
            Knob(Icons.Rounded.ZoomOutMap, if (theatre.fills) "Show the whole picture" else "Fill the window", 22, theatre::fill)
            Knob(Icons.Rounded.PictureInPictureAlt, "Small window", 22, onSmall)
            Knob(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (fullscreen) "Leave full screen" else "Full screen", 30, onFullscreen)
        }
    }
}

@Composable
private fun Volume(vm: PlayerModel, theatre: Theatre) {
    val engine = if (vm.started) vm.player else return
    Knob(if (engine.muted || engine.volume == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Mute", onClick = theatre::mute)
    var width by remember { mutableIntStateOf(1) }
    val level = if (engine.muted) 0f else engine.volume / 100
    Box(
        Modifier.width(92.dp).height(28.dp).onSizeChanged { width = it.width.coerceAtLeast(1) }.pointerHoverIcon(PointerIcon.Hand).testTag("volume")
            .pointerInput(engine) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    engine.changeVolume(down.position.x / width * 100)
                    drag(down.id) { it.consume(); engine.changeVolume(it.position.x / width * 100) }
                    AppGraph.window.change { it.copy(volume = engine.volume) }
                }
            }
            .drawBehind {
                val thick = 4.dp.toPx()
                val y = size.height / 2 - thick / 2
                drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(0f, y), Size(size.width, thick), CornerRadius(thick / 2))
                drawRoundRect(Color.White, Offset(0f, y), Size(size.width * level, thick), CornerRadius(thick / 2))
                drawCircle(Color.White, 6.dp.toPx(), Offset(size.width * level, size.height / 2))
            },
    )
}

@Composable
private fun Menu(icon: ImageVector, name: String, onOpen: (Boolean) -> Unit, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (open) DisposableEffect(Unit) { onOpen(true); onDispose { onOpen(false) } }
    Box {
        Knob(icon, name) { open = true }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 460.dp).widthIn(min = 200.dp)) { items { open = false } }
    }
}

@Composable
private fun Pick(name: String, on: Boolean, onClick: () -> Unit) = DropdownMenuItem({ Text(name) }, onClick, leadingIcon = { if (on) Icon(Icons.Rounded.Check, "Chosen") else Spacer(Modifier.size(24.dp)) })

/** Where you are. Under the mouse it says what a click would go to. */
@Composable
private fun SeekBar(vm: PlayerModel, modifier: Modifier) {
    var width by remember { mutableIntStateOf(1) }
    var pointed by remember { mutableStateOf<Float?>(null) }
    var held by remember { mutableStateOf<Float?>(null) }
    val length = vm.durationMs
    // Always over a dark film, whatever the theme.
    val colour = Color(0xFFCFBDFE)
    val at = held ?: if (length > 0) (vm.positionMs.toFloat() / length).coerceIn(0f, 1f) else 0f
    val ahead = if (length > 0) (vm.bufferedMs.toFloat() / length).coerceIn(0f, 1f) else 0f
    Box(modifier.height(28.dp)) {
        Box(
            Modifier.fillMaxSize().onSizeChanged { width = it.width.coerceAtLeast(1) }.pointerHoverIcon(PointerIcon.Hand).testTag("seek")
                .onPointerEvent(PointerEventType.Move) { pointed = (it.changes.first().position.x / width).coerceIn(0f, 1f) }
                .onPointerEvent(PointerEventType.Exit) { pointed = null }
                .pointerInput(length) {
                    if (length <= 0) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var x = down.position.x
                        held = (x / width).coerceIn(0f, 1f)
                        drag(down.id) { it.consume(); x = it.position.x; held = (x / width).coerceIn(0f, 1f) }
                        vm.seekTo(((x / width).coerceIn(0f, 1f) * length).toLong())
                        held = null
                    }
                }
                .drawBehind {
                    val near = pointed != null || held != null
                    val thick = if (near) 8.dp.toPx() else 4.dp.toPx()
                    val y = size.height / 2 - thick / 2
                    fun bar(to: Float, colour: Color) = drawRoundRect(colour, Offset(0f, y), Size(size.width * to, thick), CornerRadius(thick / 2))
                    bar(1f, Color.White.copy(alpha = 0.25f))
                    bar(ahead, Color.White.copy(alpha = 0.35f))
                    bar(at, colour)
                    drawCircle(colour, if (near) 9.dp.toPx() else 6.dp.toPx(), Offset(size.width * at, size.height / 2))
                },
        )
        val shown = held ?: pointed
        if (shown != null && length > 0) Surface(Modifier.offset { IntOffset((width * shown - 30.dp.toPx()).roundToInt(), -34.dp.roundToPx()) }, RoundedCornerShape(8.dp), Color.Black.copy(alpha = 0.8f), Color.White) {
            Text(formatDuration((length * shown / 1000).toLong()), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The film in the corner while you look around, or in a small window of its own. */
@Composable
fun SmallFilm(vm: PlayerModel, modifier: Modifier, onOpen: () -> Unit, onClose: () -> Unit) {
    var near by remember { mutableStateOf(false) }
    Box(modifier.background(Color.Black).onPointerEvent(PointerEventType.Enter) { near = true }.onPointerEvent(PointerEventType.Exit) { near = false }.testTag("small-film")) {
        Film(vm, Modifier.fillMaxSize())
        if (vm.buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White)
        if (near || vm.paused) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
            Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { Knob(Icons.Rounded.OpenInFull, "Larger", 20, onOpen) }
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { Knob(Icons.Rounded.Close, "Close", 20, onClose) }
            Box(Modifier.align(Alignment.Center)) { Knob(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (vm.isPlaying) "Pause" else "Play", 40, vm::togglePlay) }
        }
        val length = vm.durationMs
        if (length > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((vm.positionMs.toFloat() / length).coerceIn(0f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.primary))
    }
}
