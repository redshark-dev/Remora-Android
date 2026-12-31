package io.github.redshark_dev.remora

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.ChannelInfo

@Composable
fun Info(channel: OpenChannel, text: ScrollState, colours: Colours, end: Dp) = Column(Modifier.fillMaxSize().verticalScroll(text).padding(top = UNDER_ROW, bottom = end)) {
    val info = channel.info
    val light = light(channel.askingInfo)
    if (info == null) Waiting(channel, light, colours)
    else Entering(light, 0, { Words(light, bodyType, colours, Modifier.padding(horizontal = 16.dp)) }) { Column { All(channel, info, colours) } }
}

@Composable
private fun All(channel: OpenChannel, info: ChannelInfo, colours: Colours) {
    val facts = listOfNotNull(
        info.videos?.let { R.string.videos to it.substringBefore(' ') },
        info.views?.let { R.string.views to compact(it.filter(Char::isDigit).toLong()) },
        info.joined?.let { R.string.joined to it.removePrefix("Joined ") },
        info.country?.let { R.string.country to it },
    )
    info.text?.let { BasicText(it, Modifier.padding(16.dp, 0.dp, 16.dp, 16.dp), bodyType.copy(colours.text)) }
    val shared = LocalShared.current
    val browser = LocalUriHandler.current
    Rows(listOf(R.string.share), 56.dp, colours) {
        Way(stringResource(it), null, colours, { shared.value = Shared(channel.name, "https://www.youtube.com/channel/${channel.id}") }) { Icon(R.drawable.ic_share, null, colours.text, Modifier.size(24.dp)) }
    }
    Rows(info.links, 56.dp, colours) { Way(it.title, it.address, colours, { browser.openUri(it.url) }) { AsyncImage(it.logo, null, Modifier.size(24.dp)) } }
    Rows(facts, 16.dp, colours) { (name, value) ->
        Row(Modifier.fillMaxWidth().heightIn(48.dp).padding(16.dp, 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp)) {
            BasicText(stringResource(name), Modifier.weight(1f), bodyType.copy(colours.secondary))
            BasicText(value, style = bodyType.copy(colours.text))
        }
    }
}

/** A card with a line between its rows, which starts at their [text]. */
@Composable
private fun <T> Rows(rows: List<T>, text: Dp, colours: Colours, row: @Composable (T) -> Unit) {
    if (rows.isNotEmpty()) Column(Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp).clip(RoundedCornerShape(16.dp)).ground { colours.fill }) {
        rows.forEachIndexed { index, it ->
            if (index > 0) Spacer(Modifier.padding(start = text).fillMaxWidth().height(1.dp).ground { colours.chosen })
            row(it)
        }
    }
}

@Composable
private fun Waiting(channel: OpenChannel, light: Light, colours: Colours) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Words(light, bodyType, colours, Modifier.padding(horizontal = 16.dp).graphicsLayer { alpha = if (channel.infoFailure == null) 1f else 0f })
    val failure = channel.infoFailure ?: return@Box Late(light, colours, channel::loadInfo)
    val reason = stringResource(failure)
    ShowAtTop(remember { Message(reason) })
    Retry(bodyType.copy(colours.text), channel::loadInfo)
}

@Composable
private fun Way(name: String, address: String?, colours: Colours, open: () -> Unit, picture: @Composable () -> Unit) =
    Row(
        Modifier.clickable(role = Role.Button, onClick = open).fillMaxWidth().heightIn(56.dp).padding(16.dp, 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        picture()
        Column(Modifier.weight(1f)) {
            BasicText(name, style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            if (address != null) BasicText(address, style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
        Icon(R.drawable.ic_forward, null, colours.secondary)
    }
