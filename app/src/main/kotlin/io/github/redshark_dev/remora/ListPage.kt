package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop

/** The videos of a [playlist] come from YouTube through [feed], those of every other list from this device. */
class OpenList(val id: String, val playlist: KeptPlaylist? = null, val feed: Feed<SearchResult>? = null) {
    val state = LazyGridState()
    val query = TextFieldState()
    var typing by mutableStateOf(false)
    val searching get() = typing || query.text.isNotEmpty()

    /** Kept here so they are still there after a video. */
    var stored by mutableStateOf<List<Kept>?>(null)

    /** What a tap on the bookmark changed, ahead of the storage. */
    var kept by mutableStateOf<Boolean?>(null)

    val shownStored by derivedStateOf { stored?.found { "${it.title} ${it.channel}" } }
    val shownLoaded by derivedStateOf { feed?.items.orEmpty().found { "${it.title} ${it.channel}" } }

    private fun <T> List<T>.found(text: (T) -> String) = if (query.text.isBlank()) this else matching(query.text, text)
}

fun openPlaylist(youtube: YouTube, scope: CoroutineScope, playlist: KeptPlaylist) =
    OpenList(playlist.id, playlist, Feed(scope, R.string.loading_failed, youtube::moreOfPlaylist).apply { start { youtube.playlist(playlist.id) } })

/** A swipe on a video belongs to the video, everywhere else it moves the [page]. */
@Composable
fun ListPage(list: OpenList, page: Sheet, colours: Colours, top: Dp, bottom: Dp, open: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    fun endSearch() {
        focus.clearFocus()
        list.query.clearText()
    }
    fun play(video: String) {
        focus.clearFocus()
        open(video)
    }
    BackHandler(page.open && list.searching, ::endSearch)
    LaunchedEffect(list) { snapshotFlow { list.query.text.toString() }.drop(1).collect { list.state.requestScrollToItem(0) } }
    Box(Modifier.fillMaxSize()) {
        val end = edge + underBar()
        if (list.playlist != null && list.feed != null) FromYouTube(list, list.playlist, list.feed, colours, top, end, ::play)
        else FromHere(list, colours, top, end, ::play)
        Bar(
            colours,
            if (list.searching) R.drawable.ic_close else R.drawable.ic_back,
            if (list.searching) R.string.close else R.string.back,
            { if (list.searching) endSearch() else page.close() },
            Modifier.padding(bottom = edge),
        ) { SearchField(list.query, colours, { list.typing = it }) { focus.clearFocus() } }
    }
}

@Composable
private fun FromHere(list: OpenList, colours: Colours, top: Dp, end: Dp, open: (String) -> Unit) {
    val mine = LocalMyLists.current
    LaunchedEffect(list) { mine.videos(list.id).collect { list.stored = it } }
    val own = mine.own.collectAsState().value ?: return
    val all = list.stored ?: return
    val shelf = Shelf.entries.find { it.name == list.id }
    val name = if (shelf != null) stringResource(shelf.label) else own.find { it.id == list.id }?.name.orEmpty()
    val there = remember(all) { all.filterNot { it.gone } }
    val shown = list.shownStored.orEmpty()
    Entries(
        list,
        shown,
        { it.video },
        colours,
        top,
        end,
        { Head(name, 1, facts(there.size, there.sumOf { it.seconds }), colours) {} },
        { if (shown.isEmpty()) if (all.isEmpty()) Empty(shelf?.icon ?: R.drawable.ic_new, R.string.no_videos, colours, it) else Empty(R.drawable.ic_search, R.string.no_results, colours, it) },
    ) { video ->
        // In Saved the button takes a video out, so it stays there to be brought back.
        CompactVideo(video.result(), video.channel, colours, open, mine.actions(video.video, shelf == Shelf.Saved) { video }, video.gone)
    }
}

@Composable
private fun FromYouTube(list: OpenList, playlist: KeptPlaylist, feed: Feed<SearchResult>, colours: Colours, top: Dp, end: Dp, open: (String) -> Unit) {
    val mine = LocalMyLists.current
    val haptics = LocalHapticFeedback.current
    val playlists by mine.playlists.collectAsState()
    val stored = playlists?.find { it.id == list.id }
    val kept = list.kept ?: (stored != null && !stored.gone)
    val whole = feed.rest == Feed.Rest.End
    val known = stored ?: playlist
    val counted = pluralStringResource(R.plurals.count, feed.items.size, feed.items.size)
    val count = if (whole && known.count?.filter(Char::isDigit) != "${feed.items.size}") counted else known.count
    val seconds = if (whole) remember(feed.items) { feed.items.sumOf { secondsOf(it.length) } } else known.seconds
    LaunchedEffect(whole, stored != null) { if (whole && stored != null) mine.write { loaded(list.id, count, seconds) } }
    // Searching goes through all of it, so it loads the rest.
    LoadAhead(feed, list.state) { if (list.query.text.isBlank()) feed.items.size else 0 }
    val shown = list.shownLoaded
    Entries(
        list,
        shown,
        { it.id },
        colours,
        top,
        end,
        {
            Head(playlist.title, 2, listOfNotNull(count, duration(seconds), playlist.channel), colours) {
                Box(
                    Modifier.toggleable(kept, role = Role.Checkbox) { on ->
                        haptics.performHapticFeedback(if (on) HapticFeedbackType.Confirm else HapticFeedbackType.ContextClick)
                        list.kept = on
                        mine.write { put((stored ?: playlist.copy(since = System.currentTimeMillis())).copy(count = count, seconds = seconds, gone = !on)) }
                    }.size(48.dp),
                    Alignment.Center,
                ) { Icon(if (kept) R.drawable.ic_saved else R.drawable.ic_save, stringResource(R.string.keep), colours.text) }
            }
        },
        { Rest(feed, Missing.Videos.unless(feed.items.isNotEmpty()), colours, it, shown.isEmpty()) },
    ) { CompactVideo(it.copy(channel = it.channel ?: playlist.channel), playlist.channel.orEmpty(), colours, open) }
}

/** What stands instead of videos or after them is [rest]. */
@Composable
private fun <T> Entries(
    list: OpenList,
    shown: List<T>,
    id: (T) -> String,
    colours: Colours,
    top: Dp,
    end: Dp,
    head: @Composable () -> Unit,
    rest: @Composable (Modifier) -> Unit,
    row: @Composable LazyGridItemScope.(T) -> Unit,
) = if (shown.isEmpty()) {
    // Scrolls without rows too, to unfold the banner of a channel.
    Column(Modifier.fillMaxSize().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).padding(16.dp, top, 16.dp, end)) {
        head()
        rest(Modifier.weight(1f).fillMaxWidth())
    }
} else {
    Rows(list.state, end, top = top) {
        wide("heading") { head() }
        items(shown, id, contentType = { "video" }) { row(it) }
        wide("rest") { rest(Modifier.fillMaxWidth()) }
    }
}

/** Only says what the list is. [mark] is an icon for the list itself. */
@Composable
private fun Head(name: String, lines: Int, facts: List<String>, colours: Colours, mark: @Composable () -> Unit) = Column(Modifier.padding(bottom = 4.dp)) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(name, Modifier.weight(1f, fill = false), nameType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = lines)
        mark()
    }
    Facts(facts, colours, facts.lastIndex)
}

@Composable
private fun facts(count: Int, seconds: Long) = listOfNotNull(pluralStringResource(R.plurals.count, count, count), duration(seconds))

/** All in 1 line. The one at [long] gives way. */
@Composable
fun Facts(facts: List<String>, colours: Colours, long: Int) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    facts.forEachIndexed { index, fact ->
        BasicText(fact, if (index == long) Modifier.weight(1f, fill = false) else Modifier, metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}
