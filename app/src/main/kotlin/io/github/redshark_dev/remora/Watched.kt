package io.github.redshark_dev.remora

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.SearchResult
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

val LocalWatched = staticCompositionLocalOf<Watched> { error("No history") }

/** How far videos were watched, for every screen. */
class Watched(open: () -> Storage) {
    private val database by lazy(open)
    private val scope = MainScope()
    private val shown = mutableStateListOf<Shown>()

    /** Until the settings close it can be undone. */
    var clearing by mutableStateOf(false)

    private class Shown(val video: String) {
        var share by mutableFloatStateOf(0f)
    }

    init {
        @OptIn(ExperimentalCoroutinesApi::class)
        scope.launch {
            snapshotFlow { shown.mapTo(mutableSetOf()) { it.video } }.flatMapLatest { left(it) }.collect { all ->
                val shares = all.associate { it.video to it.share }
                shown.forEach { it.share = shares[it.video] ?: 0f }
            }
        }
    }

    private fun left(videos: Collection<String>) = if (videos.isEmpty()) emptyFlow() else database.history().left(videos)

    /** How much of a [video] on the screen was watched. 1 query answers for all of them. */
    @Composable
    fun shareOf(video: String): () -> Float {
        val mine = remember(video) { Shown(video) }
        DisposableEffect(mine) {
            shown += mine
            onDispose { shown -= mine }
        }
        return mine::share
    }

    /** Marks the [videos] as watched, or takes that back once all of them are. */
    fun marking(videos: () -> List<Kept>) = SwipeAction(R.string.watched, {
        val ids = videos().map(Kept::video)
        val all by remember(ids) { left(ids).map { left -> left.count(Left::watched) == ids.size } }.collectAsState(false)
        if (all) R.drawable.ic_watched else R.drawable.ic_watch
    }) {
        val chosen = videos()
        scope.launch(storage) {
            database.runInTransaction { database.run { mark(chosen, history(), preferences(), settings().on(Switch.PauseHistory), System.currentTimeMillis()) } }
        }
    }

    fun clear() {
        if (!clearing) return
        clearing = false
        scope.launch(storage) {
            database.runInTransaction {
                database.history().clear()
                database.skipped().clear()
            }
        }
    }

    /** What the next load of the new videos leaves out. */
    fun hidden() = hidden { watched() }

    /** What is left of a page of related videos that was just loaded. */
    fun unopened(page: Batch<SearchResult>): Batch<SearchResult> {
        val opened = hidden { opened() }
        return Batch(page.items.filter { it.id !in opened }, page.next)
    }

    private fun hidden(videos: History.() -> List<String>) = database.run { if (settings().on(Switch.HideWatched)) history().videos().toSet() else emptySet() }
}

/** By hand a video gets 1 row at most, so it can be found again to take it back. */
private fun byHand(video: String) = "watched $video"

/** It counts as 1 more opening that ran in full. */
fun mark(videos: List<Kept>, history: History, preferences: Preferences, paused: Boolean, now: Long) {
    val watched = history.watched().toSet()
    val open = videos.filter { it.video !in watched }
    for (video in open) {
        val length = video.seconds * 1_000
        val channel = video.channelId ?: history.channel(video.video).orEmpty()
        // 0 stands for a mark that taught nothing, also where the length is unknown.
        val played = if (paused) 0 else length.coerceAtLeast(1)
        history.add(Opening(byHand(video.video), video.video, video.title, channel, video.channel, video.seconds, video.thumbnail, video.published, now, length, played, true, short = video.short))
        if (played > 0 && channel.isNotEmpty()) preferences.learn(channel, video.channel, 1.0, 0.0, now)
    }
    if (open.isEmpty()) for (video in videos) {
        val marked = history.opening(byHand(video.video))
        if (marked != null) history.remove(marked.id)
        if (marked != null && marked.played > 0 && marked.channel.isNotEmpty()) preferences.learn(marked.channel, marked.name, -fade(now - marked.opened), 0.0, now)
        history.unwatch(video.video)
    }
}

const val ALONE = 0.5
const val CAME_BACK = 0.5

private val Opening.weight get() = if (alone) ALONE else 1.0
private val Opening.good get() = weight * share(played, seconds)
private val Opening.halfSeen get() = !alone && share(played, seconds) >= 0.5

/** An evening goes on after midnight. */
private fun day(time: Long, zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).minusHours(4).toLocalDate()

/** What an opening taught [before] turns into what it teaches [after] more of it ran. */
fun learn(before: Opening?, after: Opening, history: History, preferences: Preferences, now: Long, zone: ZoneId = ZoneId.systemDefault()) {
    if (after.seconds == 0L) return
    val good = after.good - (before?.good ?: 0.0)
    val weight = after.weight - (before?.weight ?: 0.0)
    if (good == 0.0 && weight == 0.0) return
    val last = if (after.halfSeen && before?.halfSeen != true) history.halfSeen(after.channel, after.id) else null
    val cameBack = last != null && day(last, zone) < day(after.opened, zone)
    preferences.learn(after.channel, after.name, good + if (cameBack) CAME_BACK else 0.0, weight - good, now)
}

/** A line at the lower edge of a picture, cut by its round corners. */
@Composable
fun Modifier.reached(share: () -> Float): Modifier {
    val resources = LocalResources.current
    return semantics {
        val part = share()
        if (part > 0) contentDescription = if (part == 1f) resources.getString(R.string.watched) else resources.getString(R.string.watched_part, (part * 100).toInt())
    }.drawWithContent {
        drawContent()
        val part = share()
        if (part == 0f) return@drawWithContent
        val radius = CornerRadius(12.dp.toPx())
        val top = size.height - 3.dp.toPx()
        clipRect(top = top, right = size.width * part) { drawRoundRect(Color.White, cornerRadius = radius) }
        clipRect(top = top, left = size.width * part) { drawRoundRect(Color(0x66FFFFFF), cornerRadius = radius) }
    }
}
