package io.github.redshark_dev.remora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.flow.filter

@Composable
fun HomePage(list: LazyGridState, selection: Selection<Kept>, colours: Colours, edges: PaddingValues, settings: () -> Unit, open: (SearchResult, Reel?) -> Unit) {
    val home = LocalHome.current
    val feed = home.feed
    LoadAhead(feed, list)
    Glances(home, list)
    LaunchedEffect(home, list, selection) {
        snapshotFlow { home.fresh != null && !list.scrolled && !list.isScrollInProgress && !selection.active }.filter { it }.collect { home.swap() }
    }
    var message by LocalMessage.current
    val offline = stringResource(R.string.no_connection)
    LaunchedEffect(home.untold) {
        if (!home.untold) return@LaunchedEffect
        message = Message(offline, home::renew)
        home.untold = false
    }
    val none = feed.items.isEmpty()
    val request = home.loading.takeIf { none }
    val light = light(request)
    val top = edges.calculateTopPadding()
    Pullable(home::loading, home::renew, colours, top) {
        FeedVideos(list, colours, edges) {
            wide("heading") { Spacer(Modifier.height(48.dp)) }
            entries(light, request != null, list, feed.items, { it.id }, "video", { index, row -> FeedShape(light, index, row, colours) }) {
                LocalTitles.current.Ask(it.id)
                FeedVideo(it, selection, colours) { video -> open(video, Reel(video.id, feed.items, feed)) }
            }
            if (!none) wide("rest") { Rest(feed, light, Missing.Videos, colours, Modifier.fillMaxWidth()) }
        }
        if (none) Box(Modifier.fillMaxSize().padding(edges), Alignment.Center) {
            if (request != null) Late(light, colours, home::startOver)
            else if (home.failed) Retry(bodyType.copy(colours.text), home::renew)
            else Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(stringResource(R.string.nothing_yet), style = smallTitleType.copy(colours.text))
                Box(
                    Modifier.clip(CircleShape).ground { colours.text }.clickable(role = Role.Button, onClick = { home.asking = true }).height(48.dp).padding(horizontal = 24.dp),
                    Alignment.Center,
                ) { BasicText(stringResource(R.string.say_what), style = smallTitleType.copy(colours.background)) }
            }
        }
        Floated(list, stringResource(R.string.for_you), 1, colours, top + 8.dp, atEnd = true) {
            Box(Modifier.clickable(role = Role.Button, onClick = settings).size(48.dp), Alignment.Center) { Icon(R.drawable.ic_settings, stringResource(R.string.settings), colours.text) }
        }
    }
}
