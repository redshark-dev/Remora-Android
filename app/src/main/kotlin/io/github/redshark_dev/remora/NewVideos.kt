package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val GAP = 56.dp

val LazyGridState.scrolled get() = firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0

@Composable
fun NewVideos(news: News, videos: MutableState<List<SearchResult>?>, channels: Channels, selection: Selection<Kept>, colours: Colours, edges: PaddingValues, overview: () -> Unit, open: (SearchResult, Reel?) -> Unit) {
    val list = news.list
    LaunchedEffect(news) {
        news.refresh()
        news.videos.conflate().collect { newest ->
            snapshotFlow { list.isScrollInProgress }.first { !it }
            // Otherwise the list holds on to its first video, and newer ones hide above it.
            if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
            videos.value = newest
        }
    }
    var message by LocalMessage.current
    val resources = LocalResources.current
    LaunchedEffect(news.failure) {
        val failure = news.failure ?: return@LaunchedEffect
        val text = if (failure.offline) resources.getString(R.string.no_connection)
        else resources.getQuantityString(R.plurals.channels_failed, failure.channels, failure.channels, failure.name)
        message = Message(text, news::retry)
        news.failure = null
    }
    // The storage tells of the last videos up to 500 ms after they loaded.
    var held by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(news.loading) {
        if (news.loading == null) delay(600)
        held = news.loading
    }
    val shown = videos.value ?: return
    val request = (news.loading ?: held).takeIf { shown.isEmpty() && channels.subscribed > 0 }
    val light = light(request)
    val row = channels.subscribed > 0
    val top = edges.calculateTopPadding()
    Pullable(news::loading, news::reload, colours, top) {
        FeedVideos(list, colours, edges, if (row) UNDER_ROW else 8.dp) {
            entries(light, request != null, list, shown, { it.id }, "video", { index, row -> FeedShape(light, index, row, colours) }) { FeedVideo(it, selection, colours) { video -> open(video, Reel(video.id, shown)) } }
        }
        if (shown.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) {
            if (request != null) Late(light, colours, news::startOver)
            else if (!row) Empty(R.drawable.ic_new, R.string.no_subscriptions, colours, Modifier)
            else if (news.failed.isNotEmpty()) Retry(bodyType.copy(colours.text), news::retry)
            else Empty(R.drawable.ic_new, R.string.no_videos, colours, Modifier)
        }
        if (row) ChannelsRow(channels, colours, list, Modifier.padding(top = top), overview)
    }
}

/** Pulling [content] down past its start calls [load]. The gap stays open while [loading] gives something. */
@Composable
fun Pullable(loading: () -> Any?, load: () -> Unit, colours: Colours, top: Dp, content: @Composable BoxScope.() -> Unit) {
    val haptics = LocalHapticFeedback.current
    val gap = with(LocalDensity.current) { GAP.toPx() }
    val scope = rememberCoroutineScope()
    val pull = remember(haptics, gap, scope) { Pull(loading, load, haptics, gap, scope) }
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        Arc(pull, colours, Modifier.padding(top = top))
        Box(Modifier.graphicsLayer { translationY = pull.at }, content = content)
    }
}

@Composable
private fun Arc(pull: Pull, colours: Colours, modifier: Modifier) {
    val pulled by remember(pull) { derivedStateOf { pull.at > 0 } }
    if (pulled) Box(
        modifier.fillMaxWidth().graphicsLayer {
            translationY = (pull.at - size.height) / 2
            alpha = (pull.at / pull.enough).coerceAtMost(1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
        Alignment.Center,
    ) { Spinner(24.dp, colours.text) }
}

/** Pulling the list down past its start opens a gap; let go of beyond [enough], it loads and stays open meanwhile. */
private class Pull(
    private val loading: () -> Any?,
    private val load: () -> Unit,
    private val haptics: HapticFeedback,
    val enough: Float,
    private val scope: CoroutineScope,
) : NestedScrollConnection {
    var at by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y >= 0 || at == 0f) return Offset.Zero
        val used = available.y.coerceAtLeast(-2 * at)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
        move(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (at == 0f) return Velocity.Zero
        val far = at >= enough
        if (far) load()
        settling = scope.launch {
            if (far) {
                settle(enough)
                snapshotFlow(loading).first { it == null }
            }
            settle(0f)
        }
        return available
    }

    private fun move(finger: Float) {
        settling?.cancel()
        val before = at
        at = (at + finger / 2).coerceAtLeast(0f)
        if (before < enough && at >= enough) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }

    private suspend fun settle(target: Float) = animate(at, target, animationSpec = spring(stiffness = 500f)) { value, _ -> at = value }
}
