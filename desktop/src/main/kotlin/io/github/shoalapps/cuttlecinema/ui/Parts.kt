@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.shoalapps.cuttlecinema.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.cuttlecinema.data.Title
import java.awt.Desktop
import java.net.URI
import kotlinx.coroutines.launch

/** How far in from the window's sides everything starts. */
val Edge = 32.dp

/** A picture from the web. Until it's there, or when it never comes, [name] stands in for it. */
@Composable
fun Picture(url: String?, name: String, modifier: Modifier, corner: Dp = 12.dp) {
    var there by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (!there) Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp))
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), onSuccess = { there = true }, contentScale = ContentScale.Crop)
    }
}

/** Something to click with a picture on it, which comes forward a little under the mouse. */
@Composable
fun Card(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.(near: Boolean) -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val hovered by touch.collectIsHoveredAsState()
    val focused by touch.collectIsFocusedAsState()
    val near = hovered || focused
    val scale by animateFloatAsState(if (near) 1.04f else 1f)
    Column(modifier.scale(scale).clip(RoundedCornerShape(16.dp)).hoverable(touch).clickable(touch, null, onClick = onClick).pointerHoverIcon(PointerIcon.Hand)) { content(near) }
}

@Composable
fun PosterCard(title: Title, modifier: Modifier = Modifier, onClick: () -> Unit) = Card(onClick, modifier.testTag("poster")) { near ->
    Picture(title.poster, title.name, Modifier.fillMaxWidth().aspectRatio(2f / 3f), 16.dp)
    Text(title.name, style = MaterialTheme.typography.labelLarge, color = if (near) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp))
    Text(title.releaseInfo.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
}

/** A row that goes on past the window's side, with arrows for those without a wheel that tilts. */
@Composable
fun Shelf(name: String, note: String? = null, onAll: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val touch = remember { MutableInteractionSource() }
    val near by touch.collectIsHoveredAsState()
    Column(Modifier.padding(top = 20.dp).hoverable(touch)) {
        Row(
            Modifier.padding(start = Edge - 8.dp).clip(RoundedCornerShape(8.dp)).then(if (onAll != null) Modifier.clickable(onClick = onAll).pointerHoverIcon(PointerIcon.Hand) else Modifier).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
            if (onAll != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "See all", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            LazyRow(state = state, contentPadding = PaddingValues(horizontal = Edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
            fun move(by: Float) { scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.width * by) } }
            Arrow(near && state.canScrollBackward, Icons.Rounded.ChevronLeft, "Back", Alignment.CenterStart) { move(-0.8f) }
            Arrow(near && state.canScrollForward, Icons.Rounded.ChevronRight, "More", Alignment.CenterEnd) { move(0.8f) }
        }
    }
}

@Composable
private fun BoxScope.Arrow(shown: Boolean, icon: ImageVector, name: String, side: Alignment, onClick: () -> Unit) =
    AnimatedVisibility(shown, Modifier.align(side).padding(horizontal = 12.dp), enter = fadeIn(), exit = fadeOut()) {
        Surface(onClick, shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 6.dp) { Icon(icon, name, Modifier.padding(8.dp).size(28.dp)) }
    }

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(label, maxLines = 1) }, shape = RoundedCornerShape(10.dp), border = null,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.inverseSurface, selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface,
    ),
)

@Composable
fun Waiting(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }

@Composable
fun Empty(icon: ImageVector, name: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp).padding(top = 8.dp, bottom = 20.dp))
        action()
    }
}

@Composable
fun Heading(name: String, note: String? = null, onBack: (() -> Unit)? = null, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) Edge - 12.dp else Edge, end = Edge, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 8.dp else 0.dp)) {
            Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        extra()
    }
}

/** Settings that belong together, on one card. */
@Composable
fun Group(name: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 10.dp).widthIn(max = 820.dp)) {
        Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).animateContentSize(), content = content) }
    }
}

@Composable
private fun Line(name: String, note: String?, onClick: (() -> Unit)?, end: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 20.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}

@Composable
fun Toggle(name: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Line(name, note, { onChange(!on) }) { Switch(on, onChange) }

@Composable
fun Link(name: String, note: String?, onClick: () -> Unit) = Line(name, note, onClick) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
fun Choices(name: String, note: String?, options: List<String>, selected: Int, onChoose: (Int) -> Unit) = Line(name, note, null) {
    SingleChoiceSegmentedButtonRow(Modifier.width((options.size * 112).dp)) {
        options.forEachIndexed { i, o -> SegmentedButton(i == selected, { onChoose(i) }, SegmentedButtonDefaults.itemShape(i, options.size)) { Text(o, maxLines = 1) } }
    }
}

/** An episode's picture, with a tick when it's been watched, or how far you got. */
@Composable
fun WatchedPicture(url: String?, name: String, modifier: Modifier, watched: Boolean, place: Float?) {
    Box(modifier.clip(RoundedCornerShape(12.dp))) {
        Picture(url, name, Modifier.fillMaxSize())
        if (watched) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, "Watched", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        if (place != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.35f))) {
            Box(Modifier.fillMaxWidth(place).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        }
    }
}

/** Only ever a web page: an add-on could send anything as a link. */
fun openInBrowser(url: String) {
    val uri = runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme.equals("https", true) || it.scheme.equals("http", true) } ?: return
    val system = System.getProperty("os.name").lowercase()
    // Java's own way needs parts of GNOME on Linux, which many computers don't have.
    if ("linux" in system) runCatching { ProcessBuilder("xdg-open", uri.toASCIIString()).apply { environment().remove("LD_LIBRARY_PATH") }.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
    else runCatching { Desktop.getDesktop().browse(uri) }
}
