package io.github.redshark_dev.remora

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private const val SEARCH_FROM = 10

/** The way to the overview. */
@Composable
fun ChannelsRow(channels: Channels, colours: Colours, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).height(48.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
        channels.pictured.forEach { Picture(it, 32.dp, colours, Modifier.border(2.dp, colours.background, CircleShape).padding(OVERLAP)) }
    }
    BasicText(pluralStringResource(R.plurals.channels, channels.subscribed, channels.subscribed), Modifier.weight(1f), buttonType.copy(colours.text), maxLines = 1)
    Box(Modifier.graphicsLayer { rotationZ = -90f }) { Icon(R.drawable.ic_more, null, colours.secondary) }
}

private val OVERLAP = 2.dp

@Composable
private fun Picture(channel: SubscribedChannel, size: Dp, colours: Colours, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).background(colours.fill), Alignment.Center) {
        if (channel.picture == null) BasicText(channel.name.take(1).uppercase(), style = buttonType.copy(colours.secondary), modifier = Modifier.clearAndSetSemantics {})
        else AsyncImage(channel.picture, null, Modifier.fillMaxSize())
    }

/** The bar of the screen stands over it, so it has none itself. */
@Composable
fun BoxScope.ChannelSheet(news: News, channels: Channels, sheet: Sheet, colours: Colours, bottom: Dp) {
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
    LaunchedEffect(sheet.open) { if (!sheet.open) focus.clearFocus() }
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.6f * (1 - sheet.hidden)) }
            .pointerInput(sheet) { detectTapGestures { sheet.close() } },
    )
    val name = pluralStringResource(R.plurals.channels, channels.subscribed, channels.subscribed)
    SheetFrame(
        sheet,
        name,
        Modifier.align(Alignment.BottomCenter).padding(top = 8.dp).then(if (searchable) Modifier.fillMaxHeight() else Modifier),
        colours,
    ) {
        BasicText(name, Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
        if (searchable) Box(Modifier.padding(16.dp, 0.dp, 16.dp, 4.dp).height(48.dp).background(colours.fill, CircleShape)) {
            SearchField(field, colours, {}, focus::clearFocus)
        }
        LazyColumn(state = list, contentPadding = PaddingValues(top = 8.dp, bottom = bottom)) {
            items(found, { it.channel }) { Channel(it, news, colours) }
        }
    }
}

@Composable
private fun Channel(channel: SubscribedChannel, news: News, colours: Colours) {
    var message by LocalMessage.current
    val resources = LocalResources.current
    val on = news.subscribed(channel)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Picture(channel, 40.dp, colours)
        Column(Modifier.weight(1f)) {
            BasicText(channel.name, style = bodyType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            if (channel.channel in news.failed) BasicText(stringResource(R.string.videos_failed), style = metaType.copy(colours.secondary), maxLines = 1)
        }
        val label = stringResource(if (on) R.string.unsubscribe_from else R.string.subscribe_to, channel.name)
        SubscribeButton(on, label, colours) {
            news.subscribe(channel.channel, !on)
            if (on) message = Message(
                resources.getString(R.string.unsubscribed, channel.name),
                error = false,
                action = Message.Action(R.string.undo) { news.subscribe(channel.channel, true) },
            )
        }
    }
}
