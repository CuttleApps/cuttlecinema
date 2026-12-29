@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import io.github.shoalapps.common.expressive.rememberMorphShape
import io.github.shoalapps.common.player.FullscreenVideo
import io.github.shoalapps.common.player.SheetSwipe
import io.github.shoalapps.common.player.cast.OnTvCover
import io.github.shoalapps.common.player.fillScale
import io.github.shoalapps.common.player.sheetDrag
import io.github.shoalapps.common.player.swipeDownToExit
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import io.github.shoalapps.cuttlecinema.ui.components.LaunchOrigin
import io.github.shoalapps.cuttlecinema.ui.components.isWideScreen
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

private val MiniHeight = 64.dp
/** Height of Material 3 Expressive's short navigation bar. */
private val NavBarHeight = 64.dp

@Composable
fun PlayerSheet(
    vm: PlayerModel,
    bottomBarVisible: Boolean,
    /** Width of a navigation rail on the left, which the mini player keeps clear of. */
    startInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val slowSpatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Tablets and desktop windows keep the watch page in landscape; only phones jump to full screen.
    val largeScreen = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val wide = isWideScreen()

    // Container transform: the tapped thumbnail grows into the player.
    val launch = remember { Animatable(1f) }
    var launchFrom by remember { mutableStateOf<Rect?>(null) }
    // Predictive back: the page shrinks as you swipe back.
    val back = remember { Animatable(0f) }

    LaunchedEffect(vm.sheetNonce) {
        val origin = if (!wide && vm.sheetTarget == 1f && vm.expand.value < 0.5f) LaunchOrigin.take(vm.title?.key) else LaunchOrigin.take(null)
        if (origin != null) {
            launchFrom = origin
            vm.expand.snapTo(1f)
            launch.snapTo(0f)
            launch.animateTo(1f, slowSpatial)
            launchFrom = null
        } else {
            vm.expand.animateTo(vm.sheetTarget, spatial)
        }
    }

    // The spring animation can briefly overshoot 0..1; sizes and paddings must never go negative.
    val p = vm.expand.value.coerceIn(0f, 1f)
    val ambient = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val isFullscreen = vm.fullscreen || (landscape && !largeScreen && p > 0.99f && vm.started)
    // Counted, because turning the phone sideways fills the screen without the button being pressed.
    var exits by remember { mutableIntStateOf(0) }
    val exitFullscreen: () -> Unit = { vm.fullscreen = false; exits++ }
    FullscreenEffect(isFullscreen, vm, exits, largeScreen)

    PredictiveBackHandler(enabled = p > 0.5f && !isFullscreen) { events ->
        try {
            events.collect { e -> back.snapTo(e.progress) }
            vm.collapse()
            scope.launch { back.animateTo(0f, spatial) }
        } catch (e: CancellationException) {
            scope.launch { back.animateTo(0f, spatial) }
            throw e
        }
    }

    if (isFullscreen) {
        BackHandler { exitFullscreen() }
        val swipeControls = AppGraph.store.settings.collectAsState().value.swipeGestures
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .then(if (swipeControls) Modifier else Modifier.swipeDownToExit(exitFullscreen)),
        ) {
            FullscreenVideo(
                vm.aspect, AppGraph.store.settings.collectAsState().value.fillScreen,
                onFills = { fills -> AppGraph.store.updateSettings { it.copy(fillScreen = fills) } },
                picture = { zoom -> FilledSurface(vm, zoom) },
            ) { PlayerControls(vm, fullscreen = true, onCollapse = exitFullscreen) }
        }
        return
    }

    if (wide) {
        WideSheet(vm, bottomBarVisible, back.value)
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullH = constraints.maxHeight.toFloat()
        val fullW = constraints.maxWidth.toFloat()
        val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
        val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()
        val miniH = with(density) { MiniHeight.toPx() }
        val barH = if (bottomBarVisible) with(density) { NavBarHeight.toPx() } + navBottom else navBottom
        val miniTop = fullH - barH - miniH - with(density) { 8.dp.toPx() }
        val travel = miniTop.coerceAtLeast(1f)

        val swipe = remember { SheetSwipe() }
        val follow: (Float) -> Unit = { delta ->
            scope.launch { vm.expand.snapTo((vm.expand.value - delta / travel).coerceIn(0f, 1f)) }
        }
        val settle: (Long) -> Unit = { now ->
            // Swiping up on an open video goes full screen, like the official app.
            if (swipe.fillsScreen(now) && vm.started) vm.fullscreen = true
            scope.launch {
                val target = swipe.target(vm.expand.value, now)
                vm.restSheet(target)
                vm.expand.animateTo(target, spatial, initialVelocity = -swipe.speed(now) * density.density / travel)
            }
        }

        val b = back.value
        val top = lerpF(miniTop, 0f, p)
        val height = lerpF(miniH, fullH, p)
        val sidePad = lerp(8.dp, 0.dp, p)
        val corner = maxOf(lerp(18.dp, 0.dp, p), lerp(0.dp, 32.dp, b))
        val bg = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surface, p)
        val videoWidthFull = maxWidth
        val videoW = lerp(MiniHeight * 16f / 9f, videoWidthFull, p)
        val videoH = lerp(MiniHeight, videoWidthFull * 9f / 16f, p)
        val statusPad = with(density) { (statusTop * p).toDp() }
        val launching = launchFrom != null
        val l = launch.value

        // Swipe the mini player sideways to close it.
        val dismissX = remember { Animatable(0f) }
        val fullWpx = fullW
        val dismissState = rememberDraggableState { d -> scope.launch { dismissX.snapTo(dismissX.value + d) } }
        LaunchedEffect(vm.title?.key) { dismissX.snapTo(0f) }
        Surface(
            color = bg,
            shape = RoundedCornerShape(corner),
            shadowElevation = lerp(6.dp, 0.dp, p),
            modifier = Modifier
                .offset { IntOffset(dismissX.value.roundToInt(), top.roundToInt()) }
                .graphicsLayer { alpha = 1f - (kotlin.math.abs(dismissX.value) / fullWpx).coerceIn(0f, 0.9f) }
                .draggable(
                    state = dismissState,
                    orientation = Orientation.Horizontal,
                    enabled = p < 0.05f,
                    onDragStopped = { v ->
                        if (kotlin.math.abs(dismissX.value) > fullWpx * 0.35f || kotlin.math.abs(v) > 1500f) {
                            dismissX.animateTo(if (dismissX.value + v * 0.1f > 0) fullWpx else -fullWpx, tween(160))
                            vm.close()
                        } else {
                            dismissX.animateTo(0f, spatial)
                        }
                    },
                )
                .graphicsLayer {
                    val s = 1f - 0.1f * b
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0.35f)
                    alpha = if (launching) l.coerceIn(0f, 1f) else 1f
                }
                .padding(start = lerp(startInset, 0.dp, p))
                .padding(horizontal = sidePad)
                .fillMaxWidth()
                .height(with(density) { height.toDp() }),
        ) {
          Box(Modifier.fillMaxSize()) {
            // Ambient mode: a soft glow of the video's colours behind the player.
            if (ambient && p > 0.05f && android.os.Build.VERSION.SDK_INT >= 31) {
                AsyncImage(
                    model = vm.artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(statusPad + videoH + 64.dp)
                        .graphicsLayer {
                            alpha = 0.32f * p
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                            )
                        }
                        .blur(70.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded),
                )
            }
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(statusPad))
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(videoH)
                            .testTag("playerVideo")
                            .sheetDrag(swipe, { vm.expand.value }, follow, settle)
                            .clickable(enabled = p < 0.05f) { vm.showSheet(1f) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(videoW)
                                .height(videoH)
                                .clip(RoundedCornerShape(lerp(12.dp, 0.dp, p)))
                                .background(Color.Black),
                        ) {
                            VideoSurface(vm, Modifier.fillMaxSize())
                            if (p > 0.6f) {
                                PlayerControls(
                                    vm,
                                    fullscreen = false,
                                    onCollapse = { vm.collapse() },
                                    modifier = Modifier.alpha(((p - 0.6f) / 0.4f).coerceIn(0f, 1f)),
                                )
                            }
                        }
                        if (p < 0.4f) MiniInfo(vm, Modifier.alpha(1f - p / 0.4f).weight(1f))
                    }
                    // Thin progress line on the mini player
                    if (p < 0.2f && vm.durationMs > 0) {
                        val frac = (vm.positionMs.toFloat() / vm.durationMs).coerceIn(0f, 1f)
                        val primary = MaterialTheme.colorScheme.primary
                        Canvas(Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomStart).alpha(1f - p / 0.2f)) {
                            drawRect(primary, size = Size(size.width * frac, size.height))
                        }
                    }
                }
                if (p > 0.02f) {
                    WatchDetails(
                        vm,
                        Modifier
                            .weight(1f)
                            .alpha(p)
                            .graphicsLayer {
                                translationY = if (launching) (1f - l) * 64.dp.toPx() else 0f
                            },
                    )
                }
            }
          }
        }

        // The thumbnail flying from the feed into the player.
        val from = launchFrom
        if (from != null) {
            val toTop = statusTop
            val toH = fullW * 9f / 16f
            val x = lerpF(from.left, 0f, l)
            val y = lerpF(from.top, toTop, l)
            val w = lerpF(from.width, fullW, l)
            val h = lerpF(from.height, toH, l)
            AsyncImage(
                model = vm.artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .size(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .clip(RoundedCornerShape(lerp(12.dp, 0.dp, l.coerceIn(0f, 1f))))
                    .background(Color.Black),
            )
        }
    }
}

/**
 * Tablet and desktop layout: a floating video card in the corner that opens into a two-pane
 * watch page: video and description on the left, episodes and sources down the right.
 */
@Composable
private fun WideSheet(vm: PlayerModel, bottomBarVisible: Boolean, back: Float) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val p = vm.expand.value.coerceIn(0f, 1f)
        val fullW = constraints.maxWidth.toFloat()
        val fullH = constraints.maxHeight.toFloat()
        val margin = with(density) { 16.dp.toPx() }
        val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
        val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()
        val barH = if (bottomBarVisible) with(density) { NavBarHeight.toPx() } + navBottom else navBottom
        val cardW = with(density) { 400.dp.toPx() }.coerceAtMost(fullW * 0.45f)
        val cardH = cardW * 9f / 16f
        val miniLeft = fullW - cardW - margin
        val miniTop = fullH - barH - cardH - margin
        val travel = miniTop.coerceAtLeast(1f)
        val swipe = remember { SheetSwipe() }
        val follow: (Float) -> Unit = { delta ->
            scope.launch { vm.expand.snapTo((vm.expand.value - delta / travel).coerceIn(0f, 1f)) }
        }
        // The video column is the whole card when small, about two thirds of the window when open.
        val pad = lerp(0.dp, 16.dp, p)
        val padPx = with(density) { pad.toPx() }
        val paneW = lerpF(cardW, fullW * 0.66f, p)
        val videoH = (paneW - 2 * padPx) * 9f / 16f

        Surface(
            color = lerp(Color.Black, MaterialTheme.colorScheme.surface, p),
            shape = RoundedCornerShape(maxOf(lerp(16.dp, 0.dp, p), lerp(0.dp, 32.dp, back))),
            shadowElevation = lerp(8.dp, 0.dp, p),
            modifier = Modifier
                .offset { IntOffset(lerpF(miniLeft, 0f, p).roundToInt(), lerpF(miniTop, 0f, p).roundToInt()) }
                .graphicsLayer {
                    val s = 1f - 0.06f * back
                    scaleX = s
                    scaleY = s
                }
                .size(with(density) { lerpF(cardW, fullW, p).toDp() }, with(density) { lerpF(cardH, fullH, p).toDp() }),
        ) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(with(density) { paneW.toDp() }).fillMaxHeight()) {
                    Spacer(Modifier.height(with(density) { (statusTop * p).toDp() } + pad))
                    Box(
                        Modifier
                            .padding(horizontal = pad)
                            .fillMaxWidth()
                            .height(with(density) { videoH.toDp() })
                            .clip(RoundedCornerShape(lerp(0.dp, 16.dp, p)))
                            .background(Color.Black)
                            .sheetDrag(swipe, { vm.expand.value }, follow) { now ->
                                scope.launch {
                                    val target = swipe.target(vm.expand.value, now)
                                    vm.restSheet(target)
                                    vm.expand.animateTo(target, spatial, initialVelocity = -swipe.speed(now) * density.density / travel)
                                }
                            }
                            .clickable(enabled = p < 0.05f) { vm.showSheet(1f) },
                    ) {
                        VideoSurface(vm, Modifier.fillMaxSize())
                        if (p > 0.6f) {
                            PlayerControls(vm, fullscreen = false, onCollapse = { vm.collapse() }, modifier = Modifier.alpha(((p - 0.6f) / 0.4f).coerceIn(0f, 1f)))
                        }
                        if (p < 0.05f) MiniCardOverlay(vm)
                    }
                    if (p > 0.02f) WatchDetails(vm, Modifier.weight(1f).alpha(p), includeChoices = false)
                }
                if (p > 0.02f) {
                    ChoicesPane(
                        vm,
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .alpha(p)
                            .padding(top = with(density) { (statusTop * p).toDp() } + pad),
                    )
                }
            }
        }
    }
}

/** Play/pause and close on the floating card, plus a thin progress line. */
@Composable
private fun MiniCardOverlay(vm: PlayerModel) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))) {
        IconButton(onClick = vm::close, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Rounded.Close, "Close", tint = Color.White)
        }
        FilledTonalIconButton(
            onClick = vm::togglePlay,
            shape = rememberMorphShape(MaterialShapes.Circle, MaterialShapes.Cookie6Sided, if (vm.isPlaying) 1f else 0f, 60f),
            modifier = Modifier.align(Alignment.Center).size(52.dp),
        ) {
            Icon(if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (vm.isPlaying) "Pause" else "Play")
        }
        if (vm.durationMs > 0) {
            val frac = (vm.positionMs.toFloat() / vm.durationMs).coerceIn(0f, 1f)
            val primary = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(3.dp).align(Alignment.BottomStart)) {
                drawRect(primary, size = Size(size.width * frac, size.height))
            }
        }
    }
}

@Composable
private fun MiniInfo(vm: PlayerModel, modifier: Modifier) {
    val title = vm.title
    Row(modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title?.name.orEmpty(),
                localise = false,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                vm.episode?.let { "${it.label} ${it.title}".trim() } ?: title?.releaseInfo.orEmpty(),
                localise = false,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FilledTonalIconButton(
            onClick = vm::togglePlay,
            shape = rememberMorphShape(MaterialShapes.Circle, MaterialShapes.Cookie6Sided, if (vm.isPlaying) 1f else 0f, 60f),
        ) {
            AnimatedContent(vm.isPlaying, transitionSpec = { scaleIn() + fadeIn() togetherWith scaleOut() + fadeOut() }, label = "mini") {
                Icon(if (it) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (it) "Pause" else "Play")
            }
        }
        IconButton(onClick = vm::close) { Icon(Icons.Rounded.Close, "Close") }
    }
}

/** The picture in full screen. mpv does the zooming itself, so subtitles stay whole and in sight. */
@Composable
private fun FilledSurface(vm: PlayerModel, zoom: () -> Float) {
    val big by rememberUpdatedState(zoom)
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(vm) {
        snapshotFlow {
            val most = fillScale(size.width.toFloat(), size.height.toFloat(), vm.aspect)
            if (most > 1f) (big() - 1f) / (most - 1f) else 0f
        }.collect(vm::fill)
    }
    DisposableEffect(vm) { onDispose { vm.fill(0f) } }
    VideoSurface(vm, Modifier.fillMaxSize().onSizeChanged { size = it })
}

/** The picture, drawn onto a TextureView so it moves smoothly with the sheet. mpv keeps its shape. */
@Composable
fun VideoSurface(vm: PlayerModel, modifier: Modifier = Modifier, inPip: Boolean = false) {
    // The small window grows out of here, so it isn't to be told about itself.
    val place = if (inPip) Modifier else Modifier.onGloballyPositioned { at -> at.boundsInWindow().let { vm.pictureArea = listOf(it.left, it.top, it.right, it.bottom) } }
    Box(modifier.then(place).background(Color.Black).clipToBounds().testTag("video-surface"), contentAlignment = Alignment.Center) {
        if (vm.started || vm.preparing) AndroidView(
            factory = { ctx -> FrameLayout(ctx).also { vm.player.attach(it) } },
            onRelease = { vm.player.detach(it) },
            modifier = Modifier.fillMaxSize(),
        )
        // The last picture stays until there's a newer one, so a wait never shows an empty screen.
        val held = vm.heldFrame
        if (held != null) Image(held, null, Modifier.fillMaxSize())
        // The title's own picture until the film's first one.
        AnimatedVisibility(!vm.firstFrame && held == null, enter = fadeIn(), exit = fadeOut(tween(450)) + scaleOut(tween(450), targetScale = 1.06f)) {
            // It comes slowly closer while you wait.
            val closer = if (vm.awake) approaching() else null
            AsyncImage(
                vm.artwork, null, Modifier.fillMaxSize().graphicsLayer { val s = closer?.value ?: 1f; scaleX = s; scaleY = s },
                contentScale = ContentScale.Crop,
            )
        }
        if (vm.onTv) BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            // The mini player has no room for the TV's name.
            if (maxWidth < 220.dp) Icon(Icons.Rounded.CastConnected, "Playing on a TV", tint = Color.White) else OnTvCover()
        }
        // A torrent can take a while to start, so it says how it's doing.
        vm.torrentStatus?.takeIf { vm.buffering && vm.error == null }?.let { status ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxWidth >= 220.dp) Text(
                    status, color = Color.White, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(top = 112.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        // Errors sit on the video, where you're looking, with what you can do about them.
        vm.error?.let { message ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // The mini player has no room for a sentence.
                if (maxWidth < 220.dp) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ErrorOutline, message, tint = Color.White)
                } else Column(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(message, color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    FilledTonalButton(onClick = vm::togglePlay, modifier = Modifier.padding(top = 16.dp)) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun approaching(): State<Float> = rememberInfiniteTransition(label = "waiting")
    .animateFloat(1f, 1.1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "closer")

/** Picture in picture: the video on black, whether it's loading, and how far it is. Android draws the buttons. */
@Composable
fun PipPicture(vm: PlayerModel) {
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("pip")) {
        VideoSurface(vm, Modifier.fillMaxSize(), inPip = true)
        AnimatedVisibility(vm.buffering && vm.error == null, enter = fadeIn(tween(250, delayMillis = 300)), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            LoadingIndicator(Modifier.size(40.dp), color = Color.White)
        }
        if (vm.durationMs > 0) {
            val gone = (vm.positionMs.toFloat() / vm.durationMs).coerceIn(0f, 1f)
            val primary = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomStart)) {
                drawRect(Color.White.copy(alpha = 0.25f))
                drawRect(primary, size = Size(size.width * gone, size.height))
            }
        }
    }
}

@Composable
private fun FullscreenEffect(fullscreen: Boolean, vm: PlayerModel, exits: Int, largeScreen: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current as? Activity ?: return
    LaunchedEffect(vm.fullscreen, exits) {
        if (vm.fullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else if (exits > 0 || activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            // A phone still held sideways would go straight back to full screen, so it stays upright
            // until it has been turned upright.
            if (!largeScreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                awaitUpright(activity)
            }
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    // Closing the player part way through any of this must not leave the app stuck one way round.
    DisposableEffect(Unit) {
        onDispose {
            if (!vm.fullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    DisposableEffect(fullscreen) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}

/** Waits until the phone is held upright, or a moment on devices that can't tell. */
private suspend fun awaitUpright(context: android.content.Context) {
    val turned = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    val listener = object : android.view.OrientationEventListener(context) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees in 0..30 || degrees >= 330) turned.trySend(Unit)
        }
    }
    if (!listener.canDetectOrientation()) { delay(2500); return }
    listener.enable()
    try { turned.receive() } finally { listener.disable() }
}
