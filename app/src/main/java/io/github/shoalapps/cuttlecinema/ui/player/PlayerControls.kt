@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.player

import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.shoalapps.common.expressive.rememberMorphShape
import io.github.shoalapps.common.expressive.rememberSpin
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.player.MAX_SPEED
import io.github.shoalapps.cuttlecinema.player.MIN_SPEED
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.player.TapSeek
import io.github.shoalapps.cuttlecinema.player.Track
import io.github.shoalapps.cuttlecinema.player.Tracks
import io.github.shoalapps.cuttlecinema.player.formatDuration
import io.github.shoalapps.cuttlecinema.player.formatSpeed
import io.github.shoalapps.cuttlecinema.player.snapSpeed
import io.github.shoalapps.cuttlecinema.ui.components.pressScale
import kotlin.math.abs
import kotlinx.coroutines.delay

@Composable
fun PlayerControls(
    vm: PlayerModel,
    fullscreen: Boolean,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Nothing to control while the video can't play; keep only the way out, clear of the error's buttons.
    if (vm.error != null) {
        Box(modifier.fillMaxSize()) {
            IconButton(onClick = onCollapse, modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                Icon(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.KeyboardArrowDown, "Minimise", tint = Color.White)
            }
        }
        return
    }
    // Nothing playing yet: the title's picture with one big button.
    if (!vm.started) {
        Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
            IconButton(onClick = onCollapse, modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                Icon(Icons.Rounded.KeyboardArrowDown, "Minimise", tint = Color.White)
            }
            if (vm.canPlay) Box(Modifier.align(Alignment.Center)) { PlayPauseButton(false, vm.playWhenFound, vm::playFirst) }
            vm.resume?.let { w ->
                Text(
                    "Carry on from ${formatDuration(w.positionMs / 1000)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                )
            }
        }
        return
    }
    var visible by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    var seekHint by remember { mutableStateOf<String?>(null) }
    /** The page the options sheet is open at. */
    var options by remember { mutableStateOf<String?>(null) }
    val subtitled = vm.tracks.any { it.kind == Track.Kind.SUBTITLES && it.selected }
    val canSubtitle = vm.subtitles.isNotEmpty() || vm.tracks.any { it.kind == Track.Kind.SUBTITLES }
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(visible, vm.isPlaying, poke) {
        if (visible && vm.isPlaying) {
            delay(3000)
            visible = false
        }
    }
    val tapSeek = remember { TapSeek() }
    LaunchedEffect(seekHint) {
        if (seekHint != null) { delay(700); seekHint = null }
    }
    val settings by AppGraph.store.settings.collectAsState()
    // Used by a gesture that outlives this composition, so it reads the setting itself.
    fun seekTap(left: Boolean, double: Boolean): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val steps = if (double) tapSeek.doubleTap(left, now) else tapSeek.tap(left, now)
        if (steps == 0) return false
        val each = AppGraph.store.settings.value.doubleTapSeconds
        vm.seekBy((if (left) -1000L else 1000L) * each * steps)
        val gone = each * tapSeek.steps
        seekHint = if (left) "« ${gone}s" else "${gone}s »"
        return true
    }
    val context = LocalContext.current
    val activity = context as? Activity
    val audio = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    var swipeHint by remember { mutableStateOf<String?>(null) }
    var holding by remember { mutableStateOf(false) }
    // Rotating or closing mid-hold must not leave the video at double speed.
    DisposableEffect(Unit) { onDispose { vm.holdFast(false) } }
    LaunchedEffect(swipeHint) { if (swipeHint != null) { delay(900); swipeHint = null } }
    // Give the screen its normal brightness back when leaving full screen.
    DisposableEffect(fullscreen) {
        onDispose {
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerInputTaps(
                onTap = { left -> if (!seekTap(left, false)) { visible = !visible; poke++ } },
                onDoubleTap = { left -> seekTap(left, true) },
                onHold = { held -> holding = vm.holdFast(held) },
            )
            .then(
                if (fullscreen && settings.swipeGestures) Modifier.pointerInput(Unit) {
                    var left = true
                    detectVerticalDragGestures(
                        onDragStart = { left = it.x < size.width / 2f },
                    ) { change, dy ->
                        change.consume()
                        val delta = -dy / size.height
                        if (left && activity != null) {
                            val lp = activity.window.attributes
                            val cur = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                            lp.screenBrightness = (cur + delta).coerceIn(0.01f, 1f)
                            activity.window.attributes = lp
                            swipeHint = "Brightness ${(lp.screenBrightness * 100).toInt()}%"
                        } else {
                            val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                            val acc = (audioAcc + delta * max * 1.5f)
                            val steps = acc.toInt()
                            audioAcc = acc - steps
                            if (steps != 0) {
                                val now = (audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) + steps).coerceIn(0, max)
                                audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, now, 0)
                            }
                            val v = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                            swipeHint = "Volume ${v * 100 / max.coerceAtLeast(1)}%"
                        }
                    }
                } else Modifier,
            ),
    ) {
        if (holding) Text(
            "2x",
            localise = false,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        AnimatedVisibility(visible && !holding, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f))) {
                // Top row
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onCollapse) {
                        Icon(
                            if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.KeyboardArrowDown,
                            "Minimise",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { options = "main"; poke++ }) {
                        Icon(Icons.Rounded.Tune, "Sound, subtitles and speed", tint = Color.White)
                    }
                }

                // Centre row. Out of the way while you drag, so the picture of the moment can be seen.
                if (scrubMs == null) Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.seekBy(-10_000); poke++ }) {
                        Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    PlayPauseButton(vm.isPlaying, vm.buffering) { vm.togglePlay(); poke++ }
                    IconButton(onClick = { vm.seekBy(10_000); poke++ }) {
                        Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }

                // Bottom row
                Column(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(horizontal = 12.dp)) {
                    // While dragging, the bubble above your finger has the time and chapter, and needs this room.
                    Row(Modifier.alpha(if (scrubMs == null) 1f else 0f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${formatDuration(vm.positionMs / 1000)} / ${formatDuration(vm.durationMs / 1000)}",
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        SkipButton(vm)
                        IconButton(onClick = {
                            options = "subtitles"
                            poke++
                        }, enabled = canSubtitle) {
                            Icon(
                                if (subtitled) Icons.Rounded.ClosedCaption else Icons.Outlined.ClosedCaption,
                                "Subtitles",
                                tint = if (canSubtitle) Color.White else Color.White.copy(alpha = 0.4f),
                            )
                        }
                        IconButton(onClick = { if (fullscreen) onCollapse() else vm.fullscreen = true; poke++ }) {
                            Icon(
                                if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                "Fullscreen",
                                tint = Color.White,
                            )
                        }
                    }
                    SeekBar(
                        positionMs = vm.positionMs,
                        durationMs = vm.durationMs,
                        bufferedMs = vm.bufferedMs,
                        onSeek = { vm.seekTo(it); poke++ },
                        onDragging = { poke++ },
                        onScrub = { scrubMs = it },
                    )
                }
            }
        }

        // On its own while the controls are away. With them, it's in their bottom row.
        if (!visible && !holding) SkipButton(vm, Modifier.align(Alignment.BottomEnd).padding(if (fullscreen) 24.dp else 12.dp))

        if (vm.buffering && !visible) {
            Box(
                Modifier.align(Alignment.Center).size(64.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator(Modifier.size(48.dp), color = Color.White)
            }
        }

        // Swipe (brightness / volume) hint
        AnimatedVisibility(
            swipeHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
        ) {
            Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f)) {
                Text(swipeHint.orEmpty(), color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }

        // Double-tap hint
        AnimatedVisibility(
            seekHint != null,
            enter = fadeIn() + scaleIn(initialScale = 0.7f),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f)) {
                Text(seekHint.orEmpty(), color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }

    options?.let { page -> PlayerOptionsSheet(vm, page) { options = null } }
}

@Composable
private fun SkipButton(vm: PlayerModel, modifier: Modifier = Modifier) {
    // Right after an intro was skipped by itself, the way back to it.
    val back = vm.skipped
    val skip = back ?: vm.skip ?: return
    Button(
        onClick = { if (back != null) vm.unskip() else vm.skip(skip) },
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
        modifier = modifier.height(40.dp).testTag(if (back != null) "unskip" else "skip"),
    ) {
        Icon(if (back != null) Icons.Rounded.Replay else Icons.Rounded.SkipNext, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (back != null) skip.kind.back else if (vm.leadsOn(skip)) "Next episode" else skip.kind.label, maxLines = 1)
    }
}

/** Leftover fraction of a volume step between drag events. */
private var audioAcc = 0f

private fun Modifier.pointerInputTaps(onTap: (left: Boolean) -> Unit, onDoubleTap: (left: Boolean) -> Unit, onHold: (Boolean) -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(Unit) {
            var held = false
            detectTapGestures(
                onPress = {
                    try { tryAwaitRelease() } finally {
                        if (held) { held = false; onHold(false) }
                    }
                },
                onLongPress = { held = true; onHold(true) },
                onTap = { offset -> onTap(offset.x < size.width / 2f) },
                onDoubleTap = { offset -> onDoubleTap(offset.x < size.width / 2f) },
            )
        },
    )

/** Big play button whose shape morphs between circle (paused) and rounded square (playing). */
@Composable
private fun PlayPauseButton(playing: Boolean, buffering: Boolean, onClick: () -> Unit) {
    val spin = if (buffering) rememberSpin(3_000) else 0f
    val shape = rememberMorphShape(
        from = MaterialShapes.Cookie9Sided,
        to = MaterialShapes.Square,
        target = if (playing) 1f else 0f,
        rotateBy = 90f,
    )
    val source = remember { MutableInteractionSource() }
    FilledIconButton(
        onClick = onClick,
        interactionSource = source,
        shape = shape,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.size(76.dp).pressScale(source, 0.88f).graphicsLayer { rotationZ = spin },
    ) {
        if (buffering) {
            LoadingIndicator(Modifier.size(40.dp).graphicsLayer { rotationZ = -spin })
        } else {
            AnimatedContent(
                playing,
                transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut()) },
                label = "playIcon",
            ) {
                Icon(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (it) "Pause" else "Play", Modifier.size(36.dp))
            }
        }
    }
}

@Composable
internal fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onSeek: (Long) -> Unit,
    onDragging: () -> Unit,
    onScrub: (Long?) -> Unit = {},
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(drag, durationMs) { onScrub(drag?.let { (it * durationMs).toLong() }) }
    val frac = drag ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val thumb by animateDpAsState(if (drag != null) 9.dp else 6.dp, label = "thumb")
    val track by animateDpAsState(if (drag != null) 6.dp else 4.dp, label = "track")
    val primary = MaterialTheme.colorScheme.primary

    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // What you'd land on, above your finger, like the official player.
    val dragFrac = drag
    if (dragFrac != null && durationMs > 0) {
        val ms = (dragFrac * durationMs).toLong()
        Text(
            formatDuration(ms / 1000),
            localise = false,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            // Takes no room of its own, so the bar stays under your finger.
            modifier = Modifier.layout { measurable, constraints ->
                val bubble = measurable.measure(Constraints(maxWidth = constraints.maxWidth))
                val x = (constraints.maxWidth * dragFrac - bubble.width / 2f).toInt()
                    .coerceIn(0, (constraints.maxWidth - bubble.width).coerceAtLeast(0))
                layout(constraints.maxWidth, 0) { bubble.place(x, -bubble.height) }
            }.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f); onDragging() },
                    onDragEnd = { drag?.let { onSeek((it * durationMs).toLong()) }; drag = null },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    onDragging()
                }
            }
            .pointerInput(durationMs) {
                detectTapGestures { onSeek(((it.x / size.width).coerceIn(0f, 1f) * durationMs).toLong()) }
            },
    ) {
        val h = track.toPx()
        val y = size.height / 2f - h / 2f
        val r = CornerRadius(h / 2f)
        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, h), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, y), Size(size.width * bufFrac, h), r)
        drawRoundRect(primary, Offset(0f, y), Size(size.width * frac, h), r)
        drawCircle(primary, thumb.toPx(), Offset(size.width * frac, size.height / 2f))
    }
    }
}

/** Sound, subtitles and speed: a list that slides into each option. */
@Composable
private fun PlayerOptionsSheet(vm: PlayerModel, start: String, onDismiss: () -> Unit) {
    var page by remember { mutableStateOf(start) }
    val audio = vm.tracks.filter { it.kind == Track.Kind.AUDIO }
    val subtitles = vm.tracks.filter { it.kind == Track.Kind.SUBTITLES }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState != "main"
                (slideInHorizontally { if (forward) it / 3 else -it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { if (forward) -it / 3 else it / 3 } + fadeOut())
            },
            label = "options",
        ) { current ->
            // Scrolls, for the longer pages on a short (landscape) screen.
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                when (current) {
                    "main" -> {
                        OptionRow(Icons.Rounded.GraphicEq, "Sound", audio.firstOrNull { it.selected }?.label ?: "Unavailable") { if (audio.isNotEmpty()) page = "audio" }
                        OptionRow(
                            Icons.Rounded.ClosedCaption, "Subtitles",
                            subtitles.firstOrNull { it.selected }?.label ?: if (subtitles.isEmpty() && vm.subtitles.isEmpty()) "Unavailable" else "Off",
                        ) { if (subtitles.isNotEmpty() || vm.subtitles.isNotEmpty()) page = "subtitles" }
                        OptionRow(Icons.Rounded.Speed, "Playback speed", if (vm.speed == 1f) "Normal" else formatSpeed(vm.speed)) { page = "speed" }
                    }
                    "audio" -> {
                        SheetTitle("Sound") { page = "main" }
                        audio.forEach { t -> PickRow(t.label, t.selected) { vm.selectAudio(t); onDismiss() } }
                    }
                    "subtitles" -> {
                        SheetTitle("Subtitles") { page = "main" }
                        PickRow("Off", subtitles.none { it.selected }) { vm.selectSubtitles(null); onDismiss() }
                        subtitles.forEach { t -> PickRow(t.label, t.selected) { vm.selectSubtitles(t); onDismiss() } }
                        if (vm.subtitles.isNotEmpty()) {
                            Text("From your sources", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                            // Fetched only when picked: a source can offer hundreds.
                            vm.subtitles.groupBy { Tracks.languageName(it.lang) }.toSortedMap().forEach { (language, links) ->
                                links.take(5).forEachIndexed { i, link ->
                                    PickRow(if (links.size > 1) "$language ${i + 1}" else language, false) { vm.addSubtitles(link); onDismiss() }
                                }
                            }
                        }
                    }
                    "speed" -> {
                        SheetTitle("Playback speed") { page = "main" }
                        // Applied when you let go, so dragging doesn't set every step.
                        var slid by remember(vm.speed) { mutableFloatStateOf(vm.speed) }
                        Text(formatSpeed(slid), localise = false, style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Slider(
                            value = slid,
                            onValueChange = { slid = snapSpeed(it) },
                            onValueChangeFinished = { vm.changeSpeed(slid) },
                            valueRange = MIN_SPEED..MAX_SPEED,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { sp ->
                            PickRow(if (sp == 1f) "Normal" else formatSpeed(sp), abs(sp - vm.speed) < 0.01f) { vm.changeSpeed(sp); onDismiss() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, null) },
        trailingContent = {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        },
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun SheetTitle(title: String, onBack: () -> Unit) {
    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PickRow(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        leadingContent = {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
        },
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
