@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.components

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.shoalapps.common.expressive.ShapeIcon
import io.github.shoalapps.cuttlecinema.data.CategoryRow
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.data.TitleList
import io.github.shoalapps.cuttlecinema.data.Watching
import io.github.shoalapps.cuttlecinema.data.typeName
import kotlinx.coroutines.delay
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/** Extra space lists need at the bottom (nav bar / mini player). */
val LocalBottomPadding = staticCompositionLocalOf { 0.dp }

fun listPadding(bottom: Dp) = PaddingValues(bottom = bottom + 8.dp)

/** True on tablets, foldables and desktop windows, where pages get a two-pane layout. */
@Composable
fun isWideScreen(): Boolean = LocalConfiguration.current.screenWidthDp >= 840

/** Where a tapped picture was on screen, so the player can grow out of it. */
object LaunchOrigin {
    private var id: String? = null
    private var rect: Rect? = null

    fun set(titleId: String, bounds: Rect) { id = titleId; rect = bounds }

    fun take(titleId: String?): Rect? {
        val r = if (titleId != null && titleId == id) rect else null
        id = null; rect = null
        return r
    }
}

/** Expressive "squish" when pressed. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, pressed: Float = 0.97f): Modifier {
    val isPressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) pressed else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Items rise and fade in one after another the first time a list appears. */
@Composable
fun Modifier.staggeredReveal(index: Int): Modifier {
    val anim = remember { Animatable(if (index < 10) 0f else 1f) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        if (anim.value < 1f) {
            delay(index * 45L)
            anim.animateTo(1f, tween(380))
        }
    }
    return graphicsLayer {
        alpha = anim.value
        translationY = with(density) { 24.dp.toPx() } * (1f - anim.value)
    }
}

fun openExternal(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
        .onFailure { toast(context, "No app on this phone can open that") }
}

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

val PosterWidth = 124.dp

/** A film poster with its name beneath. */
@Composable
fun PosterCard(title: Title, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    Column(
        modifier
            .pressScale(source)
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = source, indication = ripple()) {
                bounds?.let { LaunchOrigin.set(title.key, it) }
                onClick()
            }
            .padding(bottom = 8.dp),
    ) {
        Picture(title.poster, title.name, Modifier.fillMaxWidth().aspectRatio(2f / 3f).onGloballyPositioned { bounds = it.boundsInRoot() }, 16.dp)
        Text(
            title.name,
            localise = false,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
        )
        Text(
            title.releaseInfo.orEmpty(),
            localise = false,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** A picture, or the name in its place when there's none. */
@Composable
fun Picture(url: String?, name: String, modifier: Modifier, corner: Dp = 12.dp) {
    var failed by remember(url) { mutableStateOf(url == null) }
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (failed) Text(
            name,
            localise = false,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp),
        )
        else AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { failed = true })
    }
}

@Composable
fun SectionHeader(title: String, detail: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "See all", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One source's category as a row of posters that carries on loading as it's scrolled. */
@Composable
fun CategoryShelf(row: CategoryRow, list: TitleList, onTitle: (Title) -> Unit, onAll: () -> Unit) {
    LaunchedEffect(list) { list.start() }
    Column(Modifier.fillMaxWidth().testTag("shelf-${row.category.id}")) {
        SectionHeader(row.category.name, "${row.source.name} · ${typeName(row.category.type)}", onAll)
        val error = list.error
        when {
            error != null && list.titles.isEmpty() -> Column(Modifier.padding(horizontal = 16.dp)) {
                Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = list::retry, modifier = Modifier.padding(top = 8.dp)) { Text("Try again") }
            }
            list.titles.isEmpty() && list.loading -> PosterSkeletons()
            list.titles.isEmpty() -> Text(
                "Nothing here at the moment.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            else -> {
                val state = rememberLazyListState()
                LaunchedEffect(state, list) {
                    snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.titles.size - 5 && !list.loading }
                        .collect { if (it && list.error == null) list.more() }
                }
                LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(list.titles, key = { _, t -> t.key }) { i, t ->
                        PosterCard(t, { onTitle(t) }, Modifier.width(PosterWidth).staggeredReveal(i))
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterSkeletons() {
    Row(Modifier.padding(start = 16.dp).height(PosterWidth * 1.5f + 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { Box(Modifier.width(PosterWidth).aspectRatio(2f / 3f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) }
    }
}

/** Films and shows saved in someone's Nuvio library. */
@Composable
fun LibraryShelf(titles: List<Title>, onTitle: (Title) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("library")) {
        SectionHeader("Your library", "Nuvio")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(titles, key = { _, t -> t.key }) { i, t -> PosterCard(t, { onTitle(t) }, Modifier.width(PosterWidth).staggeredReveal(i)) }
        }
    }
}

/** Films and episodes you're part way through, or the episodes that come [next], from every source. */
@Composable
fun CarryOnRow(watching: List<Watching>, next: Boolean = false, onOpen: (Watching) -> Unit) {
    Column(Modifier.testTag(if (next) "next-up" else "carry-on")) {
        SectionHeader(if (next) "Next up" else "Carry on watching")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(watching, key = { it.title.key }) { w ->
                val source = remember { MutableInteractionSource() }
                var bounds by remember { mutableStateOf<Rect?>(null) }
                Column(
                    Modifier.width(220.dp).animateItem().pressScale(source).clip(RoundedCornerShape(16.dp))
                        .clickable(interactionSource = source, indication = ripple()) {
                            bounds?.let { LaunchOrigin.set(w.title.key, it) }
                            onOpen(w)
                        }
                        .padding(bottom = 8.dp),
                ) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).onGloballyPositioned { bounds = it.boundsInRoot() }) {
                        Picture(w.title.background ?: w.title.poster, w.title.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f), 0.dp)
                        if (!next) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.4f))) {
                            Box(Modifier.fillMaxWidth(w.fraction).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                        }
                    }
                    Text(w.title.name, localise = false, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                    if (w.label.isNotEmpty()) Text(w.label, localise = false, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

/** A big shape, a line or two, and what to do about it. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ShapeIcon(icon, 128.dp, container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        action()
    }
}

@Composable
fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
}
