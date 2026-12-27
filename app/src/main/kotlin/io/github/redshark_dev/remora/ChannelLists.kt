package io.github.redshark_dev.remora

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Kind

@Composable
fun Lists(channel: OpenChannel, selection: Selection<KeptPlaylist>, colours: Colours, end: Dp, open: (KeptPlaylist) -> Unit) {
    LaunchedEffect(channel) { channel.loadLists() }
    val sections = channel.sections
    val state = channel.list(Category.Lists)
    val stored = LocalMyLists.current.playlists.collectAsState().value.orEmpty()
    if (channel.searched(Category.Lists)) {
        sections.forEach { LoadAhead(it.lists, state) { channel.foundLists.size } }
        val found = channel.foundLists
        val feeds = sections.map { it.lists }
        val rest = feeds.find { it.rest is Feed.Rest.Failed } ?: feeds.find { it.rest != Feed.Rest.End } ?: feeds.first()
        val light = light(rest.request)
        FeedRows(rest, light, state, colours, end, Missing.Results, found.isEmpty(), width = TILE, gap = 12.dp) {
            entries(light, rest.request != null, state, found, { it.id }, "list", { index, row -> TileShape(light, index, row, colours) }) { Tile(channel.kept(it), selection, stored, colours, open) }
        }
        return
    }
    if (sections.all { it.lists.items.isEmpty() && it.lists.rest == Feed.Rest.End }) return FeedRows(sections.first().lists, light(null), state, colours, end, Missing.Lists) {}
    val shown = channel.shownSections
    val lights = shown.map { key(it.kind) { light(it.lists.request) } }
    LoadAhead(shown.last().lists, state) { state.layoutInfo.totalItemsCount }
    Rows(state, end, TILE, 12.dp) {
        for ((section, light) in shown zip lights) {
            val lists = section.lists
            if (lists.items.isEmpty() && lists.rest == Feed.Rest.End) continue
            wide("heading", section.kind) {
                Box(Modifier.height(40.dp), Alignment.CenterStart) { BasicText(stringResource(section.kind.label), Modifier.semantics { heading() }, titleType.copy(colours.text)) }
            }
            entries(light, lists.request != null, state, lists.items, { "${section.kind}${it.id}" }, "list", { index, row -> TileShape(light, index, row, colours) }, 4) { Tile(channel.kept(it), selection, stored, colours, open) }
            if (lists.rest != Feed.Rest.End) wide("rest", "${section.kind}rest") { Rest(lists, light, Missing.Lists, colours, Modifier.fillMaxWidth()) }
        }
    }
}

/** 2 next to each other on a phone. */
val TILE = 156.dp

@Composable
private fun Tile(list: KeptPlaylist, selection: Selection<KeptPlaylist>, stored: List<KeptPlaylist>, colours: Colours, open: (KeptPlaylist) -> Unit) = Swipeable(
    listOf(LocalMyLists.current.keep(listOf(list), stored)),
    colours,
    { open(list) },
    LocalPlayback.current.queueing(list),
    marked = if (selection.active) list.id in selection else null,
    mark = { selection.tap(list.id) },
) { Tile(list.title, list.count, list.thumbnail, colours, it.fillMaxWidth().aspectRatio(16f / 9)) }

/** Fades once it is [gone], which says what happened to it. */
@Composable
fun Tile(title: String, count: String?, thumbnail: String?, colours: Colours, modifier: Modifier, facts: List<String>? = null, gone: String? = null) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val faded = Modifier.graphicsLayer { alpha = if (gone == null) 1f else FADED }
    Box(modifier, Alignment.Center) {
        Box(faded.fillMaxSize()) {
            RoundedImage(thumbnail, 12.dp, { colours.fill }, Modifier.fillMaxSize())
            count?.let { Badge(it, 8.dp) }
        }
        if (gone != null) Icon(R.drawable.ic_undo, stringResource(R.string.bring_back), colours.text)
    }
    Column(faded) {
        val lines = if (facts == null) 2 else 1
        BasicText(title, style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = lines, minLines = lines)
        if (facts != null) Facts(if (gone == null) facts else listOf(gone), colours, 0)
    }
}

@Composable
private fun TileShape(light: Light, index: Int, row: Int, colours: Colours) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Spacer(Modifier.fillMaxWidth().aspectRatio(16f / 9).shape(light, colours, 12.dp))
    TitleShape(light, buttonType, index, row, colours)
}

private val Kind.label
    @StringRes get() = when (this) {
        Kind.Releases -> R.string.releases
        Kind.Courses -> R.string.courses
        Kind.Playlists -> R.string.playlists
        Kind.Podcasts -> R.string.podcasts
    }
