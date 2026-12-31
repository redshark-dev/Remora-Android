package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Owner
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.launch

private val shelves = listOf(R.drawable.ic_new to R.string.new_videos, R.drawable.ic_folder to R.string.lists, R.drawable.ic_history to R.string.history)

@Composable
fun LibraryScreen(first: Int, news: News, history: OpenHistory, colours: Colours, leave: () -> Unit, open: (SearchResult) -> Unit) {
    val mine = LocalMyLists.current
    val pager = rememberPagerState(first) { shelves.size }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun close() {
        news.list.requestScrollToItem(0)
        history.close()
        leave()
    }
    val channels by news.channels.collectAsState(null)
    val new = remember { NewList { mine.create(it) } }
    val sheet = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it) })) { Sheet(scope) }
    val page = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it && news.channel != null, whole = true) })) { Sheet(scope, whole = true) }
    val peek = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it && news.channel != null) })) { Sheet(scope) }
    val list = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it && news.openList != null) })) { Sheet(scope) }
    val lists = rememberLazyGridState()
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val newest = remember { mutableStateOf<List<SearchResult>?>(null) }
    val videos = remember { selection { newest.value.orEmpty().map { it.kept(null) } } }
    val own = mine.own.collectAsState()
    val playlists = mine.playlists.collectAsState()
    val contents = mine.contents.collectAsState()
    val whole = remember {
        Selection(VideoList::id, { (it as? KeptPlaylist)?.seconds ?: contents.value?.get(it.id)?.seconds ?: 0 }) {
            (own.value.orEmpty() + playlists.value.orEmpty()).filterNot(VideoList::gone)
        }
    }
    val selection = listOf(videos, whole, history.selection)[pager.currentPage]
    val selecting = selection.active
    BackHandler(onBack = ::close)
    BackHandler(sheet.open, sheet::close)
    BackHandler(new.naming, new::cancel)
    BackHandler(history.searching, history::endSearch)
    BackHandler(selecting, selection::end)
    val openChannel = { owner: Owner ->
        focus.clearFocus()
        news.open(owner)
        (if (list.open) peek else page).show()
    }
    Screen(
        colours,
        if (selecting || history.searching) R.drawable.ic_close else if (new.naming) R.drawable.ic_check else if (sheet.open) R.drawable.ic_down else R.drawable.ic_back,
        if (new.naming) R.string.create else if (selecting || history.searching || sheet.open) R.string.close else R.string.back,
        { if (selecting) selection.end() else if (history.searching) history.endSearch() else if (new.naming) new.done() else if (sheet.open) sheet.close() else close() },
        {
            val remove = SwipeAction(R.string.remove, { R.drawable.ic_trash }) {
                history.remove(history.selection.chosen)
                history.selection.end()
            }
            val actions = when (selection) {
                videos -> videos.actions { it }
                whole -> whole.listActions()
                else -> history.selection.actions { it.kept() } + remove
            }
            Selecting(selection, actions, colours) {
                Crossfade(history.searching, animationSpec = tween(150)) { searching ->
                    if (searching) SearchField(history.query, colours, {}, start = history.query.text.isEmpty()) { focus.clearFocus() }
                    else Naming(new, colours) {
                        Tabs(pager, shelves, colours) { index ->
                            val covered = sheet.open && index == pager.targetPage
                            sheet.close()
                            if (!covered) scope.launch { pager.choose(index, listOf(news.list, lists, history.list)[index]) }
                        }
                    }
                }
            }
        },
        Modifier.under(page).below(list),
        { history.searching = true }.takeIf { pager.currentPage == 2 && !history.searching && !selecting },
    ) { edges ->
        CompositionLocalProvider(LocalOpenChannel provides openChannel) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !selecting && !new.naming && !history.searching) { shelf ->
                if (shelf == 0) NewVideos(news, newest, channels ?: return@HorizontalPager, videos, colours, edges, sheet::show, open)
                else if (shelf == 2) HistoryPage(history, colours, edges) {
                    focus.clearFocus()
                    open(it)
                }
                else LibraryLists(lists, whole, colours, edges, new::start, {
                    focus.clearFocus()
                    news.open(it)
                    list.show()
                }) {
                    focus.clearFocus()
                    news.open(it)
                    list.show()
                }
            }
        }
        channels?.let { if (sheet.visible) ChannelSheet(news, it, sheet, colours, edges) { channel ->
                news.open(channel)
                page.show()
            }
        }
    }
    news.openList?.let {
        LaunchedEffect(list.visible) {
            if (list.visible) return@LaunchedEffect
            it.endEditing(mine)
            if (it.id != DOWNLOADS) mine.write { forgetGone(it.id) }
            news.closeList()
        }
        BackHandler(list.open, list::close)
        val top = safe.calculateTopPadding() + 8.dp
        InnerPage(list, colours, top) {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { 
                CompositionLocalProvider(LocalOpenChannel provides openChannel) { ListPage(it, list, colours, top, safe.calculateBottomPadding()) }
            }
        }
    }
    // Above a list it opens at half its height.
    val shown = if (peek.visible) peek else page
    ChannelOver(news, channels, shown, if (shown === peek) 0.6f else 1f, colours, open)
}

/** The page of the open channel, over [share] of the screen. */
@Composable
fun ChannelOver(news: News, channels: Channels?, sheet: Sheet, share: Float, colours: Colours, open: (SearchResult) -> Unit) {
    val channel = news.channel ?: return
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    LaunchedEffect(sheet.visible) { if (!sheet.visible) news.closeChannel() }
    BackHandler(sheet.open, sheet::close)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight * share
        val beside = maxWidth > maxHeight
        val comments = maxHeight * minOf(share, 0.7f)
        Scrim(sheet)
        val stored = remember(channels, channel) { channels?.all?.find { it.channel == channel.id } }
        ChannelPage(
            channel,
            if (channels == null) null else news.subscribed(channel.id, stored),
            { news.subscribe(channel.id, channel.name, it) },
            sheet,
            colours,
            safe.calculateBottomPadding(),
            Modifier.align(Alignment.BottomCenter).height(height),
            maxHeight - height,
            status = safe.calculateTopPadding(),
            open = open,
        )
        PostCommentSheet(
            channel,
            sheet,
            beside,
            colours,
            { id, name -> news.open(Owner(id, name, null)) },
            safe.calculateBottomPadding(),
            if (beside) Modifier.align(Alignment.CenterEnd).padding(top = safe.calculateTopPadding()).fillMaxHeight().width(360.dp)
            else Modifier.align(Alignment.BottomCenter).height(comments),
            maxHeight - comments,
            safe.calculateTopPadding(),
        )
    }
}

@Composable
fun Empty(@DrawableRes icon: Int, @StringRes text: Int, colours: Colours, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, colours.secondary)
        BasicText(stringResource(text), style = bodyType.copy(colours.secondary))
    }
