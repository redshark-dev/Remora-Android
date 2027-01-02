package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import io.github.redshark_dev.remora.youtube.Order
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.Sort
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun ChannelPage(
    channel: OpenChannel,
    subscribed: Boolean?,
    subscribe: (Boolean) -> Unit,
    sheet: Sheet,
    colours: Colours,
    bottom: Dp,
    modifier: Modifier,
    above: Dp = 0.dp,
    status: Dp,
    open: (SearchResult, Reel?) -> Unit,
) {
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    val scope = rememberCoroutineScope()
    val details = innerPage(channel, Inner.Info)
    val list = innerPage(channel, Inner.List)
    val text = rememberScrollState()
    val fold = remember(channel) { Fold(channel, sheet, list, details, text) }
    val scrolled by remember(channel) {
        derivedStateOf { (sheet.beside || sheet.full == 1f) && fold.front.canScrollBackward || !(list.open || details.open) && fold.line > 0 && fold.lineShown < fold.line }
    }
    val past = with(LocalDensity.current) { 56.dp.roundToPx() }
    val listed by remember(channel) {
        derivedStateOf {
            val open = channel.openList
            open != null && list.open && !details.open && !open.selection.active && (sheet.beside || sheet.full == 1f) && open.state.run { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > past }
        }
    }
    LaunchedEffect(channel) { snapshotFlow { channel.query.text.toString() }.drop(1).collect { channel.typed() } }
    SheetFrame(sheet, channel.name, modifier, colours, above = above, status = status) {
        fun endSearch() {
            focus.clearFocus()
            channel.endSearch()
        }
        BackHandler(sheet.open && (channel.searching || channel.query.text.isNotEmpty()), ::endSearch)
        BackHandler(sheet.open && list.open, list::close)
        BackHandler(sheet.open && details.open, details::close)
        fun play(video: SearchResult, reel: Reel? = null) {
            focus.clearFocus()
            open(video, reel)
        }
        fun show(playlist: KeptPlaylist) {
            channel.open(playlist)
            list.show()
        }
        val selection = remember(channel) {
            selection {
                when (val category = channel.category(channel.pager.currentPage)) {
                    Category.Posts -> channel.foundPosts.mapNotNull { it.video }
                    Category.Lists -> emptyList()
                    else -> channel.shown(category).map { it.copy(channelId = channel.id) }
                }.map { it.kept(channel.name) }
            }
        }
        val lists = remember(channel) {
            Selection(KeptPlaylist::id, { 0 }) {
                if (channel.category(channel.pager.currentPage) != Category.Lists) emptyList()
                else (if (channel.searched(Category.Lists)) channel.foundLists else channel.shownSections.flatMap { it.lists.items }.distinctBy { it.id }).map(channel::kept)
            }
        }
        val light = light(channel.feed(Category.Videos).request)
        val chosen = if (lists.active) lists else selection
        val selecting = chosen.active && !list.open
        BackHandler(sheet.open && selecting, chosen::end)
        Box(Modifier.fillMaxSize()) {
            fun inner() = listOf(details, list).find { it.open }
            // The list stays built, or the way back to it would stutter.
            // A swipe too many would count as a tap on a video, so it is taken here and at most leads back.
            Column(
                Modifier.onSizeChanged { details.extent = it.width }.slides { inner() }.nestedScroll(fold),
            ) {
                val pull = Modifier.slides { inner() ?: details.takeIf { channel.hasInfo } }.scrollable(fold.front, Orientation.Vertical, sheet.risen, reverseDirection = true)
                Banner(channel, light, sheet, fold, colours, pull)
                Box(Modifier.clipToBounds()) {
                    Box(Modifier.shade(colours, 8.dp).below(details, list)) {
                        HorizontalPager(channel.pager, Modifier.fillMaxSize().offset { IntOffset(0, fold.lineShown.roundToInt()) }, userScrollEnabled = !selecting) { page ->
                            val end = edge + underBar()
                            when (val category = channel.category(page)) {
                                Category.Videos, Category.Shorts -> Videos(channel, category, if (category == Category.Videos) light else light(channel.feed(category).request), selection, colours, end, ::play)
                                Category.Lists -> Lists(channel, lists, colours, end, ::show)
                                Category.Posts -> Posts(channel, selection, colours, end, ::play)
                            }
                        }
                        Line(channel, light, fold, colours, pull, details::show)
                        val categories = channel.categories
                        val field = channel.searching || categories?.size == 1
                        val pill = @Composable {
                            Crossfade(field, animationSpec = tween(150)) { field ->
                                if (field) {
                                    SearchField(channel.query, colours, {}, start = channel.searching && channel.query.text.isEmpty()) {
                                        focus.clearFocus()
                                        channel.search()
                                    }
                                } else Part(categories != null) {
                                    Tabs(channel.pager, categories.orEmpty().map { it.tab }, colours) {
                                        val choose = suspend { channel.pager.choose(it, channel.list(channel.category(it))) }
                                        if (it == channel.pager.targetPage) {
                                            scope.launch { fold.open() }
                                            scope.launch { choose() }
                                        } else scope.launch { fold.turn(it, choose) }
                                    }
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(channel.waiting || !categories.isNullOrEmpty(), Modifier.align(Alignment.BottomCenter), fadeIn(tween(150)), fadeOut(tween(150))) {
                            Box {
                                Bar(
                                    colours,
                                    R.drawable.ic_close,
                                    R.string.close,
                                    if (selecting) chosen::end else ::endSearch.takeIf { channel.searching },
                                    Modifier.padding(bottom = edge),
                                    channel::startSearch.takeUnless { field || selecting },
                                ) {
                                    val stored = LocalMyLists.current.playlists.collectAsState().value.orEmpty()
                                    val actions = if (chosen === selection) selection.actions { it }
                                    else LocalPlayback.current.queueing(*lists.chosen.toTypedArray()) + lists.chosen.sharing() + LocalMyLists.current.keep(lists.chosen, stored)
                                    Selecting(chosen, actions, colours, pill)
                                }
                            }
                        }
                    }
                    channel.openList?.let { InnerPage(list, colours) { ListPage(it, list, colours, UNDER_ROW, bottom) } }
                    InnerPage(details, colours) { Info(channel, text, colours, bottom + 16.dp) }
                    // It floats only on the full page, and before that it scrolls away.
                    val passes = Modifier.graphicsLayer { translationY = if (sheet.beside) 0f else (sheet.full - 1) * fold.passed }
                    Head(channel, light, subscribed, subscribe, scrolled, listed, colours, passes.then(pull), details, list) {
                        scope.launch { fold.open() }
                        scope.launch { channel.openList?.state?.animateScrollToItem(0) }
                    }
                }
            }
        }
    }
}

/** Its state outlives the page, so it is still there after a video opened from it. */
@Composable
private fun innerPage(channel: OpenChannel, inner: Inner): Sheet {
    val scope = rememberCoroutineScope()
    val page = remember(channel) { Sheet(scope, channel.shows(inner)) }
    val focus = LocalFocusManager.current
    LaunchedEffect(page.visible) {
        channel.show(inner, page.visible)
        if (page.visible) focus.clearFocus()
    }
    return page
}

/** Slides in from the right and leaves by a swipe back. */
@Composable
fun InnerPage(page: Sheet, colours: Colours, shade: Dp = 8.dp, content: @Composable () -> Unit) {
    if (!page.visible) return
    // In a layer of its own, or the list would be drawn again for every frame.
    Spacer(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = 0.6f * (1 - page.hidden)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.ground { colours.background },
    )
    Box(
        Modifier
            .onSizeChanged { page.extent = it.width }
            .graphicsLayer { translationX = page.hidden * size.width }
            .shade(colours, shade)
            .ground { colours.background }
            .slides { page },
    ) { content() }
}

/** Gives way to the left while one of [pages] slides over it. Once covered it takes no touch and is not read out. */
fun Modifier.below(vararg pages: Sheet) = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    layout(content.width, content.height) {
        val hidden = pages.minOf { it.hidden }
        if (hidden > 0) content.placeWithLayer(0, 0) { translationX = (pages.minOf { it.hidden } - 1) * size.width / 4 }
    }
}

/** Grows with the sheet, only the full page shows all of it. Its place is held until it is known whether there is one. */
@Composable
private fun Banner(channel: OpenChannel, light: Light, sheet: Sheet, fold: Fold, colours: Colours, modifier: Modifier) {
    val there = animateFloatAsState(if (channel.banner == null && !channel.waiting) 0f else 1f, spring(stiffness = 400f))
    RoundedImage(
        channel.banner,
        12.dp,
        { Color.Transparent },
        modifier.clipToBounds().layout { measurable, constraints ->
            val placed = measurable.measure(constraints)
            fold.banner = placed.height * there.value
            val height = (fold.banner * sheet.full - fold.folded).roundToInt().coerceAtLeast(0)
            layout(placed.width, height) { placed.placeWithLayer(0, height - placed.height) { alpha = height.toFloat() / placed.height } }
        }.padding(16.dp, 8.dp, 16.dp, 0.dp).fillMaxWidth().aspectRatio(6f).shape(light, colours, 12.dp),
    )
}

/** Belongs to every page of the channel, so what it shows runs behind it. Once the name of an open [list] has, it stands here ([listed]). */
@Composable
private fun Head(channel: OpenChannel, light: Light, subscribed: Boolean?, subscribe: (Boolean) -> Unit, scrolled: Boolean, listed: Boolean, colours: Colours, modifier: Modifier, details: Sheet, list: Sheet, start: () -> Unit) =
    Floating(scrolled, colours, modifier) { floating ->
        val (label, enabled) = if (listed) R.string.to_start to true else (if (details.open) R.string.close else R.string.description) to channel.hasInfo
        Row(
            Modifier
                .weight(1f)
                .clickable(enabled, stringResource(label), Role.Button) { if (listed) start() else if (details.open) details.close() else details.show() }
                .shrinks(floating) { 4.dp * it },
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Picture(channel.name, channel.picture, 52.dp, colours, if (listed) Modifier.clickable(onClickLabel = stringResource(R.string.lists), role = Role.Button, onClick = list::close).semantics { contentDescription = channel.name } else Modifier)
            Crossfade(listed, animationSpec = tween(150)) { listed ->
                if (listed) Box(Modifier.height(52.dp), Alignment.CenterStart) { BasicText(channel.openList?.playlist?.title.orEmpty(), style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1) }
                else Column(Modifier.height(52.dp), Arrangement.Center) {
                    BasicText(channel.name, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
                    Part(channel.subscribers != null, channel.waiting, { Bar(light, metaType, colours, Modifier.width(110.dp)) }) {
                        BasicText(channel.subscribers.orEmpty(), style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
                    }
                }
            }
        }
        AnimatedContent(listed, transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) using null }, contentAlignment = Alignment.CenterEnd) { listed ->
            if (listed) channel.openList?.let { Bookmark(it, colours) }
            else if (subscribed != null) {
                val label = stringResource(if (subscribed) R.string.unsubscribe_from else R.string.subscribe_to, channel.name)
                val pill = { lerp(colours.fill, colours.chosen, floating()) }
                Row(Modifier.graphicsLayer { translationX = -6.dp.toPx() * floating() }.padding(start = 8.dp)) {
                    NewestArrow(channel, colours, pill)
                    AnimatedVisibility(subscribed) {
                        val rings = channel.id in LocalBells.current.ringing.orEmpty()
                        val ring = rememberRing()
                        BellButton(rings, stringResource(R.string.tell_new_videos_of, channel.name), colours, pill, Modifier.padding(end = 8.dp)) { ring(channel.id, !rings) }
                    }
                    SubscribeButton(subscribed, label, colours, pill) { subscribe(!subscribed) }
                }
            }
        }
    }

/** Downloads the newest videos. While the channel has downloads or waits for some, a tap takes them out again. */
@Composable
private fun RowScope.NewestArrow(channel: OpenChannel, colours: Colours, pill: () -> Color) {
    val downloads = LocalDownloads.current
    val message = LocalMessage.current
    val settings = LocalSettings.current
    val deleted = stringResource(R.string.deleted)
    val wanted = downloads.wanted.collectAsState().value.orEmpty()
    val loaded = remember { downloads.whole }.collectAsState(emptyList()).value.find { it.id == channel.id }?.takeIf { list -> list.follows || wanted.any { it.channelId == channel.id } }
    val newest = channel.latest.newest(settings[ofEachChannel].count)
    AnimatedVisibility(loaded != null || newest.isNotEmpty() || channel.waiting) {
        Box(
            Modifier.padding(end = 8.dp).toggleable(loaded != null, loaded != null || newest.isNotEmpty(), Role.Checkbox) {
                if (loaded == null) downloads.asked = Asked(newest.map { it.copy(channelId = channel.id).kept(channel.name) }, LoadedList(channel.id, settings[downloadQuality].quality, title = channel.name, thumbnail = channel.picture), channel.name)
                else {
                    downloads.unload(loaded)
                    message.value = Message(deleted, undo = { downloads.load(loaded, wanted.filter { it.channelId == channel.id }) })
                }
            }.pill(pill).width(36.dp).height(48.dp),
            Alignment.Center,
        ) { Icon(if (loaded != null) R.drawable.ic_downloaded else R.drawable.ic_download, stringResource(R.string.download), colours.text) }
    }
}

/** The start of the text of the channel. Folds away behind the head. */
@Composable
private fun Line(channel: OpenChannel, light: Light, fold: Fold, colours: Colours, modifier: Modifier, details: () -> Unit) = Box(
    Modifier.layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        fold.line = placed.height.toFloat()
        layout(placed.width, placed.height) {
            val shown = fold.lineShown
            if (shown > 0) placed.placeWithLayer(0, (UNDER_ROW - 8.dp).roundToPx() - placed.height + shown.roundToInt()) { alpha = shown / placed.height }
        }
    }.then(modifier),
) {
    val line = channel.line
    if (line != null || channel.categories == null) Box(
        Modifier.clickable(line != null, role = Role.Button, onClick = details).fillMaxWidth().height(40.dp).padding(horizontal = 16.dp),
        Alignment.CenterStart,
    ) {
        Part(line != null, channel.waiting, { Bar(light, metaType, colours, Modifier.width(260.dp)) }, Alignment.CenterStart) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(line.orEmpty(), Modifier.weight(1f), metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
                Icon(R.drawable.ic_forward, null, colours.secondary)
            }
        }
    }
}

@Composable
private fun Videos(channel: OpenChannel, category: Category, light: Light, selection: Selection<Kept>, colours: Colours, end: Dp, open: (SearchResult, Reel?) -> Unit) {
    val shorts = category == Category.Shorts
    if (shorts) LaunchedEffect(channel) { channel.loadShorts() }
    val feed = channel.feed(category)
    val list = channel.list(category)
    val videos = channel.shown(category)
    val searched = channel.searched(category)
    LoadAhead(feed, list) { channel.shown(category).size }
    val orders = @Composable {
        // Its touch area is taller than its word and may lie in the space above.
        Menu(channel.orders, channel.order ?: Order(Sort.Latest), { it.sort.label }, titleType, colours, Modifier.height(40.dp).wrapContentHeight(Alignment.Bottom, unbounded = true)) { channel.show(it) }
    }
    FeedRows(
        feed,
        light,
        list,
        colours,
        end,
        Missing.Videos.unless(searched),
        videos.isEmpty(),
        orders.takeIf { !shorts && !searched && (channel.waiting || channel.orders.isNotEmpty()) },
        if (shorts) 104.dp else 328.dp,
        if (shorts) 8.dp else 16.dp,
        if (shorts) 12.dp else SMALL_GAP,
    ) {
        entries(light, feed.request != null, list, videos, { it.id }, "video", { index, row -> if (shorts) ShortShape(light, index, row, colours) else SmallShape(light, index, row, colours) }) {
            LocalTitles.current.Ask(it.id)
            val video = it.copy(channelId = channel.id)
            if (shorts) Short(video.copy(channel = channel.name), channel.name, selection, colours) { short -> open(short, Reel(short.id, videos, feed.takeUnless { searched }) { it.copy(channel = channel.name, channelId = channel.id) }) }
            else SmallVideo(video, channel.name, selection, colours) { open(video.copy(channel = channel.name), null) }
        }
    }
}

/** What is said when there is [none] stands in the middle of the free space. */
@Composable
fun FeedRows(
    feed: Feed<*>,
    light: Light,
    list: LazyGridState,
    colours: Colours,
    end: Dp,
    missing: Missing,
    none: Boolean = feed.items.isEmpty(),
    heading: (@Composable () -> Unit)? = null,
    width: Dp = 328.dp,
    gap: Dp = 16.dp,
    between: Dp = 12.dp,
    content: LazyGridScope.() -> Unit,
) = Box(Modifier.fillMaxSize()) {
    Rows(list, end, width, gap, between) {
        heading?.let { wide("heading") { it() } }
        content()
        if (!none) wide("rest") { Rest(feed, light, missing, colours, Modifier.fillMaxWidth(), false) }
    }
    if (none) Rest(feed, light, missing, colours, Modifier.fillMaxSize().padding(top = UNDER_ROW, bottom = end), true)
}

@Composable
fun Rows(list: LazyGridState, end: Dp, width: Dp = 328.dp, gap: Dp = 16.dp, between: Dp = 12.dp, top: Dp = UNDER_ROW, reverse: Boolean = false, content: LazyGridScope.() -> Unit) {
    ClosesSwipe(list)
    LazyVerticalGrid(
        GridCells.Adaptive(width),
        Modifier.fillMaxSize(),
        list,
        PaddingValues(16.dp, top, 16.dp, end),
        reverse,
        Arrangement.spacedBy(between, if (reverse) Alignment.Bottom else Alignment.Top),
        horizontalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** Takes the whole width, also where the rows lie next to each other. */
fun LazyGridScope.wide(type: String, key: Any? = null, content: @Composable LazyGridItemScope.() -> Unit) =
    item(key, { GridItemSpan(maxLineSpan) }, type, content)

@Composable
private fun Short(short: SearchResult, author: String, selection: Selection<Kept>, colours: Colours, open: (SearchResult) -> Unit) = SwipeableVideo(
    short.id,
    selection,
    colours,
    { open(short) },
    video = { short.kept(author) },
) { picture ->
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Thumbnail(short, 4.dp, colours, picture, PORTRAIT)
        BasicText(short.title, style = metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2, minLines = 2)
    }
}

@Composable
private fun ShortShape(light: Light, index: Int, row: Int, colours: Colours) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Spacer(Modifier.fillMaxWidth().aspectRatio(PORTRAIT).shape(light, colours, 12.dp))
    TitleShape(light, metaType, index, row, colours)
}

private const val PORTRAIT = 9f / 16

private val Category.tab
    get() = when (this) {
        Category.Videos -> R.drawable.ic_new to R.string.videos
        Category.Shorts -> R.drawable.ic_shorts to R.string.shorts
        Category.Lists -> R.drawable.ic_lists to R.string.lists
        Category.Posts -> R.drawable.ic_posts to R.string.posts
    }

private val Sort.label
    @StringRes get() = when (this) {
        Sort.Latest -> R.string.latest
        Sort.Popular -> R.string.popular
        Sort.Oldest -> R.string.oldest
        Sort.Live -> R.string.live
    }
