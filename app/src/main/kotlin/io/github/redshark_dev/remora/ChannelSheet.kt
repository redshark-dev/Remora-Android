package io.github.redshark_dev.remora

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private const val SEARCH_FROM = 10

/** What a list keeps free above its start for a [Floating] row. */
val UNDER_ROW = 76.dp

/** Stands above the list, and becomes a bar like the one below once something runs behind it. */
@Composable
fun Floating(scrolled: Boolean, colours: Colours, modifier: Modifier, content: @Composable RowScope.(floating: () -> Float) -> Unit) {
    val floating by animateFloatAsState(if (scrolled) 1f else 0f, spring(stiffness = 250f))
    Box(modifier.padding(16.dp, 8.dp).fillMaxWidth().height(56.dp).graphicsLayer { translationY = -4.dp.toPx() * floating }, Alignment.CenterStart) {
        Backdrop(colours, Modifier.fillMaxWidth().height(48.dp)) { floating }
        Row(verticalAlignment = Alignment.CenterVertically) { content { floating } }
    }
}

@Composable
fun Backdrop(colours: Colours, modifier: Modifier, floating: () -> Float) = Spacer(
    modifier.graphicsLayer {
        alpha = filled(floating())
        shadowElevation = 8.dp.toPx() * floating()
        shape = CircleShape
        clip = true
    }.ground { colours.fill },
)

/** How grey the bar is on its way: ahead of its shape, so nothing shows through. */
private fun filled(floating: Float) = 1 - (1 - floating) * (1 - floating)

/** Shrinks towards its left edge, which moves [by] so much. */
fun Modifier.shrinks(floating: () -> Float, by: (floating: Float) -> Dp) = graphicsLayer {
    transformOrigin = TransformOrigin(0f, 0.5f)
    scaleX = 1 - 0.2f * floating()
    scaleY = scaleX
    translationX = by(floating()).toPx()
}

/** The way to the overview. */
@Composable
fun ChannelsRow(channels: Channels, colours: Colours, list: LazyGridState?, modifier: Modifier, open: () -> Unit) {
    val scrolled by remember(list) { derivedStateOf { list?.scrolled == true } }
    Floating(scrolled, colours, modifier.clickable(role = Role.Button, onClick = open)) { floating ->
        Row(Modifier.weight(1f).shrinks(floating) { 8.dp * it - RING }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
                channels.pictured.forEach {
                    Picture(it.name, it.picture, 40.dp, colours, Modifier.drawBehind { drawCircle(lerp(colours.background, colours.fill, filled(floating()))) }.padding(RING))
                }
            }
            BasicText(pluralStringResource(R.plurals.channels, channels.subscribed, channels.subscribed), style = titleType.copy(colours.text), maxLines = 1)
        }
        Box(
            Modifier.graphicsLayer {
                rotationZ = -90f
                translationX = -12.dp.toPx() * floating()
            },
        ) { Icon(R.drawable.ic_more, null, colours.secondary) }
    }
}

/** Parts a picture from the one below it. */
private val RING = 2.dp

@Composable
fun Picture(name: String, link: String?, size: Dp, colours: Colours, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).ground { colours.fill }, Alignment.Center) {
        if (link == null) BasicText(name.take(1).uppercase(), style = buttonType.copy(colours.secondary), modifier = Modifier.clearAndSetSemantics {})
        else RoundedImage(link, size / 2, { colours.fill }, Modifier.fillMaxSize())
    }

/** The bar of the screen stands over it, so it has none itself. */
@Composable
fun BoxScope.ChannelSheet(news: News, channels: Channels, sheet: Sheet, colours: Colours, edges: PaddingValues, open: (SubscribedChannel) -> Unit) {
    val field = rememberTextFieldState()
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val searchable = channels.all.size >= SEARCH_FROM
    var found by remember { mutableStateOf(channels.all) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { news.forgetLeft() }
    LaunchedEffect(channels) {
        snapshotFlow { field.text.trim().toString() }.collectLatest { typed ->
            found = if (typed.isEmpty()) channels.all else withContext(Dispatchers.Default) { channels.all.filter { it.name.contains(typed, ignoreCase = true) } }
            if (typed != query) list.requestScrollToItem(0)
            query = typed
        }
    }
    Scrim(sheet)
    val name = pluralStringResource(R.plurals.channels, channels.subscribed, channels.subscribed)
    SheetFrame(
        sheet,
        name,
        Modifier.align(Alignment.BottomCenter).padding(top = edges.calculateTopPadding() + UNDER_ROW).then(if (searchable) Modifier.fillMaxHeight() else Modifier),
        colours,
    ) {
        BasicText(name, Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
        if (searchable) Box(Modifier.padding(16.dp, 0.dp, 16.dp, 4.dp).height(48.dp).background(colours.fill, CircleShape)) {
            SearchField(field, colours, {}, submit = focus::clearFocus)
        }
        if (found.isEmpty() && searchable) Empty(R.drawable.ic_search, R.string.no_results, colours, Modifier.fillMaxSize().padding(bottom = edges.calculateBottomPadding()))
        else LazyColumn(state = list, contentPadding = PaddingValues(top = 8.dp, bottom = edges.calculateBottomPadding())) {
            items(found, { it.channel }) {
                Channel(it, news, colours) {
                    focus.clearFocus()
                    open(it)
                }
            }
        }
    }
}

/** Leaves out what an open [page] covers. */
fun Modifier.under(page: Sheet) = drawWithContent { if (page.hidden > 0) drawContent() }

/** Darkens what lies below a sheet and closes it. */
@Composable
fun Scrim(sheet: Sheet, alpha: Float = 0.6f) = Box(
    Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = alpha * (1 - sheet.hidden)) }
        .pointerInput(sheet) { detectTapGestures { sheet.close() } },
)

@Composable
private fun Channel(channel: SubscribedChannel, news: News, colours: Colours, open: () -> Unit) {
    val on = news.subscribed(channel.channel, channel)
    Row(
        Modifier.clickable(role = Role.Button, onClick = open).fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Picture(channel.name, channel.picture, 40.dp, colours)
        Column(Modifier.weight(1f)) {
            BasicText(channel.name, style = bodyType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            if (channel.channel in news.failed) BasicText(stringResource(R.string.videos_failed), style = metaType.copy(colours.secondary), maxLines = 1)
        }
        val label = stringResource(if (on) R.string.unsubscribe_from else R.string.subscribe_to, channel.name)
        SubscribeButton(on, label, colours) { news.subscribe(channel.channel, channel.name, !on) }
    }
}
