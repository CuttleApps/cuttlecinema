package io.github.shoalapps.cuttlecinema.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.common.ui.LocalisedText as Text
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.player.PlayerModel
import kotlinx.coroutines.delay

/** How much room the controls' bottom rows take. */
private val ControlsHeight = 78.dp

/**
 * What's on, in the bottom left corner while the controls show: the title's own logo, with the episode under it.
 * Left paused on a large picture, it goes on to say what the episode is about.
 */
@Composable
fun NowShowing(vm: PlayerModel, visible: Boolean, modifier: Modifier = Modifier, bottom: Dp = ControlsHeight) {
    val title = vm.title ?: return
    val episode = vm.episode
    BoxWithConstraints(modifier.fillMaxSize()) {
        // An upright phone's player is small, and the buttons in the middle come close.
        val big = maxHeight >= 300.dp
        var resting by remember { mutableStateOf(false) }
        val rests = big && visible && vm.started && vm.paused && !vm.buffering
        LaunchedEffect(rests, episode?.key) {
            resting = false
            if (rests) { delay(REST_MS); resting = true }
        }
        AnimatedVisibility(
            visible,
            enter = fadeIn(tween(220)) + slideInHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) { -it / 5 },
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Column(Modifier.padding(start = if (big) 24.dp else 12.dp, bottom = if (big) bottom + 8.dp else bottom - 2.dp).testTag("now-showing")) {
                val waiting = vm.opening || vm.playWhenFound
                Logo(title, if (big) DpSize(240.dp, 72.dp) else DpSize(84.dp, 26.dp), big, waiting)
                val line = when {
                    episode != null -> listOf(episode.label, episode.title).filter(String::isNotBlank).joinToString(" · ")
                    big -> listOfNotNull(title.releaseInfo, title.runtime, title.genres.firstOrNull()).joinToString(" · ")
                    else -> ""
                }
                if (line.isNotEmpty()) Text(
                    line, localise = false, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = (if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium).shadowed(),
                    // Just behind the logo.
                    modifier = Modifier.padding(top = if (big) 8.dp else 2.dp).widthIn(max = if (big) 520.dp else 300.dp)
                        .animateEnterExit(enter = fadeIn(tween(260, delayMillis = 90)) + slideInVertically(tween(260, delayMillis = 90)) { it / 2 }, exit = fadeOut(tween(120))),
                )
                val about = (episode?.overview ?: title.description).orEmpty()
                AnimatedVisibility(resting && about.isNotBlank(), enter = fadeIn(tween(500)) + expandVertically(tween(500)), exit = fadeOut(tween(150)) + shrinkVertically(tween(200))) {
                    Text(
                        about, localise = false, color = Color.White.copy(alpha = 0.86f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.shadowed(), modifier = Modifier.padding(top = 6.dp).widthIn(max = 440.dp).testTag("about"),
                    )
                }
            }
        }
    }
}

/** The logo, or the name in words when there isn't one. It breathes while something loads. */
@Composable
private fun Logo(title: Title, size: DpSize, big: Boolean, waiting: Boolean) {
    var failed by remember(title.logo) { mutableStateOf(title.logo == null) }
    val breath = if (waiting) breathing() else 1f
    val moving = Modifier.graphicsLayer {
        alpha = breath
        val s = 0.96f + 0.04f * breath
        scaleX = s
        scaleY = s
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
    }
    if (!failed) AsyncImage(
        title.logo, title.name, moving.size(size).testTag("logo"),
        contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, onError = { failed = true },
    ) else if (big) Text(
        title.name, localise = false, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.headlineMedium.shadowed(), modifier = moving.widthIn(max = 440.dp),
    )
}

@Composable
private fun breathing(): Float {
    val t = rememberInfiniteTransition(label = "loading")
    // It ends on whole, which is where it stays for someone who has animations turned off.
    val alpha by t.animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    return alpha
}

private fun TextStyle.shadowed() = copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 8f))

/** Paused for this long, it says more. */
private const val REST_MS = 2_500L
