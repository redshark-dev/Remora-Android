package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Kind
import io.github.redshark_dev.remora.youtube.Playlist

@Composable
fun Lists(channel: OpenChannel, colours: Colours, end: Dp, open: (Playlist) -> Unit) {
    LaunchedEffect(channel) { channel.loadLists() }
    val sections = channel.sections
    val state = channel.list(Category.Lists)
    if (channel.searched(Category.Lists)) {
        sections.forEach { LoadAhead(it.lists, state) { channel.foundLists.size } }
        val found = channel.foundLists
        val feeds = sections.map { it.lists }
        val rest = feeds.find { it.rest is Feed.Rest.Failed } ?: feeds.find { it.rest != Feed.Rest.End } ?: feeds.first()
        FeedRows(rest, state, colours, end, Missing.Results, found.isEmpty(), width = TILE, gap = 12.dp) {
            items(found, { it.id }, contentType = { "list" }) { Tile(it, colours, open) }
        }
        return
    }
    if (sections.all { it.lists.items.isEmpty() && it.lists.rest == Feed.Rest.End }) return FeedRows(sections.first().lists, state, colours, end, Missing.Lists) {}
    val shown = channel.shownSections
    LoadAhead(shown.last().lists, state) { state.layoutInfo.totalItemsCount }
    Rows(state, end, TILE, 12.dp) {
        for (section in shown) {
            val lists = section.lists
            if (lists.items.isEmpty() && lists.rest == Feed.Rest.End) continue
            wide("heading", section.kind) {
                Box(Modifier.height(40.dp), Alignment.CenterStart) { BasicText(stringResource(section.kind.label), Modifier.semantics { heading() }, titleType.copy(colours.text)) }
            }
            items(lists.items, { "${section.kind}${it.id}" }, contentType = { "list" }) { Tile(it, colours, open) }
            if (lists.items.isNotEmpty() || lists.rest is Feed.Rest.Failed) {
                if (lists.rest != Feed.Rest.End) wide("rest", "${section.kind}rest") { Rest(lists, Missing.Lists, colours, Modifier.fillMaxWidth()) }
            } else items(4, contentType = { "list" }) { Tile(null, colours, open) }
        }
    }
}

@Composable
fun OneList(list: OpenList, colours: Colours, end: Dp, open: (String) -> Unit) {
    LoadAhead(list.videos, list.state)
    val heading = @Composable {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(list.playlist.title, style = titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
            list.playlist.count?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
        }
    }
    FeedRows(list.videos, list.state, colours, end, Missing.Videos, heading = heading) {
        items(list.videos.items, { it.id }, contentType = { "video" }) { CompactVideo(it, colours, open) }
    }
}

/** 2 next to each other on a phone. */
private val TILE = 156.dp

/** Grey as long as there is no [list]. */
@Composable
private fun Tile(list: Playlist?, colours: Colours, open: (Playlist) -> Unit) = Column(
    if (list == null) Modifier else Modifier.clickable { open(list) },
    Arrangement.spacedBy(8.dp),
) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp)).background(colours.fill)) {
        AsyncImage(list?.thumbnail, null, Modifier.fillMaxSize())
        list?.count?.let { Badge(it, 8.dp) }
    }
    BasicText(list?.title.orEmpty(), style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2, minLines = 2)
}

private val Kind.label
    @StringRes get() = when (this) {
        Kind.Releases -> R.string.releases
        Kind.Courses -> R.string.courses
        Kind.Playlists -> R.string.playlists
        Kind.Podcasts -> R.string.podcasts
    }
