package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.launch

private val shelves = listOf(R.drawable.ic_new to R.string.new_videos, R.drawable.ic_folder to R.string.lists)

@Composable
fun LibraryScreen(first: Int, news: News, colours: Colours, leave: () -> Unit, open: (SearchResult) -> Unit) {
    val mine = LocalMyLists.current
    val pager = rememberPagerState(first) { shelves.size }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun close() {
        news.list.requestScrollToItem(0)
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
    val selection = if (pager.currentPage == 0) videos else whole
    val selecting = selection.active
    BackHandler(onBack = ::close)
    BackHandler(sheet.open, sheet::close)
    BackHandler(new.naming, new::cancel)
    BackHandler(selecting, selection::end)
    Screen(
        colours,
        if (selecting) R.drawable.ic_close else if (new.naming) R.drawable.ic_check else if (sheet.open) R.drawable.ic_down else R.drawable.ic_back,
        if (new.naming) R.string.create else if (selecting || sheet.open) R.string.close else R.string.back,
        { if (selecting) selection.end() else if (new.naming) new.done() else if (sheet.open) sheet.close() else close() },
        {
            Selecting(selection, if (selection === videos) videos.actions() else whole.listActions(), colours) {
                Naming(new, colours) {
                    Tabs(pager, shelves, colours) { index ->
                        val covered = sheet.open && index == pager.targetPage
                        sheet.close()
                        if (!covered) scope.launch { pager.choose(index, if (index == 0) news.list else lists) }
                    }
                }
            }
        },
        Modifier.under(page).below(list),
    ) { edges ->
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !selecting && !new.naming) { shelf ->
            if (shelf == 0) NewVideos(news, newest, channels ?: return@HorizontalPager, videos, colours, edges, sheet::show, open)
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
            mine.write { forgetGone(it.id) }
            news.closeList()
        }
        BackHandler(list.open, list::close)
        val top = safe.calculateTopPadding() + 8.dp
        InnerPage(list, colours, top) {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { 
                ListPage(it, list, colours, top, safe.calculateBottomPadding()) { owner ->
                    focus.clearFocus()
                    news.open(owner)
                    peek.show()
                }
            }
        }
    }
    val channel = news.channel ?: return
    // Above a list it opens at half its height.
    val shown = if (peek.visible) peek else page
    LaunchedEffect(shown.visible) { if (!shown.visible) news.closeChannel() }
    BackHandler(shown.open, shown::close)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = if (shown === peek) maxHeight * 0.6f else maxHeight
        Scrim(shown)
        val stored = remember(channels, channel) { channels?.all?.find { it.channel == channel.id } }
        ChannelPage(
            channel,
            news.subscribed(channel.id, stored),
            { news.subscribe(channel.id, channel.name, it) },
            shown,
            colours,
            safe.calculateBottomPadding(),
            Modifier.align(Alignment.BottomCenter).height(height),
            maxHeight - height,
            status = safe.calculateTopPadding(),
            open = open,
        )
    }
}

@Composable
fun Empty(@DrawableRes icon: Int, @StringRes text: Int, colours: Colours, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, colours.secondary)
        BasicText(stringResource(text), style = bodyType.copy(colours.secondary))
    }
