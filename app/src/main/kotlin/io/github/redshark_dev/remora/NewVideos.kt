package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val GAP = 56.dp

@Composable
fun NewVideos(news: News, colours: Colours, bottom: Dp, open: (String) -> Unit) {
    val list = rememberLazyGridState()
    var videos by remember { mutableStateOf<List<SearchResult>?>(null) }
    var failed by remember { mutableIntStateOf(0) }
    LaunchedEffect(news, list) {
        news.refresh()
        combine(news.videos, snapshotFlow { news.failed.size }, ::Pair).conflate().collect { (newest, failures) ->
            snapshotFlow { list.isScrollInProgress }.first { !it }
            // Otherwise the list holds on to its first video, and newer ones hide above it.
            if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
            videos = newest
            failed = failures
        }
    }
    val haptics = LocalHapticFeedback.current
    val gap = with(LocalDensity.current) { GAP.toPx() }
    val scope = rememberCoroutineScope()
    val pull = remember(news, haptics, gap, scope) { Pull(news, haptics, gap, scope) }
    val pulled by remember(pull) { derivedStateOf { pull.at > 0 } }
    val shown = videos ?: return
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        if (pulled) Box(
            Modifier.fillMaxWidth().graphicsLayer {
                translationY = (pull.at - size.height) / 2
                alpha = (pull.at / gap).coerceAtMost(1f)
            },
            Alignment.Center,
        ) { Spinner(24.dp, colours.text) }
        Box(Modifier.graphicsLayer { translationY = pull.at }) {
            if (shown.isNotEmpty()) Videos(list, bottom) {
                if (failed > 0) item("failed", { GridItemSpan(maxLineSpan) }, "failed") { Failed(failed, colours, news::retry) }
                items(shown, { it.id }, contentType = { "video" }) { Result(it, colours, open) }
            }
            else if (news.loading) Waiting(colours)
            else if (failed > 0) Box(Modifier.fillMaxSize(), Alignment.Center) {
                Retry(pluralStringResource(R.plurals.channels_failed, failed, failed), bodyType.copy(colours.secondary), news::retry)
            }
            else Empty(R.drawable.ic_new, R.string.no_subscriptions, colours)
        }
    }
}

@Composable
private fun Waiting(colours: Colours) {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1_000)
        long = true
    }
    if (long) Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(64.dp, colours.text) }
}

@Composable
private fun Failed(channels: Int, colours: Colours, retry: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = retry).heightIn(min = 48.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    BasicText(pluralStringResource(R.plurals.channels_failed, channels, channels), Modifier.weight(1f), textType.copy(colours.secondary))
    BasicText(stringResource(R.string.try_again), style = buttonType.copy(colours.text))
}

/** Pulling the list down past its start opens a gap; let go of beyond [enough], it loads and stays open meanwhile. */
private class Pull(
    private val news: News,
    private val haptics: HapticFeedback,
    private val enough: Float,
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
        val load = at >= enough
        if (load) news.reload()
        settling = scope.launch {
            if (load) {
                settle(enough)
                snapshotFlow { news.loading }.first { !it }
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
