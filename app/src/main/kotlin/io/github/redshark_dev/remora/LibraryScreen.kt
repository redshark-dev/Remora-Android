package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.redshark_dev.remora.youtube.SearchResult

private val names = mapOf(Shelf.Saved to R.string.saved, Shelf.Liked to R.string.liked, Shelf.Disliked to R.string.disliked)

@Composable
fun LibraryScreen(library: Library, shelf: Shelf, colours: Colours, show: (Shelf?) -> Unit, open: (String) -> Unit) {
    BackHandler { show(null) }
    Column(Modifier.fillMaxSize().background(colours.background).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { key(shelf) { Videos(library, shelf, colours, open) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).padding(start = 16.dp, top = 8.dp, bottom = 8.dp).background(colours.fill, RoundedCornerShape(10.dp)),
            ) {
                for ((other, name) in names) Box(
                    Modifier.weight(1f).selectable(other == shelf, role = Role.Tab) { show(other) }.height(48.dp),
                    Alignment.Center,
                ) { BasicText(stringResource(name), style = buttonStyle.copy(if (other == shelf) colours.text else colours.secondary), maxLines = 1) }
            }
            BarButton(R.drawable.ic_close, R.string.close, colours) { show(null) }
        }
    }
}

@Composable
private fun Videos(library: Library, shelf: Shelf, colours: Colours, open: (String) -> Unit) {
    val kept by remember { library.videos(shelf) }.collectAsState(null)
    val videos = kept ?: return
    if (videos.isEmpty()) BasicText(stringResource(R.string.no_videos), style = TextStyle(colours.secondary, 16.sp, lineHeight = 22.sp))
    else LazyVerticalGrid(GridCells.Adaptive(360.dp), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        items(videos, { it.video }, contentType = { "video" }) {
            Result(SearchResult(it.video, it.title, it.channel, null, clock(it.seconds * 1_000), it.thumbnail), colours, open)
        }
    }
}
