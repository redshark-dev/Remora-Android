package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult

private val shelves = mapOf(
    Shelf.Saved to (R.drawable.ic_save to R.string.saved),
    Shelf.Liked to (R.drawable.ic_like to R.string.liked),
    Shelf.Disliked to (R.drawable.ic_dislike to R.string.disliked),
)

@Composable
fun LibraryScreen(library: Library, shelf: Shelf, colours: Colours, show: (Shelf?) -> Unit, open: (String) -> Unit) {
    BackHandler { show(null) }
    Screen(
        colours,
        R.drawable.ic_close,
        R.string.close,
        { show(null) },
        {
            val at by animateFloatAsState(shelves.keys.indexOf(shelf).toFloat(), spring(0.8f, 500f))
            Row(
                Modifier.fillMaxSize().padding(4.dp).selectableGroup().drawBehind {
                    val chosen = Size(size.width / shelves.size, size.height)
                    drawRoundRect(colours.chosen, Offset(at * chosen.width, 0f), chosen, CornerRadius(chosen.height / 2))
                },
            ) {
                for ((other, look) in shelves) Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(other == shelf, role = Role.Tab) { show(other) },
                    Alignment.Center,
                ) { Icon(look.first, stringResource(look.second), colours.text) }
            }
        },
    ) { bottom -> key(shelf) { Videos(library, shelf, colours, bottom, open) } }
}

@Composable
private fun BoxScope.Videos(library: Library, shelf: Shelf, colours: Colours, bottom: Dp, open: (String) -> Unit) {
    val kept by remember { library.videos(shelf) }.collectAsState(null)
    val videos = kept ?: return
    if (videos.isEmpty()) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(shelves.getValue(shelf).first, null, colours.secondary)
        BasicText(stringResource(R.string.no_videos), style = bodyType.copy(colours.secondary))
    }
    else Videos(rememberLazyGridState(), bottom) {
        items(videos, { it.video }, contentType = { "video" }) {
            Result(SearchResult(it.video, it.title, it.channel, null, clock(it.seconds * 1_000), it.thumbnail), colours, open)
        }
    }
}
