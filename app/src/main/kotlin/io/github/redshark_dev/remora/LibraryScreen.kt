package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val shelves = listOf(
    Triple(null, R.drawable.ic_new, R.string.new_videos),
    Triple(Shelf.Saved, R.drawable.ic_save, R.string.saved),
    Triple(Shelf.Liked, R.drawable.ic_like, R.string.liked),
    Triple(Shelf.Disliked, R.drawable.ic_dislike, R.string.disliked),
)

@Composable
fun LibraryScreen(library: Library, news: News, colours: Colours, leave: () -> Unit, open: (String) -> Unit) {
    val pager = rememberPagerState { shelves.size }
    val kept by remember { library.videos().map { it.groupBy(Kept::shelf) } }.collectAsState(null)
    val scope = rememberCoroutineScope()
    fun close() {
        news.list.requestScrollToItem(0)
        leave()
    }
    val channels by news.channels.collectAsState(null)
    val sheet = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it) })) { Sheet(scope) }
    val page = rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it && news.channel != null) })) { Sheet(scope) }
    val lists = shelves.map { (shelf) -> if (shelf == null) news.list else rememberLazyGridState() }
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val top = safe.calculateTopPadding() + 8.dp
    BackHandler(onBack = ::close)
    BackHandler(sheet.open, sheet::close)
    Screen(
        colours,
        R.drawable.ic_close,
        R.string.close,
        { if (sheet.open) sheet.close() else close() },
        {
            Row(
                Modifier.fillMaxSize().padding(4.dp).selectableGroup().drawBehind {
                    val chosen = Size(size.width / shelves.size, size.height)
                    val at = pager.currentPage + pager.currentPageOffsetFraction
                    drawRoundRect(colours.chosen, Offset(at * chosen.width, 0f), chosen, CornerRadius(chosen.height / 2))
                },
            ) {
                shelves.forEachIndexed { index, (_, icon, name) ->
                    Box(
                        Modifier.weight(1f).fillMaxHeight().selectable(index == pager.targetPage, role = Role.Tab) {
                            val again = index == pager.targetPage && !sheet.open
                            sheet.close()
                            scope.launch {
                                if (again) lists[index].animateScrollToItem(0)
                                else pager.animateScrollToPage(index, animationSpec = spring(stiffness = 500f))
                            }
                        },
                        Alignment.Center,
                    ) { Icon(icon, stringResource(name), colours.text) }
                }
            }
        },
        Modifier.under(page, top),
    ) { edges ->
        val all = kept ?: return@Screen
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val (shelf, icon) = shelves[page]
            if (shelf == null) {
                NewVideos(news, channels ?: return@HorizontalPager, colours, edges, sheet::show, open)
                return@HorizontalPager
            }
            val videos = all[shelf]
            if (videos == null) Empty(icon, R.string.no_videos, colours)
            else Videos(lists[page], colours, edges) {
                items(videos, { it.video }, contentType = { "video" }) {
                    Result(SearchResult(it.video, it.title, it.channel, null, clock(it.seconds * 1_000), it.thumbnail), colours, open)
                }
            }
        }
        channels?.let { if (sheet.visible) ChannelSheet(news, it, sheet, colours, edges) { channel ->
                news.open(channel)
                page.show()
            }
        }
    }
    val channel = news.channel ?: return
    LaunchedEffect(page.visible) { if (!page.visible) news.closeChannel() }
    BackHandler(page.open, page::close)
    Box(Modifier.fillMaxSize()) {
        Scrim(page, top)
        val stored = remember(channels, channel) { channels?.all?.find { it.channel == channel.id } }
        ChannelPage(
            channel,
            news.subscribed(channel.id, stored),
            { news.subscribe(channel.id, channel.name, it) },
            page,
            colours,
            safe.calculateBottomPadding(),
            Modifier.align(Alignment.BottomCenter).padding(top = top).fillMaxHeight(),
            open = open,
        )
    }
}

@Composable
fun Empty(@DrawableRes icon: Int, @StringRes text: Int, colours: Colours) =
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, colours.secondary)
        BasicText(stringResource(text), style = bodyType.copy(colours.secondary))
    }
