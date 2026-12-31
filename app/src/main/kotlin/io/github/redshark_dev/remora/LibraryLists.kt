package io.github.redshark_dev.remora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** Every list there is: the shelves, the own ones and those kept from YouTube. */
@Composable
fun LibraryLists(state: LazyGridState, selection: Selection<VideoList>, colours: Colours, edges: PaddingValues, create: () -> Unit, open: (id: String) -> Unit, openPlaylist: (KeptPlaylist) -> Unit) {
    val mine = LocalMyLists.current
    val own = mine.own.collectAsState().value ?: return
    val playlists = mine.playlists.collectAsState().value ?: return
    val contents = mine.contents.collectAsState().value ?: return
    val downloads = LocalDownloads.current
    val size = downloads.wanted.collectAsState().value.orEmpty().size(downloads.rows.collectAsState().value)
    val playback = LocalPlayback.current
    val selecting = selection.active
    fun marked(list: VideoList) = if (selecting && !list.gone) list.id in selection else null
    fun mark(list: VideoList) = { selection.tap(list.id) }.takeUnless { list.gone }
    Box {
        Videos(state, colours, edges, if (selecting) 56.dp else 8.dp, TILE, 12.dp) {
            if (!selecting) {
                wide("shelves") {
                    val low = LocalWindowInfo.current.containerSize.run { width > height }
                    val card = @Composable { modifier: Modifier -> DownloadsCard(contents[DOWNLOADS], size, low, colours, modifier) { open(DOWNLOADS) } }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Shelf.entries.forEach { ShelfTile(it, contents[it.name], low, colours, Modifier.weight(1f)) { open(it.name) } }
                            if (low) card(Modifier.weight(1f))
                        }
                        if (!low) card(Modifier)
                    }
                }
                wide("heading") {
                    Row(Modifier.fillMaxWidth().height(32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Heading(stringResource(R.string.my_lists), colours)
                        // Its icon ends where the pictures do.
                        Box(Modifier.offset(x = 12.dp).requiredSize(48.dp).clickable(role = Role.Button, onClick = create), Alignment.Center) { Icon(R.drawable.ic_plus, stringResource(R.string.new_list), colours.text) }
                    }
                }
            }
            items(own, { it.id }, contentType = { "list" }) { list ->
                val content = contents[list.id]
                val count = content?.count ?: 0
                Swipeable(
                    if (list.gone) emptyList() else listOf(SwipeAction(R.string.delete, { R.drawable.ic_trash }) { mine.edit(list.id) { copy(gone = true) } }),
                    colours,
                    { if (list.gone) mine.edit(list.id) { copy(gone = false) } else if (!selecting) open(list.id) },
                    if (list.gone) emptyList() else playback.queueing(list),
                    marked = marked(list),
                    mark = mark(list),
                ) {
                    Tile(
                        list.name,
                        pluralStringResource(R.plurals.count, count, count),
                        content?.thumbnail,
                        colours,
                        it.fillMaxWidth().aspectRatio(16f / 9),
                        listOfNotNull(duration(content?.seconds)),
                        if (list.gone) stringResource(R.string.deleted) else null,
                    )
                }
            }
            if (playlists.isEmpty()) return@Videos
            wide("heading") { Heading(stringResource(R.string.from_youtube), colours) }
            items(playlists, { it.id }, contentType = { "list" }) { list ->
                Swipeable(
                    if (list.gone) emptyList() else listOf(SwipeAction(R.string.remove, { R.drawable.ic_save }) { mine.write { put(list.copy(gone = true)) } }),
                    colours,
                    { if (list.gone) mine.write { put(list.copy(gone = false)) } else if (!selecting) openPlaylist(list) },
                    if (list.gone) emptyList() else playback.queueing(list),
                    marked = marked(list),
                    mark = mark(list),
                ) {
                    Tile(list.title, list.count, list.thumbnail, colours, it.fillMaxWidth().aspectRatio(16f / 9), listOfNotNull(list.channel, duration(list.seconds)), if (list.gone) stringResource(R.string.removed) else null)
                }
            }
        }
        if (selecting) SelectedHead(selection, colours, Modifier.padding(top = edges.calculateTopPadding()))
    }
}

fun Playback.queueing(vararg lists: VideoList) = listOf(
    SwipeAction(R.string.next, { R.drawable.ic_first }) { withLists(lists.asList(), ::queueNext) },
    SwipeAction(R.string.last, { R.drawable.ic_last }) { withLists(lists.asList(), ::queueLast) },
)

/** Bookmarks [lists] from YouTube, or takes them out again once all of them are in [stored]. */
fun MyLists.keep(lists: List<KeptPlaylist>, stored: List<KeptPlaylist>): SwipeAction {
    val before = stored.associateBy { it.id }
    val kept = lists.all { before[it.id]?.gone == false }
    return SwipeAction(R.string.keep, { if (kept) R.drawable.ic_saved else R.drawable.ic_save }) {
        write { for (list in lists) put((before[list.id] ?: list.copy(since = System.currentTimeMillis())).copy(gone = kept)) }
    }
}

/** What a bar offers for the selected lists. */
@Composable
fun Selection<VideoList>.listActions(): List<SwipeAction> {
    val mine = LocalMyLists.current
    val lists = chosen
    return LocalPlayback.current.queueing(*lists.toTypedArray()) + lists.sharing() + SwipeAction(R.string.remove, { R.drawable.ic_trash }) {
        mine.write {
            for (list in lists) when (list) {
                is OwnList -> put(list.copy(gone = true))
                is KeptPlaylist -> put(list.copy(gone = true))
            }
        }
        end()
    }
}

@Composable
fun Heading(text: String, colours: Colours) = Box(Modifier.height(32.dp), Alignment.CenterStart) {
    BasicText(text, Modifier.semantics { heading() }, titleType.copy(colours.text))
}

/** Its name stands below the picture, or on it when it is [low]. */
@Composable
private fun ShelfTile(shelf: Shelf, content: Content?, low: Boolean, colours: Colours, modifier: Modifier, open: () -> Unit) = Column(modifier.clickable(onClick = open), Arrangement.spacedBy(8.dp)) {
    val picture = content?.thumbnail
    val text = if (picture == null) colours.text else Color.White
    val name = @Composable { over: Boolean ->
        Column {
            BasicText(stringResource(shelf.label), style = buttonType.copy(if (over) text else colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            val count = content?.count ?: 0
            BasicText(pluralStringResource(R.plurals.count, count, count), style = metaType.copy(if (over) text else colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
    }
    Box(Modifier.fillMaxWidth().then(if (low) Modifier.height(64.dp) else Modifier.aspectRatio(16f / 9)).clip(RoundedCornerShape(12.dp)).ground { colours.fill }, Alignment.Center) {
        AsyncImage(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(Color(0x99000000), BlendMode.SrcAtop))
        if (low) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(shelf.icon, null, text)
            name(true)
        } else Icon(shelf.icon, null, text)
    }
    if (!low) name(false)
}

/** On the picture of the latest one. The numbers stand below the name where it is [low]. */
@Composable
private fun DownloadsCard(content: Content?, size: Long, low: Boolean, colours: Colours, modifier: Modifier, open: () -> Unit) =
    Box(modifier.clickable(onClick = open).fillMaxWidth().height(if (low) 64.dp else 76.dp).clip(RoundedCornerShape(12.dp)).ground { colours.fill }, Alignment.Center) {
        val picture = content?.thumbnail
        val text = if (picture == null) colours.text else Color.White
        val count = content?.count ?: 0
        AsyncImage(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(Color(0x99000000), BlendMode.SrcAtop))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(R.drawable.ic_download, null, text)
            val numbers = @Composable {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (fact in listOfNotNull(pluralStringResource(R.plurals.count, count, count), bytes(size).takeIf { size > 0 })) BasicText(fact, style = metaType.copy(text), overflow = TextOverflow.Ellipsis, maxLines = 1)
                }
            }
            Column(Modifier.weight(1f)) {
                BasicText(stringResource(R.string.downloads), style = buttonType.copy(text), overflow = TextOverflow.Ellipsis, maxLines = 1)
                if (low) numbers()
            }
            if (!low) numbers()
        }
    }

val Shelf.label
    get() = when (this) {
        Shelf.Saved -> R.string.saved
        Shelf.Liked -> R.string.liked
        Shelf.Disliked -> R.string.disliked
    }

val Shelf.icon
    get() = when (this) {
        Shelf.Saved -> R.drawable.ic_save
        Shelf.Liked -> R.drawable.ic_like
        Shelf.Disliked -> R.drawable.ic_dislike
    }
