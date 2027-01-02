package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.util.lerp
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.PlaylistPage
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.YouTube
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The videos of a [playlist] come from YouTube through [feed], those of every other list from this device. */
class OpenList(val id: String, val playlist: KeptPlaylist? = null, val feed: Feed<SearchResult>? = null) {
    val state = LazyGridState()
    val query = TextFieldState()
    var searching by mutableStateOf(false)

    /** Who made the [playlist], once YouTube has said so. */
    var owner by mutableStateOf<Owner?>(null)

    /** Kept here so they are still there after a video. */
    var stored by mutableStateOf<List<Kept>?>(null)

    /** What a tap on the bookmark changed, ahead of the storage. */
    var kept by mutableStateOf<Boolean?>(null)

    val shownStored by derivedStateOf { stored?.found { "${it.title} ${it.channel}" } }
    val shownLoaded by derivedStateOf { feed?.items.orEmpty().found { "${it.title} ${it.channel}" } }

    val selection = selection { if (feed == null) shownStored.orEmpty().filterNot(Kept::gone) else shownLoaded.map { it.kept(playlist?.channel) } }

    var editing by mutableStateOf<Editing?>(null)
        private set

    /** The new name, ahead of the storage. */
    var renamed by mutableStateOf<String?>(null)
        private set

    fun edit(name: String) {
        editing = Editing(name, stored.orEmpty())
    }

    fun endEditing(mine: MyLists) {
        val done = editing ?: return
        editing = null
        val name = done.name.text.trim().toString().ifEmpty { null }
        if (name != null) renamed = name
        stored = (if (done.moved) done.videos else stored.orEmpty()).filterNot { kept -> done.videos.any { it.gone && it.video == kept.video } }
        mine.write {
            if (name != null) edit(id) { copy(name = name) }
            forgetGone(id)
        }
    }

    private fun <T> List<T>.found(text: (T) -> String) = if (query.text.isBlank()) this else matching(query.text, text)
}

fun openPlaylist(youtube: YouTube, shorts: Shorts, scope: CoroutineScope, playlist: KeptPlaylist, loaded: PlaylistPage? = null) =
    OpenList(playlist.id, playlist, Feed(scope, R.string.loading_failed, youtube::moreOfPlaylist, shorts::hides)).apply {
        feed?.start {
            val page = loaded ?: youtube.playlist(playlist.id)
            owner = page.owner
            page.videos
        }
    }

/** A swipe on a video belongs to the video, everywhere else it moves the [page]. */
@Composable
fun ListPage(list: OpenList, page: Sheet, colours: Colours, top: Dp, bottom: Dp) {
    val focus = LocalFocusManager.current
    val mine = LocalMyLists.current
    val playback = LocalPlayback.current
    val editing = list.editing != null
    val selection = list.selection
    val selecting = selection.active
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    fun endSearch() {
        focus.clearFocus()
        list.query.clearText()
        list.searching = false
    }
    /** While searching these are only the ones found. */
    fun play(videos: List<Kept>) {
        focus.clearFocus()
        playback.play(videos, list.feed.takeIf { list.query.text.isBlank() }, list.feed?.items?.find { it.id == videos.firstOrNull()?.video }?.views)
    }
    fun whole(use: (List<Kept>) -> Unit) {
        val feed = list.feed ?: return use(list.stored.orEmpty().filterNot(Kept::gone))
        playback.withAll(feed.items.map { it.kept(list.playlist?.channel) }, feed, use)
    }
    fun endEditing() {
        focus.clearFocus()
        list.endEditing(mine)
    }
    BackHandler(page.open && list.searching, ::endSearch)
    BackHandler(page.open && editing, ::endEditing)
    BackHandler(page.open && selecting, selection::end)
    LaunchedEffect(list) { snapshotFlow { list.query.text.toString() }.drop(1).collect { list.state.requestScrollToItem(0) } }
    Box(Modifier.fillMaxSize()) {
        val end = edge + underBar()
        if (list.playlist != null && list.feed != null) FromYouTube(list, list.playlist, list.feed, colours, top, end, ::whole, ::play)
        else FromHere(list, colours, top, end, ::endSearch, ::whole, ::play)
        if (selecting) SelectedHead(selection, colours, Modifier.padding(top = top - 8.dp))
        Bar(
            colours,
            if (selecting || list.searching) R.drawable.ic_close else R.drawable.ic_back,
            if (selecting || list.searching) R.string.close else R.string.back,
            { if (selecting) selection.end() else if (list.searching) endSearch() else page.close() }.takeUnless { editing },
            Modifier.padding(bottom = edge),
            delete = {
                endEditing()
                mine.edit(list.id) { copy(gone = true) }
                page.close()
            }.takeIf { editing },
        ) {
            val remove = SwipeAction(R.string.remove, { R.drawable.ic_trash }) {
                val videos = selection.chosen.map(Kept::video)
                mine.write { mark(list.id, videos, true) }
                selection.end()
            }
            val export = if (list.id == DOWNLOADS) exporting { selection.chosen.map(Kept::video) } else null
            val removes = list.feed == null && list.id != Shelf.Liked.name && list.id != Shelf.Disliked.name
            Selecting(selection, selection.actions(loads = list.id != DOWNLOADS) { it } + listOfNotNull(export, remove.takeIf { removes }), colours) {
                Crossfade(if (editing) Pill.Edit else if (list.searching) Pill.Search else Pill.Play, animationSpec = tween(150)) {
                    when (it) {
                        Pill.Edit -> PillButton(R.drawable.ic_check, R.string.done, colours, white = true, press = ::endEditing)
                        Pill.Search -> SearchField(list.query, colours, {}, start = list.query.text.isEmpty()) { focus.clearFocus() }
                        Pill.Play -> {
                            val some = list.feed?.items?.isNotEmpty() ?: list.stored.orEmpty().any { video -> !video.gone }
                            val ways = listOf(
                                SwipeAction(R.string.shuffle, { R.drawable.ic_shuffle }) { whole { all -> playback.play(all.shuffled()) } },
                                SwipeAction(R.string.next, { R.drawable.ic_first }) { whole(playback::queueNext) },
                                SwipeAction(R.string.last, { R.drawable.ic_last }) { whole(playback::queueLast) },
                            )
                            Row {
                                Box(Modifier.clickable(role = Role.Button) { list.searching = true }.size(BAR), Alignment.Center) {
                                    Icon(R.drawable.ic_search, stringResource(R.string.search), colours.text)
                                }
                                Box(Modifier.weight(1f)) {
                                    PlayButton(some, playback.gathering, ways, colours) {
                                        play(list.feed?.items?.map { video -> video.kept(list.playlist?.channel) } ?: list.stored.orEmpty().filterNot(Kept::gone))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class Pill { Play, Search, Edit }

@Composable
private fun FromHere(list: OpenList, colours: Colours, top: Dp, end: Dp, endSearch: () -> Unit, whole: ((List<Kept>) -> Unit) -> Unit, play: (List<Kept>) -> Unit) {
    val mine = LocalMyLists.current
    LaunchedEffect(list) { mine.videos(list.id).collect { list.stored = it } }
    val own = mine.own.collectAsState().value ?: return
    val all = list.stored ?: return
    val shelf = Shelf.entries.find { it.name == list.id }
    val downloads = LocalDownloads.current.takeIf { list.id == DOWNLOADS }
    val rows = downloads?.rows?.collectAsState()?.value.orEmpty()
    val waits = downloads?.waits?.collectAsState()?.value?.let { stringResource(it) }
    val name = if (downloads != null) stringResource(R.string.downloads) else if (shelf != null) stringResource(shelf.label) else list.renamed ?: own.find { it.id == list.id }?.name.orEmpty()
    LoadTitles(list.state, remember(all) { all.filter { it.title.isEmpty() }.associate { it.video to it.video } })
    list.editing?.let { return Edited(list, it, colours, top, end) }
    val order by remember(list) { mine.order(list.id) }.collectAsState(null)
    val orders = if (shelf == null && downloads == null) ListOrder.entries else ListOrder.entries - ListOrder.Mine
    val there = remember(all) { all.filterNot { it.gone } }
    val shown = list.shownStored.orEmpty()
    val titles = LocalTitles.current
    val playback = LocalPlayback.current
    Entries(
        list,
        shown,
        { it.video },
        list.selection.active,
        colours,
        top,
        end,
        {
            Head(
                name,
                1,
                facts(there.size, there.length(Kept::length)) + listOfNotNull(there.size(rows).takeIf { it > 0 }?.let(::bytes).takeIf { downloads != null }),
                colours,
                {
                    // Its touch area is taller than the line.
                    if (shelf == null || shelf == Shelf.Saved) Menu(orders, order, { it.label }, buttonType, colours, Modifier.height(20.dp).wrapContentHeight(unbounded = true), atEnd = true) {
                        mine.edit(list.id) { copy(order = it) }
                        list.state.requestScrollToItem(0)
                    }
                },
                icons = if (shelf == null && downloads == null) 2 else 1,
            )
        },
        {
            Floated(list.state, name, 1, colours, top) {
                Row {
                    if (downloads == null && shelf != Shelf.Disliked) DownloadArrow(list, name, there, colours, whole)
                    if (shelf == null && downloads == null) Box(
                        Modifier.clickable(role = Role.Button) {
                            endSearch()
                            list.edit(name)
                        }.size(48.dp),
                        Alignment.Center,
                    ) { Icon(R.drawable.ic_pencil, stringResource(R.string.edit), colours.text) }
                }
            }
        },
        { if (shown.isEmpty()) if (all.isEmpty()) Empty(if (downloads != null) R.drawable.ic_download else shelf?.icon ?: R.drawable.ic_new, R.string.no_videos, colours, it) else Empty(R.drawable.ic_search, R.string.no_results, colours, it) },
    ) { video ->
        // In Saved the button takes a video out, so it stays there to be brought back.
        fun back() = mine.write { mark(list.id, listOf(video.video), false) }
        val swipes = swipesOf(video.video, shelf == Shelf.Saved) { video }
        val sides = if (video.gone && shelf == null) Swipes(swipes.right, listOf(SwipeAction(R.string.bring_back, { R.drawable.ic_undo }, run = ::back))) else if (downloads != null) Swipes(swipes.right, listOf(SwipeAction(R.string.delete, { R.drawable.ic_trash }) { mine.write { mark(list.id, listOf(video.video), true) } }))
        else swipes
        val result = titles.shown(video)
        val row = rows[video.video] ?: Download(video.video)
        SmallVideo(
            if (downloads == null) result else downloads.shown(result, row, waits),
            video.channel,
            list.selection,
            colours,
            sides,
            video.gone,
            { if (downloads != null && row.stage != Stage.Done && !video.gone) Progress(downloads, row, !list.selection.active) },
        ) {
            if (video.gone && shelf == null) back() else if (video.short) playback.open(result, Reel(video.video, shown.filterNot { it.gone }.map(Kept::result))) else play(shown.dropWhile { it !== video }.filter { it === video || !it.gone })
        }
    }
}

@Composable
private fun Edited(list: OpenList, editing: Editing, colours: Colours, top: Dp, end: Dp) {
    val mine = LocalMyLists.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun moved() {
        val videos = editing.videos.map { it.video }
        mine.write {
            arrange(list.id, videos)
            edit(list.id) { copy(order = ListOrder.Mine) }
        }
    }
    val carry = remember(editing) {
        Carry(
            list.state,
            scope,
            { key -> editing.videos.any { it.video == key } },
            { video, to -> editing.move(video as String, to as String) },
            { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) },
            ::moved,
        )
    }
    Entries(
        list,
        editing.videos,
        { it.video },
        false,
        colours,
        top,
        end,
        {
            val there = editing.videos.filterNot { it.gone }
            Head("", 1, facts(there.size, there.length(Kept::length)), colours)
        },
        { Floated(list.state, null, 1, colours, top, field = { NameField(editing.name, colours) }) { } },
        { if (editing.videos.isEmpty()) Empty(R.drawable.ic_new, R.string.no_videos, colours, it) },
    ) { video ->
        val step = { by: Int ->
            editing.next(video.video, by)?.let { to ->
                {
                    editing.move(video.video, to)
                    moved()
                }
            }
        }
        MovableVideo(video.video, LocalTitles.current.shown(video), video.gone, carry, colours, step, ahead = true) { gone ->
            editing.mark(video.video, gone)
            mine.write { mark(list.id, listOf(video.video), gone) }
        }
    }
}

@Composable
private fun FromYouTube(list: OpenList, playlist: KeptPlaylist, feed: Feed<SearchResult>, colours: Colours, top: Dp, end: Dp, whole: ((List<Kept>) -> Unit) -> Unit, play: (List<Kept>) -> Unit) {
    val mine = LocalMyLists.current
    val stored = mine.playlists.collectAsState().value?.find { it.id == list.id }
    val (count, seconds) = extent(playlist, feed, stored)
    LaunchedEffect(feed.rest, stored != null) { if (feed.rest == Feed.Rest.End && stored != null) mine.write { loaded(list.id, count, seconds) } }
    val light = light(feed.request)
    // Searching and selecting everything go through all of it, so they load the rest.
    LoadAhead(feed, list.state) { if (list.query.text.isBlank() && !list.selection.whole) feed.items.size else 0 }
    val shown = list.shownLoaded
    val playback = LocalPlayback.current
    val owner = list.owner
    val channel = owner?.name ?: playlist.channel
    val marks = @Composable {
        Row {
            DownloadArrow(list, playlist.title, remember(feed.items) { feed.items.map { it.kept(null) } }, colours, whole)
            Bookmark(list, colours)
        }
    }
    val visit: (() -> Unit)? = LocalOpenChannel.current?.let { open -> { owner?.let(open) } }
    Entries(
        list,
        shown,
        { it.id },
        list.selection.active,
        colours,
        top,
        end,
        {
            val by: (@Composable () -> Unit)? = channel?.let { name ->
                {
                    // Its touch area is taller than the line.
                    Row(
                        Modifier.height(24.dp).wrapContentHeight(unbounded = true)
                            .clickable(owner != null && visit != null, role = Role.Button) { visit?.invoke() }
                            .height(48.dp),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterVertically,
                    ) {
                        if (visit == null) Picture(name, owner?.picture, 24.dp, colours) else Spacer(Modifier.size(24.dp))
                        BasicText(name, style = metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
                    }
                }
            }
            Head(playlist.title, 2, listOfNotNull(count, duration(seconds)), colours, by = by, mark = marks.takeIf { visit == null }, icons = 2)
        },
        {
            if (visit != null) Floated(
                list.state, playlist.title, 2, colours, top,
                channel?.let {
                    {
                        Box(Modifier.clickable(owner != null, stringResource(R.string.channel), Role.Button, onClick = visit).semantics { contentDescription = it }.size(48.dp), Alignment.Center) { Picture(it, owner?.picture, 36.dp, colours) }
                    }
                },
            ) { marks() }
        },
        { Rest(feed, light, Missing.Videos.unless(feed.items.isNotEmpty()), colours, it, shown.isEmpty()) },
        light,
        feed.request != null,
    ) { video ->
        LocalTitles.current.Ask(video.id)
        val named = video.copy(channel = video.channel ?: playlist.channel)
        SmallVideo(named, playlist.channel.orEmpty(), list.selection, colours) {
            if (video.short) playback.open(named, Reel(video.id, shown, feed)) else play(shown.dropWhile { it !== video }.map { it.kept(playlist.channel) })
        }
    }
}

/** How many videos a playlist has and how long they take, as far as that is known. */
@Composable
private fun extent(playlist: KeptPlaylist, feed: Feed<SearchResult>, stored: KeptPlaylist?): Pair<String?, Long?> {
    val whole = feed.rest == Feed.Rest.End
    val known = stored ?: playlist
    val counted = pluralStringResource(R.plurals.count, feed.items.size, feed.items.size)
    val count = if (whole && known.count?.filter(Char::isDigit) != "${feed.items.size}") counted else known.count
    return count to if (whole) remember(feed.items) { feed.items.sumOf { secondsOf(it.length) } } else known.seconds
}

/** Downloads all of the list. While all [videos] are, a tap takes them out again. */
@Composable
private fun DownloadArrow(list: OpenList, name: String, videos: List<Kept>, colours: Colours, whole: ((List<Kept>) -> Unit) -> Unit) {
    val downloads = LocalDownloads.current
    val message = LocalMessage.current
    val deleted = stringResource(R.string.deleted)
    val usual = LocalSettings.current[downloadQuality].quality
    val wanted = downloads.wanted.collectAsState().value
    val loaded = remember { downloads.whole }.collectAsState(emptyList()).value.find { it.id == list.id }?.takeIf { remember(wanted, videos) { wanted.has(videos) } }
    Box(
        Modifier.toggleable(loaded != null, list.feed == null || videos.isNotEmpty(), Role.Checkbox) {
            if (loaded == null) whole { downloads.asked = Asked(it, LoadedList(list.id, usual, title = list.playlist?.title, thumbnail = it.firstOrNull()?.thumbnail.takeIf { list.playlist != null }), name) }
            else {
                downloads.unload(loaded)
                message.value = Message(deleted, undo = { whole { downloads.load(loaded, it) } })
            }
        }.size(48.dp),
        Alignment.Center,
    ) { Icon(if (loaded != null) R.drawable.ic_check else R.drawable.ic_download, stringResource(R.string.download), colours.text) }
}

/** Keeps a list from YouTube. */
@Composable
fun Bookmark(list: OpenList, colours: Colours) {
    val playlist = list.playlist ?: return
    val mine = LocalMyLists.current
    val haptics = LocalHapticFeedback.current
    val stored = mine.playlists.collectAsState().value?.find { it.id == list.id }
    val kept = list.kept ?: (stored != null && !stored.gone)
    val (count, seconds) = extent(playlist, list.feed ?: return, stored)
    Box(
        Modifier.toggleable(kept, role = Role.Checkbox) { on ->
            haptics.performHapticFeedback(if (on) HapticFeedbackType.Confirm else HapticFeedbackType.ContextClick)
            list.kept = on
            mine.write { put((stored ?: playlist.copy(since = System.currentTimeMillis())).copy(count = count, seconds = seconds, gone = !on)) }
        }.size(48.dp),
        Alignment.Center,
    ) { Icon(if (kept) R.drawable.ic_saved else R.drawable.ic_save, stringResource(R.string.keep), colours.text) }
}

/** What stands instead of videos or after them is [rest]. [floated] is the part of the [head] that never scrolls away. */
@Composable
private fun <T> Entries(
    list: OpenList,
    shown: List<T>,
    id: (T) -> String,
    selecting: Boolean,
    colours: Colours,
    top: Dp,
    end: Dp,
    head: @Composable () -> Unit,
    floated: @Composable () -> Unit,
    rest: @Composable (Modifier) -> Unit,
    light: Light = light(null),
    waits: Boolean = false,
    row: @Composable LazyGridItemScope.(T) -> Unit,
) {
    if (shown.isEmpty() && !waits) {
        // Scrolls without rows too, to unfold the banner of a channel.
        Column(Modifier.fillMaxSize().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).padding(16.dp, top, 16.dp, end)) {
            head()
            rest(Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Rows(list.state, end, between = SMALL_GAP, top = top) {
            wide("heading") {
                val covered by animateFloatAsState(if (selecting) 1f else 0f, spring(stiffness = 700f))
                Box(
                    // Only as high as what covers it.
                    Modifier.layout { measurable, constraints ->
                        val placed = measurable.measure(constraints)
                        layout(placed.width, lerp(placed.height, 40.dp.roundToPx(), covered)) { placed.place(0, 0) }
                    },
                ) {
                    head()
                    if (selecting) Spacer(Modifier.matchParentSize().pointerInput(Unit) {}.ground { colours.background })
                }
            }
            entries(light, waits, list.state, shown, id, "video", { index, row -> SmallShape(light, index, row, colours, channel = true) }) { row(it) }
            if (!waits) wide("rest") { rest(Modifier.fillMaxWidth()) }
        }
        if (waits) rest(Modifier.padding(bottom = end).underHead(list.state, top))
    }
    if (!selecting) floated()
}

/** Only says what the list is, who made it and in which [order]. [mark] is an icon for the list itself. Without one, name and icon are [Floated] and only their place is held here. */
@Composable
private fun Head(name: String, lines: Int, facts: List<String>, colours: Colours, order: @Composable () -> Unit = {}, by: (@Composable () -> Unit)? = null, mark: (@Composable () -> Unit)? = null, icons: Int = 1) = Column(Modifier.padding(bottom = 4.dp)) {
    Row(if (mark == null) Modifier.heightIn(min = 48.dp).graphicsLayer { alpha = 0f }.clearAndSetSemantics {} else Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Name(name, lines, colours, Modifier.weight(1f, fill = false))
        mark?.invoke() ?: Spacer(Modifier.width(48.dp * icons))
    }
    Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            by?.let { Box(Modifier.weight(1f, fill = false)) { it() } }
            Facts(facts, colours, facts.lastIndex)
        }
        order()
    }
}

@Composable
private fun Name(name: String, lines: Int, colours: Colours, modifier: Modifier = Modifier, cut: (Boolean) -> Unit = {}) =
    BasicText(name, modifier, nameType.copy(colours.text), onTextLayout = { cut(it.lineCount > 1 || it.hasVisualOverflow) }, overflow = TextOverflow.Ellipsis, maxLines = lines)

/** The name and the icon of a list stay in their place while it scrolls, and become a bar. The [picture] comes up from the line below. Without a [name] it is being typed in the [field]. */
@Composable
fun Floated(list: LazyGridState, name: String?, lines: Int, colours: Colours, top: Dp, picture: (@Composable () -> Unit)? = null, atEnd: Boolean = false, field: @Composable () -> Unit = {}, mark: @Composable () -> Unit) {
    val scrolled by remember(list) { derivedStateOf { list.scrolled } }
    val floating by animateFloatAsState(if (scrolled) 1f else 0f, spring(stiffness = 250f))
    val scope = rememberCoroutineScope()
    val toStart = stringResource(R.string.to_start)
    var cut by remember(name) { mutableStateOf(false) }
    Layout(
        listOf<@Composable () -> Unit>(
            { Backdrop(colours, if (scrolled) Modifier.clickable(role = Role.Button) { scope.launch { list.animateScrollToItem(0) } }.semantics { contentDescription = toStart } else Modifier) { floating } },
            {
                if (name != null) Name(name, lines, colours) { cut = it } else field()
            },
            { if (cut && name != null) Box(Modifier.clearAndSetSemantics {}) { Name(name, 1, colours) } },
            mark,
            { picture?.invoke() },
        ),
        Modifier.padding(16.dp, top, 16.dp, 0.dp).scrollable(list, Orientation.Vertical, reverseDirection = true),
    ) { (backdrop, full, short, mark, picture), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val bar = 48.dp.roundToPx()
        val start = if (picture.isEmpty()) 16.dp.toPx() else 52.dp.toPx()
        val ground = backdrop.first().measure(Constraints.fixed(width, bar))
        val icon = mark.firstOrNull()?.measure(loose)
        val room = width - (icon?.width ?: 0)
        val whole = full.first().measure(loose.copy(maxWidth = room))
        val line = short.firstOrNull()?.measure(loose.copy(maxWidth = ((room - start) / IN_BAR).roundToInt()))
        val channel = picture.firstOrNull()?.measure(loose)
        val height = maxOf(bar, whole.height)
        layout(width, height) {
            ground.place(0, 0)
            fun name(placed: Placeable, strength: () -> Float) = placed.placeWithLayer(0, (height - placed.height) / 2) {
                transformOrigin = TransformOrigin(0f, 0.5f)
                scaleX = lerp(1f, IN_BAR, floating)
                scaleY = scaleX
                translationX = start * floating
                translationY = (bar - height) / 2f * floating
                alpha = strength()
            }
            name(whole) { if (line == null) 1f else 1 - floating }
            line?.let { name(it) { floating } }
            icon?.placeWithLayer(whole.width, (height - bar) / 2) {
                translationX = if (atEnd) room - whole.width + 12.dp.toPx() * (1 - floating) else (room - whole.width) * floating
                translationY = (bar - height) / 2f * floating
            }
            channel?.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = lerp(24 / 36f, 1f, floating)
                scaleY = scaleX
                translationX = lerp(-4f, -2f, floating).dp.toPx()
                translationY = (height - 4.dp.toPx()) * (1 - floating)
            }
        }
    }
}

/** How large the name of a list is in the bar, as the other bars there have it. */
private const val IN_BAR = 0.655f

@Composable
private fun facts(count: Int, seconds: Long) = listOfNotNull(pluralStringResource(R.plurals.count, count, count), duration(seconds))

/** All in 1 line. The one at [long] gives way. */
@Composable
fun Facts(facts: List<String>, colours: Colours, long: Int) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    facts.forEachIndexed { index, fact ->
        BasicText(fact, if (index == long) Modifier.weight(1f, fill = false) else Modifier, metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}
