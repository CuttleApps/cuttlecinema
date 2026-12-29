@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.shoalapps.cuttlecinema.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.shoalapps.cuttlecinema.AppGraph
import io.github.shoalapps.cuttlecinema.R
import io.github.shoalapps.cuttlecinema.data.CategoryRow
import io.github.shoalapps.cuttlecinema.data.Search
import io.github.shoalapps.cuttlecinema.data.SourceEntry
import io.github.shoalapps.cuttlecinema.data.Title
import io.github.shoalapps.cuttlecinema.data.typeName
import io.github.shoalapps.cuttlecinema.ui.TabReselect
import io.github.shoalapps.cuttlecinema.ui.components.CategoryShelf
import io.github.shoalapps.cuttlecinema.ui.components.CarryOnRow
import io.github.shoalapps.cuttlecinema.ui.components.EmptyState
import io.github.shoalapps.cuttlecinema.ui.components.LoadingRow
import io.github.shoalapps.cuttlecinema.ui.components.LibraryShelf
import io.github.shoalapps.cuttlecinema.ui.components.LocalBottomPadding
import io.github.shoalapps.cuttlecinema.ui.components.PosterCard
import io.github.shoalapps.cuttlecinema.ui.components.listPadding
import io.github.shoalapps.cuttlecinema.ui.components.staggeredReveal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.shoalapps.common.ui.LocalisedIcon as Icon
import io.github.shoalapps.common.ui.LocalisedText as Text

/**
 * Home, Films and Shows: every source's categories, each a row that loads by itself. [type] is null
 * on Home, which has them all.
 */
@Composable
fun ShelvesScreen(
    route: String,
    type: String?,
    onTitle: (Title, String?) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onSources: () -> Unit,
    onAll: (CategoryRow) -> Unit,
) {
    val sources by AppGraph.store.sources.collectAsState()
    val watching by AppGraph.store.watching.collectAsState()
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The picked source may have been removed since.
    val source = picked?.takeIf { key -> sources.any { it.source.key == key } }
    val rows = remember(sources, type, source) { AppGraph.catalogues.rows(sources, type, source) }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        refreshing = true
        AppGraph.catalogues.refresh()
        AppGraph.sync.refresh()
        // Each row shows its own progress from here, so this doesn't wait for the slowest.
        scope.launch { delay(400); refreshing = false }
    }
    // Tapping the tab again goes to the top, and once there it refreshes, as in CuttleTube.
    LaunchedEffect(rows) {
        TabReselect.taps.collect { if (it == route) { if (listState.canScrollBackward) listState.animateScrollToItem(0) else refresh() } }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                scrollBehavior = scroll,
                title = { if (type == null) AppLogo() else Text(typeName(type), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "Search") }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                },
            )
        },
    ) { pad ->
        val ptr = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = refresh,
            state = ptr,
            indicator = { PullToRefreshDefaults.LoadingIndicator(state = ptr, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter)) },
            modifier = Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()),
        ) {
            LazyColumn(Modifier.fillMaxSize().testTag("shelves"), state = listState, contentPadding = listPadding(LocalBottomPadding.current)) {
                if (sources.isNotEmpty()) item(key = "chips") { SourceChips(sources, source, { picked = it }, onSources) }
                val (nextUp, carryOn) = watching.filter { type == null || it.title.type == type }.partition { it.isNext }
                if (source == null && carryOn.isNotEmpty()) item(key = "carry-on") { CarryOnRow(carryOn) { onTitle(it.title, it.episodeKey) } }
                if (source == null && nextUp.isNotEmpty()) item(key = "next-up") { CarryOnRow(nextUp, next = true) { onTitle(it.title, it.episodeKey) } }
                val library = AppGraph.nuvio.library.filter { type == null || it.type == type }
                if (source == null && library.isNotEmpty()) item(key = "library") { LibraryShelf(library) { onTitle(it, null) } }
                when {
                    sources.isEmpty() -> item(key = "empty") {
                        EmptyState(Icons.Rounded.Extension, "Bring your own films", "CuttleCinema comes with nothing to watch built in. Add a Stremio or Nuvio add-on and its films and shows appear here.") {
                            Button(onClick = onSources) { Text("Add a source") }
                        }
                    }
                    rows.isEmpty() -> item(key = "none") {
                        EmptyState(
                            Icons.Rounded.Theaters, "Nothing to browse",
                            if (sources.any { source == null || it.source.key == source } && sources.any { it.hidden.isNotEmpty() }) "There are no categories to show here. You can bring back hidden ones in Sources."
                            else "There are no categories to show here. Search may still find things.",
                        ) { OutlinedButton(onClick = onSources) { Text("Sources") } }
                    }
                    else -> items(rows, key = { it.key }) { row ->
                        CategoryShelf(row, AppGraph.catalogues.list(row), { onTitle(it, null) }, { onAll(row) })
                    }
                }
            }
        }
    }
}

/** All, one for each source, and a plus to add another. */
@Composable
private fun SourceChips(sources: List<SourceEntry>, selected: String?, onSelect: (String?) -> Unit, onAdd: () -> Unit) {
    LazyRow(
        Modifier.testTag("source-chips"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "all") { Chip("All", selected == null, localise = true) { onSelect(null) } }
        items(sources, key = { it.source.key }) { e -> Chip(e.source.name, selected == e.source.key) { onSelect(e.source.key) } }
        item(key = "add") {
            Surface(onClick = onAdd, shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(Modifier.size(width = 40.dp, height = 32.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, "Add a source", Modifier.size(20.dp)) }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, localise: Boolean = false, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label, localise = localise, maxLines = 1) },
    shape = RoundedCornerShape(8.dp),
    colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.inverseSurface,
        selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ),
    border = null,
)

@Composable
private fun AppLogo() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(painterResource(R.drawable.ic_stat_cuttle), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Text("CuttleCinema", localise = false, style = MaterialTheme.typography.titleLargeEmphasized, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}

/** All of one category, with the genres it offers. */
@Composable
fun CategoryScreen(row: CategoryRow, onBack: () -> Unit, onTitle: (Title) -> Unit) {
    val genres = row.category.genres
    var genre by rememberSaveable { mutableStateOf(if (row.category.needsGenre) genres.first() else null) }
    val list = AppGraph.catalogues.list(row, genre)
    LaunchedEffect(list) { list.start() }
    val state = rememberLazyGridState()
    LaunchedEffect(state, list) {
        snapshotFlow { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.titles.size - 9 && !list.loading }
            .collect { if (it && list.titles.isNotEmpty() && list.error == null) list.more() }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(row.category.name) },
                subtitle = { Text("${row.source.name} · ${typeName(row.category.type)}", localise = false) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp),
            Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()),
            state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPadding.current + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (row.category.genres.isNotEmpty()) item(key = "genres", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!row.category.needsGenre) item { Chip("All", genre == null, localise = true) { genre = null } }
                    items(row.category.genres) { g -> Chip(g, genre == g) { genre = if (genre == g && !row.category.needsGenre) null else g } }
                }
            }
            itemsIndexed(list.titles, key = { _, t -> t.key }) { i, t -> PosterCard(t, { onTitle(t) }, Modifier.staggeredReveal(i)) }
            item(key = "end", span = { GridItemSpan(maxLineSpan) }) {
                val error = list.error
                when {
                    list.loading -> LoadingRow()
                    error != null -> EmptyState(Icons.Rounded.Theaters, "That didn't load", error) { OutlinedButton(onClick = list::retry) { Text("Try again") } }
                    list.titles.isEmpty() -> EmptyState(Icons.Rounded.Theaters, "Nothing here", "Try another genre.")
                }
            }
        }
    }
}

@Composable
fun SearchScreen(onBack: () -> Unit, onTitle: (Title) -> Unit) {
    val sources by AppGraph.store.sources.collectAsState()
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val search = remember(sources, query) { if (query.isBlank()) null else Search(scope, sources, query) }
    DisposableEffect(search) { onDispose { search?.cancel() } }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (query.isBlank()) focus.requestFocus() }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                title = {
                    TextField(
                        typed, { typed = it },
                        placeholder = { Text("Search every source") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        trailingIcon = { if (typed.isNotEmpty()) IconButton(onClick = { typed = ""; focus.requestFocus() }) { Icon(Icons.Rounded.Close, "Clear") } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { query = typed.trim(); keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().padding(end = 12.dp).focusRequester(focus).testTag("search-field"),
                    )
                },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp),
            Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).testTag("search-results"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalBottomPadding.current + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (search == null) return@LazyVerticalGrid
            items(search.titles.size, key = { search.titles[it].key }) { i -> search.titles[i].let { t -> PosterCard(t, { onTitle(t) }) } }
            item(key = "end", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    if (search.waiting > 0) LoadingRow()
                    else if (search.titles.isEmpty() && search.problems.isEmpty()) EmptyState(
                        Icons.Rounded.Search, "Nothing found",
                        if (search.possible) "None of your sources have \"${search.query}\"." else "None of your sources can be searched.",
                    )
                    search.problems.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp)) }
                }
            }
        }
    }
}
