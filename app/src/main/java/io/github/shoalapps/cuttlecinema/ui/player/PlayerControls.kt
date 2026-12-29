@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.shoalapps.common.player.ControlButton
import io.github.shoalapps.common.player.PlayPauseButton
import io.github.shoalapps.common.player.VideoControls
import io.github.shoalapps.common.player.VideoHandle
import io.github.shoalapps.common.player.cast.CastButton
import io.github.shoalapps.common.ui.AppLanguage
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.player.MAX_SPEED
import io.github.shoalapps.cuttlecinema.player.MIN_SPEED
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.player.Track
import io.github.shoalapps.cuttlecinema.player.Tracks
import io.github.shoalapps.cuttlecinema.player.formatDuration
import io.github.shoalapps.cuttlecinema.player.formatSpeed
import io.github.shoalapps.cuttlecinema.player.snapSpeed
import io.github.shoalapps.cuttlecinema.ui.components.pressScale
import kotlin.math.abs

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
            if (vm.canPlay) Box(Modifier.align(Alignment.Center)) { PlayPauseButton(false, vm.playWhenFound, onClick = vm::playFirst) }
            NowShowing(vm, true, bottom = if (vm.resume != null) 40.dp else 14.dp)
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
    /** The page the options sheet is open at. */
    var options by remember { mutableStateOf<String?>(null) }
    var casting by remember { mutableStateOf(false) }
    val subtitled = vm.tracks.any { it.kind == Track.Kind.SUBTITLES && it.selected }
    val canSubtitle = vm.subtitles.isNotEmpty() || vm.tracks.any { it.kind == Track.Kind.SUBTITLES }
    val settings by AppGraph.store.settings.collectAsState()
    VideoControls(
        remember(vm) { Watching(vm) },
        fullscreen = fullscreen,
        onLeave = onCollapse,
        modifier = modifier,
        onFullscreen = { if (fullscreen) onCollapse() else vm.fullscreen = true },
        note = if (fullscreen) endsAt(vm) else null,
        tapSeconds = settings.doubleTapSeconds,
        levels = settings.swipeGestures,
        stay = options != null || casting || vm.onTv,
        top = {
            CastButton { casting = it }
            ControlButton(Icons.Rounded.Tune, "Sound, subtitles and speed") { options = "main" }
        },
        bottom = {
            SkipButton(vm)
            IconButton(onClick = { options = "subtitles" }, enabled = canSubtitle) {
                Icon(
                    if (subtitled) Icons.Rounded.ClosedCaption else Icons.Outlined.ClosedCaption,
                    "Subtitles",
                    tint = if (canSubtitle) Color.White else Color.White.copy(alpha = 0.4f),
                )
            }
        },
        // On its own while the controls are away. With them, it's in their bottom row.
        over = { visible ->
            NowShowing(vm, visible)
            if (!visible) SkipButton(vm, Modifier.align(Alignment.BottomEnd).padding(if (fullscreen) 24.dp else 12.dp))
        },
    )

    options?.let { page -> PlayerOptionsSheet(vm, page) { options = null } }
}

/** It slides in, and fills up as what it skips goes by. */
@Composable
private fun SkipButton(vm: PlayerModel, modifier: Modifier = Modifier) {
    // Right after an intro was skipped by itself, the way back to it.
    val back = vm.skipped
    val skip = back ?: vm.skip
    // Kept while it leaves.
    var last by remember { mutableStateOf(skip to (back != null)) }
    if (skip != null) last = skip to (back != null)
    AnimatedVisibility(
        skip != null, modifier,
        enter = fadeIn() + slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 } + scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = 0.8f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.9f),
    ) {
        val (shown, undoes) = last
        if (shown == null) return@AnimatedVisibility
        val end = shown.endMs ?: vm.durationMs
        val gone by animateFloatAsState(
            if (undoes || end <= shown.startMs) 0f else ((vm.positionMs - shown.startMs).toFloat() / (end - shown.startMs)).coerceIn(0f, 1f),
            tween(1_000, easing = LinearEasing), label = "gone",
        )
        val press = remember { MutableInteractionSource() }
        val fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        Surface(
            onClick = { if (undoes) vm.unskip() else vm.skip(shown) },
            enabled = skip != null,
            interactionSource = press,
            shape = CircleShape,
            color = Color.White,
            contentColor = Color.Black,
            modifier = Modifier.height(40.dp).pressScale(press, 0.92f).semantics { role = Role.Button }.testTag(if (undoes) "unskip" else "skip"),
        ) {
            Row(
                Modifier.drawBehind { drawRect(fill, size = Size(size.width * gone, size.height)) }.padding(start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (undoes) Icons.Rounded.Replay else Icons.Rounded.SkipNext, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (undoes) shown.kind.back else if (vm.leadsOn(shown)) "Next episode" else shown.kind.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** "Ends at 21:40", at the speed it's going. */
@Composable
private fun endsAt(vm: PlayerModel): String? {
    val left = vm.durationMs - vm.positionMs
    if (vm.durationMs <= 0 || left <= 0) return null
    val minute = (System.currentTimeMillis() + (left / vm.speed.coerceAtLeast(0.1f)).toLong()) / 60_000
    val format = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
    return AppLanguage.text("Ends at") + " " + remember(minute) { format.format(java.util.Date(minute * 60_000)) }
}

/** What's open as the shared controls see it, on this phone or on a TV. */
private class Watching(private val vm: PlayerModel) : VideoHandle {
    override val playing get() = vm.isPlaying
    override val waiting get() = vm.buffering
    override val ended get() = false
    override val positionMs get() = vm.positionMs
    override val durationMs get() = vm.durationMs
    override val bufferedMs get() = vm.bufferedMs
    override fun play() { if (!playing) vm.togglePlay() }
    override fun pause() { if (playing) vm.togglePlay() }
    override fun toggle() = vm.togglePlay()
    override fun seekTo(ms: Long) = vm.seekTo(ms)
    override fun seekBy(ms: Long) = vm.seekBy(ms)
    override fun hold(fast: Boolean) = vm.holdFast(fast)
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
