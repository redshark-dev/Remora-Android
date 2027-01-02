package io.github.redshark_dev.remora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.SearchResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private const val PAGE = 50

/** The history while the library shows it, also behind a video. */
class OpenHistory(private val history: History, private val shorts: Shorts) : ViewModel() {
    val list = LazyGridState()
    val query = TextFieldState()
    var searching by mutableStateOf(false)
    private var loaded by mutableStateOf<Loaded?>(null)

    /** Gone from the storage at once. Only these copies can still be brought back. */
    private var removed by mutableStateOf(emptyMap<String, Removed>())
    val shown by derivedStateOf {
        loaded?.run { rows.with(removed.values.map(Removed::row).matching(query) { "${it.title} ${it.name}" }, more) }
    }
    val selection = Selection(Opening::id, Opening::seconds) { shown.orEmpty().filterNot(::gone) }

    private class Loaded(val query: String, val rows: List<Opening>, val more: Boolean)

    /** Once it is [back] it stands in until the storage has it again. */
    private class Removed(val row: Opening, val back: Boolean = false)

    /** Marked by hand once more, a video gets a new row with the ID of the removed one. */
    fun gone(row: Opening) = removed[row.id]?.let { !it.back && it.row.opened == row.opened } ?: false

    /** Never more rows than 2 pages past the screen, unless all of them are selected. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun load() = snapshotFlow {
        val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        Triple(query.text.trim().toString(), if (selection.whole) -1 else (last / PAGE + 2) * PAGE, shorts.on)
    }.flatMapLatest { (query, limit, hide) ->
        history.openings(query, limit, hide).map { Loaded(query, it, it.size == limit) }
    }.collect { now ->
        loaded = now
        if (removed.isEmpty()) return@collect
        val ids = now.rows.mapTo(mutableSetOf(), Opening::id)
        removed = removed.filterNot { (id, it) -> it.back && id in ids }
    }

    /** Its [rows] follow the screen, so a swipe loads its own. */
    fun reel(row: Opening): Reel {
        val query = query.text.trim().toString()
        val hide = shorts.on
        val rows = shown.orEmpty().filter { it.id == row.id || it.video != row.video && !gone(it) }
        val feed = Feed<SearchResult>(viewModelScope, R.string.loading_failed, { limit ->
            val more = runBlocking { history.openings(query, limit.toInt(), hide).first() }
            Batch(more.map { it.kept().result() }, "${more.size + PAGE}".takeIf { more.size == limit.toInt() })
        })
        feed.show(emptyList(), loaded?.run { "${this.rows.size + PAGE}".takeIf { more } })
        return Reel(row.video, rows.map { it.kept().result() }, feed)
    }

    fun remove(rows: List<Opening>) {
        removed = removed + rows.associate { it.id to Removed(it) }
        viewModelScope.launch(storage) { history.remove(rows.map(Opening::id)) }
    }

    fun bringBack(row: Opening) {
        removed = removed + (row.id to Removed(row, true))
        viewModelScope.launch(storage) { history.add(row) }
    }

    fun endSearch() {
        searching = false
        query.clearText()
    }

    fun close() {
        endSearch()
        selection.end()
        removed = emptyMap()
        list.requestScrollToItem(0)
    }
}

/** Puts the [removed] back in their places, as far down as these rows reach while there are [more]. */
fun List<Opening>.with(removed: List<Opening>, more: Boolean): List<Opening> {
    if (removed.isEmpty()) return this
    val ids = mapTo(mutableSetOf(), Opening::id)
    val until = if (more) last().opened else Long.MIN_VALUE
    return (this + removed.filter { it.id !in ids && it.opened >= until }).sortedWith(compareByDescending(Opening::opened).thenBy(Opening::id))
}

/** From the latest to the first. */
fun List<Opening>.days(zone: ZoneId): Map<LocalDate, List<Opening>> {
    var day = LocalDate.MAX
    var start = Long.MAX_VALUE
    return groupBy {
        if (it.opened < start) {
            day = Instant.ofEpochMilli(it.opened).atZone(zone).toLocalDate()
            start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        day
    }
}

fun Opening.kept() = Kept(video, "", title, name, seconds, thumbnail, 0, published, short = short, channelId = channel.ifEmpty { null })

@Composable
fun HistoryPage(history: OpenHistory, colours: Colours, edges: PaddingValues, open: (SearchResult, Reel?) -> Unit) {
    LaunchedEffect(history) { history.load() }
    LaunchedEffect(history) { snapshotFlow { history.query.text.toString() }.drop(1).collect { history.list.requestScrollToItem(0) } }
    val shown = history.shown ?: return
    val settings = LocalSettings.current
    val paused = settings[Switch.PauseHistory]
    LoadTitles(history.list, remember(shown) { shown.filter { it.title.isEmpty() }.associate { it.id to it.video } })
    val days = remember(shown) { shown.days(ZoneId.systemDefault()) }
    val first = days.keys.firstOrNull().takeUnless { paused }
    Box(Modifier.fillMaxSize()) {
        Videos(history.list, colours, edges, between = SMALL_GAP) {
            wide("heading", "head") {
                Row(Modifier.fillMaxWidth().height(32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Heading(if (paused) stringResource(R.string.paused) else first?.let { named(it) }.orEmpty(), colours)
                    Box(Modifier.clickable(role = Role.Button) { settings[Switch.PauseHistory] = !paused }.requiredHeight(48.dp).padding(start = 16.dp), Alignment.Center) {
                        BasicText(stringResource(if (paused) R.string.resume else R.string.pause), style = buttonType.copy(colours.text), maxLines = 1)
                    }
                }
            }
            for ((day, rows) in days) {
                if (day != first) wide("heading", day) { Heading(named(day), colours) }
                items(rows, Opening::id, contentType = { "video" }) { row ->
                    HistoryRow(history, row, colours, open)
                }
            }
        }
        if (shown.isEmpty()) {
            val whole = Modifier.fillMaxSize().padding(edges)
            if (history.query.text.isBlank()) Empty(R.drawable.ic_history, R.string.no_videos, colours, whole) else Empty(R.drawable.ic_search, R.string.no_results, colours, whole)
        }
        if (history.selection.active) SelectedHead(history.selection, colours, Modifier.padding(top = edges.calculateTopPadding()))
    }
}

/** On its own, a row that stayed the same is skipped when the next page loads. */
@Composable
private fun HistoryRow(history: OpenHistory, row: Opening, colours: Colours, open: (SearchResult, Reel?) -> Unit) {
    val gone = history.gone(row)
    val selection = history.selection
    val selecting = selection.active
    val video = LocalTitles.current.shown(row.kept())
    Swipeable(
        listOf(
            if (gone) SwipeAction(R.string.bring_back, { R.drawable.ic_undo }) { history.bringBack(row) }
            else SwipeAction(R.string.remove, { R.drawable.ic_trash }) { history.remove(listOf(row)) },
        ),
        colours,
        { if (gone) history.bringBack(row) else if (!selecting) open(video, history.reel(row)) },
        if (gone) emptyList() else swipesOf(row.video) { row.kept() }.right,
        marked = if (selecting && !gone) row.id in selection else null,
        mark = { selection.tap(row.id) }.takeUnless { gone },
    ) { SmallRow(video, colours, gone, it, share = row::share) }
}

private val thisYear = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
private val anyYear = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

@Composable
fun named(day: LocalDate): String {
    // An import without times.
    if (day.year < 1971) return stringResource(R.string.no_date)
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> day.format(if (day.year == today.year) thisYear else anyYear)
    }
}
