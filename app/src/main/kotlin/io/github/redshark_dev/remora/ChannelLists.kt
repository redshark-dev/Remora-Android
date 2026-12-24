package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Kind
import io.github.redshark_dev.remora.youtube.Playlist

private const val PREVIEWED = 3

@Composable
fun Lists(channel: OpenChannel, colours: Colours, end: Dp, open: (Playlist) -> Unit, all: (Section) -> Unit) {
    LaunchedEffect(channel) { channel.loadLists() }
    val sections = channel.sections
    val state = channel.list(Category.Lists)
    if (channel.searched(Category.Lists)) {
        sections.forEach { LoadAhead(it.lists, state) { channel.foundLists.size } }
        val found = channel.foundLists
        val feeds = sections.map { it.lists }
        val rest = feeds.find { it.rest is Feed.Rest.Failed } ?: feeds.find { it.rest != Feed.Rest.End } ?: feeds.first()
        Rows(state, end) {
            items(found, { it.id }, contentType = { "list" }) { Row(it, colours, open) }
            wide("rest") { Rest(rest, R.string.no_results, colours, Modifier.fillMaxWidth(), found.isEmpty()) }
        }
        return
    }
    sections.singleOrNull()?.let { return All(it.lists, state, colours, end, open) }
    // Nothing shows below a section that still loads, or it would jump once that one is there.
    val loading = sections.indexOfFirst { it.lists.items.isEmpty() && (it.lists.rest == null || it.lists.rest == Feed.Rest.Loading) }
    Rows(state, end) {
        for (section in if (loading < 0) sections else sections.take(loading + 1)) {
            val lists = section.lists
            if (lists.items.isEmpty() && lists.rest == Feed.Rest.End) continue
            val more = lists.items.size > PREVIEWED || lists.items.isNotEmpty() && lists.rest != Feed.Rest.End
            wide("heading", section.kind) { Heading(section.kind, colours, { all(section) }.takeIf { more }) }
            if (lists.items.isNotEmpty()) items(lists.items.take(PREVIEWED), { "${section.kind}${it.id}" }, contentType = { "list" }) { Row(it, colours, open) }
            else if (lists.rest is Feed.Rest.Failed) wide("rest", "${section.kind}rest") { Rest(lists, R.string.no_lists, colours, Modifier.fillMaxWidth()) }
            else items(PREVIEWED, contentType = { "list" }) { Row(null, colours, open) }
        }
    }
}

/** Every list of one kind. */
@Composable
fun AllLists(section: Section, colours: Colours, end: Dp, open: (Playlist) -> Unit) = Column {
    BasicText(stringResource(section.kind.label), Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
    All(section.lists, section.state, colours, end, open)
}

@Composable
private fun All(lists: Feed<Playlist>, state: LazyGridState, colours: Colours, end: Dp, open: (Playlist) -> Unit) {
    LoadAhead(lists, state)
    Rows(state, end) {
        items(lists.items, { it.id }, contentType = { "list" }) { Row(it, colours, open) }
        wide("rest") { Rest(lists, R.string.no_lists, colours, Modifier.fillMaxWidth()) }
    }
}

@Composable
fun OneList(list: OpenList, colours: Colours, end: Dp, open: (String) -> Unit) = Column {
    LoadAhead(list.videos, list.state)
    Column(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        BasicText(list.playlist.title, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
        list.playlist.count?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
    }
    Rows(list.state, end) {
        items(list.videos.items, { it.id }, contentType = { "video" }) { CompactVideo(it, colours, open) }
        wide("rest") { Rest(list.videos, R.string.no_videos, colours, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun Heading(kind: Kind, colours: Colours, all: (() -> Unit)?) = Row(
    (if (all == null) Modifier else Modifier.clickable(role = Role.Button, onClick = all)).fillMaxWidth().height(48.dp),
    Arrangement.spacedBy(4.dp),
    Alignment.CenterVertically,
) {
    BasicText(stringResource(kind.label), style = titleType.copy(colours.text))
    if (all != null) Icon(R.drawable.ic_forward, null, colours.secondary)
}

/** Grey as long as there is no [list]. */
@Composable
private fun Row(list: Playlist?, colours: Colours, open: (Playlist) -> Unit) = Row(
    if (list == null) Modifier else Modifier.clickable { open(list) },
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    // The next picture of the pile looks out behind the first.
    Box(
        Modifier.padding(top = 4.dp, end = 4.dp).width(148.dp).aspectRatio(16f / 9)
            .drawBehind { if (list != null) drawRoundRect(colours.chosen, Offset(4.dp.toPx(), -4.dp.toPx()), cornerRadius = CornerRadius(12.dp.toPx())) }
            .clip(RoundedCornerShape(12.dp)).background(colours.fill),
    ) { AsyncImage(list?.thumbnail, null, Modifier.fillMaxSize()) }
    if (list != null) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        BasicText(list.title, style = bodyType.copy(colours.text, fontWeight = FontWeight.SemiBold), overflow = TextOverflow.Ellipsis, maxLines = 2)
        list.count?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
    }
}

private val Kind.label
    @StringRes get() = when (this) {
        Kind.Releases -> R.string.releases
        Kind.Courses -> R.string.courses
        Kind.Playlists -> R.string.playlists
        Kind.Podcasts -> R.string.podcasts
    }
