package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.Sort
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
    open: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    val scope = rememberCoroutineScope()
    val details = remember(channel) { Sheet(scope, channel.showsInfo) }
    LaunchedEffect(details.open) { channel.showInfo(details.open) }
    LaunchedEffect(channel) { snapshotFlow { channel.query.text.toString() }.drop(1).collect { channel.typed() } }
    SheetFrame(sheet, channel.name, modifier, colours, above = above) {
        fun endSearch() {
            focus.clearFocus()
            channel.endSearch()
        }
        BackHandler(sheet.open && (channel.searching || channel.query.text.isNotEmpty()), ::endSearch)
        BackHandler(sheet.open && details.open, details::close)
        Box(Modifier.fillMaxSize()) {
            // The list stays built, or the way back to it would stutter.
            // A swipe too many would count as a tap on a video, so it is taken here and does nothing.
            Box(Modifier.below(details).draggable(rememberDraggableState {}, Orientation.Horizontal)) {
                Column {
                    Head(channel, subscribed, subscribe, colours) { details.show() }
                    HorizontalPager(channel.pager, Modifier.fillMaxSize(), userScrollEnabled = !channel.searching) { page ->
                        Videos(channel, channel.category(page), colours, edge + UNDER_BAR) {
                            focus.clearFocus()
                            open(it)
                        }
                    }
                }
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
                                scope.launch { channel.pager.choose(it, channel.list(channel.category(it))) }
                            }
                        }
                    }
                }
                Bar(
                    colours,
                    R.drawable.ic_close,
                    R.string.close,
                    { if (channel.searching) endSearch() else sheet.close() },
                    Modifier.padding(bottom = edge),
                    channel::startSearch.takeUnless { field || categories?.isEmpty() == true },
                    pill.takeUnless { categories?.isEmpty() == true },
                )
            }
            if (!details.visible) return@Box
            // In a layer of its own, or the list would be drawn again for every frame.
            Spacer(
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = 0.6f * (1 - details.hidden)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }.background(colours.background),
            )
            Box(
                Modifier
                    .onSizeChanged { details.extent = it.width }
                    .graphicsLayer { translationX = details.hidden * size.width }
                    .background(colours.background)
                    .draggable(rememberDraggableState { details.drag(it) }, Orientation.Horizontal, onDragStopped = { details.release(it) }),
            ) { Info(channel, colours, bottom + 16.dp) }
        }
    }
}

/** Gives way to the left while [page] slides over it. Once covered it takes no touch and is not read out. */
private fun Modifier.below(page: Sheet) = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    layout(content.width, content.height) {
        if (page.hidden > 0) content.placeWithLayer(0, 0) { translationX = (page.hidden - 1) * size.width / 4 }
    }
}

@Composable
private fun Head(channel: OpenChannel, subscribed: Boolean?, subscribe: (Boolean) -> Unit, colours: Colours, details: () -> Unit) {
    val line = channel.line
    val focus = LocalFocusManager.current
    Row(Modifier.padding(16.dp, 12.dp, 16.dp, if (line == null) 12.dp else 0.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Picture(channel.name, channel.picture, 52.dp, colours)
        Column(Modifier.weight(1f)) {
            BasicText(channel.name, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            BasicText(channel.subscribers.orEmpty(), style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
        if (subscribed != null) {
            val label = stringResource(if (subscribed) R.string.unsubscribe_from else R.string.subscribe_to, channel.name)
            SubscribeButton(subscribed, label, colours, written = true) { subscribe(!subscribed) }
        }
    }
    if (line != null) Row(
        Modifier.clickable(role = Role.Button) {
            focus.clearFocus()
            details()
        }.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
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
    LazyVerticalGrid(
        GridCells.Adaptive(if (shorts) 104.dp else 328.dp),
        Modifier.fillMaxSize(),
        list,
        PaddingValues(16.dp, 0.dp, 16.dp, end),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (shorts) 8.dp else 16.dp),
    ) {
        if (!shorts && channel.orders.size > 1 && !searched) item(span = { GridItemSpan(maxLineSpan) }, contentType = "orders") { Orders(channel, colours) }
        items(videos, { it.id }, contentType = { "video" }) { if (shorts) Short(it, colours, open) else CompactVideo(it, colours, open) }
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "rest") { Rest(feed, if (searched) R.string.no_results else R.string.no_videos, colours, Modifier.fillMaxWidth(), videos.isEmpty()) }
    }
}

@Composable
private fun CompactVideo(video: SearchResult, colours: Colours, open: (String) -> Unit) =
    Row(Modifier.clickable { open(video.id) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Thumbnail(video, 4.dp, colours, Modifier.width(148.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            BasicText(video.title, style = bodyType.copy(colours.text, fontWeight = FontWeight.SemiBold), overflow = TextOverflow.Ellipsis, maxLines = 2)
            video.age?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
        }
    }

@Composable
private fun Short(short: SearchResult, colours: Colours, open: (String) -> Unit) =
    Column(Modifier.clickable { open(short.id) }, Arrangement.spacedBy(4.dp)) {
        Thumbnail(short, 4.dp, colours, Modifier.fillMaxWidth(), 9f / 16)
        BasicText(short.title, style = metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
    }

/** The heading of the list is the button that changes its order. */
@Composable
private fun Orders(channel: OpenChannel, colours: Colours) = Box {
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
    }

private val Sort.label
    @StringRes get() = when (this) {
        Sort.Latest -> R.string.latest
        Sort.Popular -> R.string.popular
        Sort.Oldest -> R.string.oldest
        Sort.Live -> R.string.live
    }
