package io.github.shoalapps.cuttlecinema.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

/** One category's titles, loaded a page at a time and apart from every other's. [kept] and [key] give last time's until then. */
class TitleList(private val scope: CoroutineScope, private val paged: Boolean, private val kept: Kept, private val key: String, private val fetch: suspend (skip: Int) -> List<Title>) {
    var titles by mutableStateOf<List<Title>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var done by mutableStateOf(false); private set
    private var asked = 0

    fun start() {
        if (titles.isNotEmpty() || error != null || loading || done) return
        scope.launch { kept.titles(key)?.let { if (asked == 0 && !done) titles = it } }
        more()
    }

    fun retry() { error = null; more() }

    fun more() {
        if (loading || done) return
        loading = true
        scope.launch {
            try {
                val next = fetch(asked)
                // The first page takes the place of last time's.
                val before = if (asked == 0) emptyList() else titles
                if (asked == 0) launch { kept.keep(key, next) }
                asked += next.size
                titles = Merge.list(before + next)
                // Some add-ons send the same page for ever instead of an empty one.
                done = !paged || titles.size == before.size
                error = null
            } catch (e: SourceException) {
                error = e.message
            } finally { loading = false }
        }
    }
}

/** A row on Home: one source's category. */
data class CategoryRow(val source: Source, val category: Category) {
    val key get() = "${source.key}|${category.key}"
}

/** Every source's categories, shared by Home, Films and Shows so that each one loads once. */
class Catalogues(private val scope: CoroutineScope, private val store: Store, private val kept: Kept) {
    private val lists = mutableStateMapOf<String, TitleList>()

    init {
        scope.launch {
            var before = emptySet<String>()
            store.sources.collect { entries ->
                val now = entries.map { it.source.key }.toSet()
                // Taking a source out takes out what it said too.
                if (!now.containsAll(before)) kept.clear()
                before = now
            }
        }
    }

    /** Rows for one [type] and one source, or for all of them where those are null. */
    fun rows(entries: List<SourceEntry>, type: String?, source: String?): List<CategoryRow> =
        entries.filter { source == null || it.source.key == source }
            .flatMap { e -> e.shown.filter { type == null || it.type == type }.map { CategoryRow(e.source, it) } }

    fun row(key: String): CategoryRow? = rows(store.sources.value, null, null).firstOrNull { it.key == key }

    fun list(row: CategoryRow, genre: String? = null): TitleList = lists.getOrPut(row.key + "|" + genre.orEmpty()) {
        TitleList(scope, row.category.paged, kept, row.key + "|" + genre.orEmpty()) { skip -> row.source.titles(row.category, genre, skip) }
    }

    /** Forgets what's loaded. The rows on screen ask again, each for itself. */
    fun refresh() = lists.clear()
}

/** One search of every source at once. Results show as each source answers, with duplicates merged. */
class Search(parent: CoroutineScope, entries: List<SourceEntry>, val query: String) {
    private val searchable = entries.map { it.source }.filter { it.canSearch }
    private val found = arrayOfNulls<List<Title>>(searchable.size)
    val possible = searchable.isNotEmpty()
    var titles by mutableStateOf<List<Title>>(emptyList()); private set
    var problems by mutableStateOf<List<String>>(emptyList()); private set
    /** Sources still to answer. */
    var waiting by mutableStateOf(searchable.size); private set
    private val jobs: List<Job> = searchable.mapIndexed { i, source ->
        parent.launch {
            try {
                found[i] = source.search(query)
                titles = Merge.list(found.filterNotNull().flatten())
            } catch (e: SourceException) {
                problems = problems + "${source.name}: ${e.message}"
            } finally { waiting-- }
        }
    }

    fun cancel() = jobs.forEach { it.cancel() }
}

/** "movie" and "series" in words people use; other types are the source's own. */
fun typeName(type: String) = when (type) {
    "movie" -> "Films"
    "series" -> "Shows"
    "tv" -> "Live TV"
    "channel" -> "Channels"
    else -> type.replaceFirstChar { it.titlecase() }
}
