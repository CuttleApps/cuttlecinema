package io.github.shoalapps.cuttlecinema.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.data.CategoryRow
import io.github.shoalapps.cuttlecinema.data.Search
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.data.Watching
import io.github.shoalapps.cuttlecinema.data.typeName
import io.github.shoalapps.cuttlecinema.player.formatDuration
import kotlinx.coroutines.delay

/** Home, Films and Shows: every source's categories, each a row that loads by itself. [type] is null on Home. */
@Composable
fun Shelves(type: String?, onTitle: (Title, String?) -> Unit, onSources: () -> Unit, onAll: (CategoryRow) -> Unit) {
    val sources by AppGraph.store.sources.collectAsState()
    val watching by AppGraph.store.watching.collectAsState()
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The picked source may have been removed since.
    val source = picked?.takeIf { key -> sources.any { it.source.key == key } }
    val rows = remember(sources, type, source) { AppGraph.catalogues.rows(sources, type, source) }
    val state = rememberLazyListState()
    val mine = watching.filter { type == null || it.title.type == type }
    val (nextUp, carryOn) = mine.partition { it.isNext }
    val library = AppGraph.nuvio.library.filter { type == null || it.type == type }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("shelves"), state, contentPadding = PaddingValues(bottom = 48.dp)) {
            val first = mine.firstOrNull()
            if (type == null && source == null && first != null) item(key = "hero") { Hero(first) { onTitle(first.title, first.episodeKey) } }
            else item(key = "heading") { Heading(if (type == null) "Home" else typeName(type)) }
            if (sources.size > 1) item(key = "chips") {
                LazyRow(contentPadding = PaddingValues(start = Edge, end = Edge, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    item { Chip("All", source == null) { picked = null } }
                    items(sources, key = { it.source.key }) { e -> Chip(e.source.name, source == e.source.key) { picked = e.source.key } }
                }
            }
            if (source == null && carryOn.isNotEmpty()) item(key = "carry-on") { CarryOn("Carry on watching", carryOn, onTitle) }
            if (source == null && nextUp.isNotEmpty()) item(key = "next-up") { CarryOn("Next up", nextUp, onTitle) }
            if (source == null && library.isNotEmpty()) item(key = "library") {
                Shelf("Your Nuvio library") { items(library, key = { it.key }) { t -> PosterCard(t, Modifier.width(POSTER)) { onTitle(t, null) } } }
            }
            when {
                sources.isEmpty() -> item(key = "empty") {
                    Empty(Icons.Rounded.Extension, "Bring your own films", "CuttleCinema comes with nothing to watch built in. Add a Stremio or Nuvio add-on, or your own media server, and its films and shows appear here.") {
                        Button(onSources) { Text("Add a source") }
                    }
                }
                rows.isEmpty() -> item(key = "none") {
                    Empty(Icons.Rounded.Theaters, "Nothing to browse", "There are no categories to show here. You can bring back hidden ones in Sources, and Search may still find things.") { OutlinedButton(onSources) { Text("Sources") } }
                }
                else -> items(rows, key = { it.key }) { row -> CategoryShelf(row, { onTitle(it, null) }) { onAll(row) } }
            }
        }
        if (sources.isNotEmpty() && !state.canScrollBackward) IconButton({ AppGraph.catalogues.refresh(); AppGraph.sync.refresh() }, Modifier.align(Alignment.TopEnd).padding(20.dp)) { Icon(Icons.Rounded.Refresh, "Refresh") }
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).padding(2.dp))
    }
}

private val POSTER = 152.dp

/** What you watched last, across the top of Home. */
@Composable
private fun Hero(entry: Watching, onOpen: () -> Unit) {
    val title = entry.title
    val surface = MaterialTheme.colorScheme.surface
    Box(Modifier.fillMaxWidth().height(360.dp)) {
        AsyncImage(title.background ?: title.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to surface.copy(alpha = 0.92f), 0.65f to surface.copy(alpha = 0.1f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to surface)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = Edge, bottom = 28.dp).widthIn(max = 560.dp)) {
            NameOrLogo(title, 96.dp)
            val left = ((entry.durationMs - entry.positionMs) / 60_000).takeIf { !entry.isNext && it > 0 }
            Text(listOfNotNull(entry.label.ifBlank { null }, left?.let { "$it min left" }).joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            title.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp)) }
            Button({ onOpen(); AppGraph.player.playFirst() }, Modifier.padding(top = 16.dp)) {
                Icon(Icons.Rounded.PlayArrow, null)
                Text(if (entry.isNext) "Play ${entry.label}" else "Carry on", Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** The title's name as it's drawn on its poster, or else in words. */
@Composable
fun NameOrLogo(title: Title, height: androidx.compose.ui.unit.Dp, colour: Color = MaterialTheme.colorScheme.onSurface) {
    var failed by remember(title.logo) { mutableStateOf(title.logo == null) }
    if (failed) Text(title.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = colour, maxLines = 2, overflow = TextOverflow.Ellipsis)
    else AsyncImage(title.logo, title.name, Modifier.height(height).widthIn(max = 420.dp), onError = { failed = true }, alignment = Alignment.BottomStart, contentScale = ContentScale.Fit)
}

@Composable
private fun CarryOn(name: String, entries: List<Watching>, onTitle: (Title, String?) -> Unit) = Shelf(name) {
    items(entries, key = { it.title.key }) { e ->
        Card({ onTitle(e.title, e.episodeKey) }, Modifier.width(264.dp).testTag("carry-on")) {
            Box {
                WatchedPicture(e.title.background ?: e.title.poster, e.title.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f), false, e.fraction.takeIf { !e.isNext })
                IconButton({ AppGraph.store.forget(e.title) }, Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).background(Color.Black.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape)) { Icon(Icons.Rounded.Close, "Take off this list", Modifier.size(16.dp), tint = Color.White) }
            }
            Text(e.title.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            val place = if (e.isNext) "" else "${formatDuration(e.positionMs / 1000)} of ${formatDuration(e.durationMs / 1000)}"
            Text(listOf(e.label, place).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
    }
}

@Composable
private fun CategoryShelf(row: CategoryRow, onTitle: (Title) -> Unit, onAll: () -> Unit) {
    val list = AppGraph.catalogues.list(row, row.category.genres.firstOrNull().takeIf { row.category.needsGenre })
    LaunchedEffect(list) { list.start() }
    Shelf(row.category.name, row.source.name, onAll) {
        items(list.titles, key = { it.key }) { t -> PosterCard(t, Modifier.width(POSTER)) { onTitle(t) } }
        val error = list.error
        if (list.titles.isEmpty()) item(key = "state") {
            Box(Modifier.height(228.dp).width(420.dp), contentAlignment = Alignment.CenterStart) {
                when {
                    error != null -> Column { Text(error, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton(list::retry) { Text("Try again") } }
                    list.done -> Text("Nothing here right now.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Waiting()
                }
            }
        }
    }
}

/** All of one category, with the genres it offers. */
@Composable
fun CategoryPage(row: CategoryRow, onBack: () -> Unit, onTitle: (Title) -> Unit) {
    val genres = row.category.genres
    var genre by rememberSaveable { mutableStateOf(if (row.category.needsGenre) genres.firstOrNull() else null) }
    val list = AppGraph.catalogues.list(row, genre)
    LaunchedEffect(list) { list.start() }
    val state = rememberLazyGridState()
    LaunchedEffect(state, list) {
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.titles.size - 24 && !list.loading }
            .collect { if (it && list.titles.isNotEmpty() && list.error == null) list.more() }
    }
    Column(Modifier.fillMaxSize()) {
        Heading(row.category.name, "${row.source.name} · ${typeName(row.category.type)}", onBack)
        if (genres.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!row.category.needsGenre) item { Chip("All", genre == null) { genre = null } }
            items(genres) { g -> Chip(g, genre == g) { genre = if (genre == g && !row.category.needsGenre) null else g } }
        }
        Posters(list.titles, state, onTitle) {
            val error = list.error
            when {
                list.loading -> Waiting()
                error != null -> Empty(Icons.Rounded.Theaters, "That didn't load", error) { OutlinedButton(list::retry) { Text("Try again") } }
                list.titles.isEmpty() -> Empty(Icons.Rounded.Theaters, "Nothing here", "Try another genre.")
            }
        }
    }
}

@Composable
private fun Posters(titles: List<Title>, state: androidx.compose.foundation.lazy.grid.LazyGridState, onTitle: (Title) -> Unit, end: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(GridCells.Adaptive(POSTER), Modifier.fillMaxSize().testTag("posters"), state, PaddingValues(horizontal = Edge, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(titles, key = { it.key }) { t -> PosterCard(t) { onTitle(t) } }
        item(key = "end", span = { GridItemSpan(maxLineSpan) }) { end() }
    }
    VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).padding(2.dp))
}

@Composable
fun SearchPage(query: String, onQuery: (String) -> Unit, onTitle: (Title) -> Unit) {
    val sources by AppGraph.store.sources.collectAsState()
    var asked by remember { mutableStateOf(query) }
    // A moment after the last letter, so that a source isn't asked for every one of them.
    LaunchedEffect(query) { if (query.trim() != asked) { delay(500); asked = query.trim() } }
    val scope = rememberCoroutineScope()
    val search = remember(sources, asked) { if (asked.length < 2) null else Search(scope, sources, asked) }
    DisposableEffect(search) { onDispose { search?.cancel() } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = Edge, end = Edge, top = 24.dp, bottom = 8.dp)) {
            TextField(
                query, onQuery, Modifier.widthIn(max = 720.dp).fillMaxWidth().focusRequester(focus).testTag("search-field"),
                placeholder = { Text("Search every source") }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Rounded.Close, "Clear") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { asked = query.trim() }),
            )
        }
        if (search != null) Posters(search.titles, rememberLazyGridState(), onTitle) {
            Column {
                if (search.waiting > 0) Waiting()
                else if (search.titles.isEmpty() && search.problems.isEmpty()) Empty(Icons.Rounded.Search, "Nothing found", if (search.possible) "None of your sources have \"${search.query}\"." else "None of your sources can be searched.")
                search.problems.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
            }
        }
    }
}
