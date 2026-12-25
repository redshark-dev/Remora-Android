package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Playlist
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
    open: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    val scope = rememberCoroutineScope()
    val details = innerPage(channel, Inner.Info)
    val list = innerPage(channel, Inner.List)
    val text = rememberScrollState()
    val fold = remember(channel) { Fold(channel, sheet, list, details, text) }
    val scrolled by remember(channel) {
        derivedStateOf { fold.front.canScrollBackward || !(list.open || details.open) && fold.line > 0 && fold.lineShown < fold.line }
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
        fun play(video: String) {
            focus.clearFocus()
            open(video)
        }
        fun show(playlist: Playlist) {
            channel.open(playlist)
            list.show()
        }
        Box(Modifier.fillMaxSize()) {
            fun inner() = listOf(details, list).find { it.open }
            // The list stays built, or the way back to it would stutter.
            // A swipe too many would count as a tap on a video, so it is taken here and at most leads back.
            Column(
                Modifier.onSizeChanged { details.extent = it.width }.slides { inner() },
            ) {
                val pull = Modifier.slides { inner() ?: details.takeIf { channel.hasInfo } }
                Banner(channel, sheet, fold, colours, pull)
                Box(Modifier.nestedScroll(fold)) {
                    Box(Modifier.shade(colours, 8.dp).below(details, list)) {
                        HorizontalPager(channel.pager, Modifier.fillMaxSize().offset { IntOffset(0, fold.lineShown.roundToInt()) }, userScrollEnabled = false) { page ->
                            val end = edge + underBar()
                            when (val category = channel.category(page)) {
                                Category.Videos, Category.Shorts -> Videos(channel, category, colours, end, ::play)
                                Category.Lists -> Lists(channel, colours, end, ::show)
                                Category.Posts -> Posts(channel, colours, end, ::play)
                            }
                        }
                        Line(channel, fold, colours, pull, details::show)
                        val categories = channel.categories
                        val field = channel.searching || categories?.size == 1
                        val pill = @Composable {
                            Crossfade(field, animationSpec = tween(150)) { field ->
                                if (field) {
                                    SearchField(channel.query, colours, {}, start = channel.searching && channel.query.text.isEmpty()) {
                                        focus.clearFocus()
                                        channel.search()
                                    }
                                } else if (categories != null) {
                                    Tabs(channel.pager, categories.map { it.tab }, colours) {
                                        val choose = suspend { channel.pager.choose(it, channel.list(channel.category(it))) }
                                        if (it == channel.pager.targetPage) {
                                            scope.launch { fold.open() }
                                            scope.launch { choose() }
                                        } else scope.launch { fold.turn(it, choose) }
                                    }
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(!categories.isNullOrEmpty(), Modifier.align(Alignment.BottomCenter), fadeIn(tween(150)), fadeOut(tween(150))) {
                            Box {
                                Bar(
                                    colours,
                                    R.drawable.ic_close,
                                    R.string.close,
                                    ::endSearch.takeIf { channel.searching },
                                    Modifier.padding(bottom = edge),
                                    channel::startSearch.takeUnless { field },
                                    pill,
                                )
                            }
                        }
                    }
                    channel.openList?.let { InnerPage(list, colours) { ListPage(it, list, colours, UNDER_ROW, bottom, ::play) } }
                    InnerPage(details, colours) { Info(channel, text, colours, bottom + 16.dp) }
                    Head(channel, subscribed, subscribe, scrolled, colours, pull, details::show)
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
private fun Banner(channel: OpenChannel, sheet: Sheet, fold: Fold, colours: Colours, modifier: Modifier) {
    val there = animateFloatAsState(if (channel.banner == null && !channel.waiting) 0f else 1f, spring(stiffness = 400f))
    AsyncImage(
        channel.banner,
        null,
        modifier.clipToBounds().layout { measurable, constraints ->
            val placed = measurable.measure(constraints)
            fold.banner = placed.height * there.value
            val height = (fold.banner * sheet.full - fold.folded).roundToInt().coerceAtLeast(0)
            layout(placed.width, height) { placed.placeWithLayer(0, height - placed.height) { alpha = height.toFloat() / placed.height } }
        }.padding(16.dp, 8.dp, 16.dp, 0.dp).fillMaxWidth().aspectRatio(6f).clip(RoundedCornerShape(12.dp)).ground { colours.fill },
        contentScale = ContentScale.Crop,
    )
}

/** Belongs to every page of the channel, so what it shows runs behind it. */
@Composable
private fun Head(channel: OpenChannel, subscribed: Boolean?, subscribe: (Boolean) -> Unit, scrolled: Boolean, colours: Colours, modifier: Modifier, details: () -> Unit) =
    Floating(scrolled, colours, modifier) { floating ->
        Row(
            Modifier
                .weight(1f)
                .clickable(channel.hasInfo, stringResource(R.string.description), Role.Button, onClick = details)
                .shrinks(floating) { 4.dp * it },
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Picture(channel.name, channel.picture, 52.dp, colours)
            Column {
                BasicText(channel.name, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
                if (channel.subscribers != null || channel.waiting) BasicText(channel.subscribers.orEmpty(), style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
            }
        }
        if (subscribed != null) {
            val label = stringResource(if (subscribed) R.string.unsubscribe_from else R.string.subscribe_to, channel.name)
            Box(Modifier.graphicsLayer { translationX = -6.dp.toPx() * floating() }) {
                SubscribeButton(subscribed, label, colours, { lerp(colours.fill, colours.chosen, floating()) }) { subscribe(!subscribed) }
            }
        }
    }

/** The start of the text of the channel. Folds away behind the head. */
@Composable
private fun Line(channel: OpenChannel, fold: Fold, colours: Colours, modifier: Modifier, details: () -> Unit) = Box(
    Modifier.layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        fold.line = placed.height.toFloat()
        layout(placed.width, placed.height) {
            val shown = fold.lineShown
            if (shown > 0) placed.placeWithLayer(0, (UNDER_ROW - 8.dp).roundToPx() - placed.height + shown.roundToInt()) { alpha = shown / placed.height }
        }
    }.then(modifier),
) {
    if (channel.waiting) Spacer(Modifier.height(40.dp))
    val line = channel.line ?: return@Box
    Row(
        Modifier.clickable(role = Role.Button, onClick = details).fillMaxWidth().height(40.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        BasicText(line, Modifier.weight(1f), metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        Icon(R.drawable.ic_forward, null, colours.secondary)
    }
}

@Composable
private fun Videos(channel: OpenChannel, category: Category, colours: Colours, end: Dp, open: (String) -> Unit) {
    val shorts = category == Category.Shorts
    if (shorts) LaunchedEffect(channel) { channel.loadShorts() }
    val feed = channel.feed(category)
    val list = channel.list(category)
    val videos = channel.shown(category)
    val searched = channel.searched(category)
    LoadAhead(feed, list) { channel.shown(category).size }
    val orders = @Composable { Orders(channel, colours) }
    FeedRows(
        feed,
        list,
        colours,
        end,
        Missing.Videos.unless(searched),
        videos.isEmpty(),
        orders.takeIf { !shorts && channel.orders.size > 1 && !searched },
        if (shorts) 104.dp else 328.dp,
        if (shorts) 8.dp else 16.dp,
    ) {
        items(videos, { it.id }, contentType = { "video" }) { if (shorts) Short(it, channel.name, colours, open) else CompactVideo(it, channel.name, colours, open) }
    }
}

/** What is said when there is [none] stands in the middle of the free space, unless there is a [heading]. */
@Composable
fun FeedRows(
    feed: Feed<*>,
    list: LazyGridState,
    colours: Colours,
    end: Dp,
    missing: Missing,
    none: Boolean = feed.items.isEmpty(),
    heading: (@Composable () -> Unit)? = null,
    width: Dp = 328.dp,
    gap: Dp = 16.dp,
    content: LazyGridScope.() -> Unit,
) = if (none && heading == null) {
    // Scrolls without rows too, to unfold the banner and to pull the sheet.
    Rest(feed, missing, colours, Modifier.fillMaxSize().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).padding(top = UNDER_ROW, bottom = end), true)
} else {
    Rows(list, end, width, gap) {
        heading?.let { wide("heading") { it() } }
        content()
        wide("rest") { Rest(feed, missing, colours, Modifier.fillMaxWidth(), none) }
    }
}

@Composable
fun Rows(list: LazyGridState, end: Dp, width: Dp = 328.dp, gap: Dp = 16.dp, top: Dp = UNDER_ROW, content: LazyGridScope.() -> Unit) {
    ClosesSwipe(list)
    LazyVerticalGrid(
        GridCells.Adaptive(width),
        Modifier.fillMaxSize(),
        list,
        PaddingValues(16.dp, top, 16.dp, end),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** Takes the whole width, also where the rows lie next to each other. */
fun LazyGridScope.wide(type: String, key: Any? = null, content: @Composable LazyGridItemScope.() -> Unit) =
    item(key, { GridItemSpan(maxLineSpan) }, type, content)

@Composable
fun CompactVideo(
    video: SearchResult,
    author: String,
    colours: Colours,
    open: (String) -> Unit,
    actions: List<SwipeAction> = LocalMyLists.current.actions(video.id) { video.kept(author) },
    gone: Boolean = false,
) = Swipeable(actions, colours, { open(video.id) }) {
    Row(Modifier.graphicsLayer { alpha = if (gone) FADED else 1f }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Thumbnail(video, 4.dp, colours, Modifier.width(148.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            BasicText(video.title, style = bodyType.copy(colours.text, fontWeight = FontWeight.SemiBold), overflow = TextOverflow.Ellipsis, maxLines = 2)
            val style = metaType.copy(colours.secondary)
            val channel = video.channel
            if (channel == null) video.age?.let { BasicText(it, style = style, maxLines = 1) }
            else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(channel, Modifier.weight(1f), style, overflow = TextOverflow.Ellipsis, maxLines = 1)
                video.age?.let { BasicText(it.removeSuffix(" ago"), style = style, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun Short(short: SearchResult, author: String, colours: Colours, open: (String) -> Unit) = Swipeable(
    LocalMyLists.current.actions(short.id) { short.kept(author) },
    colours,
    { open(short.id) },
    picture = 9f / 16,
) { picture ->
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Thumbnail(short, 4.dp, colours, picture, 9f / 16)
        BasicText(short.title, style = metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
    }
}

/** The heading of the list is the button that changes its order. */
@Composable
private fun Orders(channel: OpenChannel, colours: Colours) = Box(
    // Its touch area is taller than its word and may lie in the space above.
    Modifier.layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        val up = 8.dp.roundToPx()
        layout(placed.width, placed.height - up) { placed.place(0, -up) }
    },
) {
    val menu = remember { MutableTransitionState(false) }
    Row(
        Modifier.clickable(onClickLabel = stringResource(R.string.order), role = Role.DropdownList) { menu.targetState = true }.height(48.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        BasicText(channel.order?.let { stringResource(it.sort.label) }.orEmpty(), style = titleType.copy(colours.text))
        Icon(R.drawable.ic_more, null, colours.text)
    }
    if (!menu.currentState && !menu.targetState) return@Box
    // The window cuts off the shadow unless it is part of the content.
    val shadow = 16.dp
    val at = with(LocalDensity.current) { IntOffset(-shadow.roundToPx(), (48.dp - shadow).roundToPx()) }
    Popup(Alignment.TopStart, at, { menu.targetState = false }, PopupProperties(focusable = true)) {
        AnimatedVisibility(
            menu,
            enter = scaleIn(spring(0.8f, 700f), 0.8f, TransformOrigin(0.1f, 0f)) + fadeIn(spring(stiffness = 1500f)),
            exit = scaleOut(spring(stiffness = 1500f), 0.9f, TransformOrigin(0.1f, 0f)) + fadeOut(spring(stiffness = 1500f)),
        ) {
            Column(Modifier.padding(shadow).shadow(8.dp, RoundedCornerShape(16.dp)).background(colours.fill).width(200.dp).padding(vertical = 8.dp)) {
                channel.orders.forEach { order ->
                    val chosen = order == channel.order
                    Row(
                        Modifier.selectable(chosen, role = Role.RadioButton) {
                            menu.targetState = false
                            channel.show(order)
                        }.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        BasicText(stringResource(order.sort.label), style = bodyType.copy(colours.text))
                        if (chosen) Icon(R.drawable.ic_check, null, colours.text)
                    }
                }
            }
        }
    }
}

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
