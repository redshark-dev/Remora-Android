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
    if (info == null) return@Column Waiting(channel, colours)
    val facts = listOfNotNull(
        info.videos?.let { R.string.videos to it.substringBefore(' ') },
        info.views?.let { R.string.views to compact(it.filter(Char::isDigit).toLong()) },
        info.joined?.let { R.string.joined to it.removePrefix("Joined ") },
        info.country?.let { R.string.country to it },
    )
    info.text?.let { BasicText(it, Modifier.padding(16.dp, 0.dp, 16.dp, 16.dp), bodyType.copy(colours.text)) }
    Rows(info.links, 56.dp, colours) { Link(it, colours) }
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
private fun Waiting(channel: OpenChannel, colours: Colours) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    val style = bodyType.copy(colours.secondary)
    val failure = channel.infoFailure ?: return@Box BasicText(stringResource(R.string.loading), Modifier.padding(16.dp), style)
    val reason = stringResource(failure)
    ShowAtTop(remember { Message(reason) })
    Retry(style, channel::loadInfo)
}

@Composable
private fun Link(link: ChannelInfo.Link, colours: Colours) {
    val browser = LocalUriHandler.current
    Row(
        Modifier.clickable(role = Role.Button) { browser.openUri(link.url) }.fillMaxWidth().heightIn(56.dp).padding(16.dp, 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        AsyncImage(link.logo, null, Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            BasicText(link.title, style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            BasicText(link.address, style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
        Icon(R.drawable.ic_forward, null, colours.secondary)
    }
}
