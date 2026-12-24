package io.github.redshark_dev.remora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.ChannelInfo

@Composable
fun Info(channel: OpenChannel, colours: Colours, end: Dp) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = end)) {
    val info = channel.info
    val note = metaType.copy(colours.secondary)
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
        Picture(channel.name, channel.picture, 72.dp, colours)
        Column {
            BasicText(channel.name, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            for (number in listOfNotNull(channel.subscribers, info?.videos, info?.views)) BasicText(number, style = note, maxLines = 1)
        }
    }
    if (info == null) return@Column Missing(channel, colours)
    info.text?.let { BasicText(it, Modifier.padding(16.dp, 16.dp, 16.dp, 0.dp), textType.copy(colours.text)) }
    if (info.links.isNotEmpty()) Column(Modifier.padding(top = 12.dp)) { info.links.forEach { Link(it, colours) } }
    Column(Modifier.padding(16.dp, 16.dp, 16.dp, 0.dp), Arrangement.spacedBy(4.dp)) {
        for (fact in listOfNotNull(info.joined, info.country)) BasicText(fact, style = note)
    }
}

@Composable
private fun Missing(channel: OpenChannel, colours: Colours) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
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
        Column {
            BasicText(link.title, style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            BasicText(link.address, style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
    }
}
