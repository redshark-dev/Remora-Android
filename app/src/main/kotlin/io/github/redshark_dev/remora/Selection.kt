package io.github.redshark_dev.remora

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Some of [shown] that a place shows, in the order they stand there. */
class Selection<T>(private val key: (T) -> Any, private val seconds: (T) -> Long?, private val shown: () -> List<T>) {
    private var keys by mutableStateOf(emptySet<Any>())

    /** Then [keys] are left out, and what has yet to load is in. */
    var whole by mutableStateOf(false)
        private set
    val chosen by derivedStateOf { if (keys.isEmpty() && !whole) emptyList() else shown().filter { key(it) in this } }
    val active get() = chosen.isNotEmpty()
    val complete get() = chosen.size == shown().size
    val length get() = chosen.length(seconds)

    operator fun contains(key: Any) = (key in keys) != whole

    fun tap(key: Any) {
        closeSwipe()
        if (!active) end()
        if (shown().none { key(it) == key }) return
        keys = if (key in keys) keys - key else keys + key
    }

    fun all() {
        whole = true
        keys = emptySet()
    }

    fun end() {
        whole = false
        keys = emptySet()
    }
}

/** Of the videos a place shows. Every state it depends on has to be read in [all]. */
fun selection(all: () -> List<Kept>) = Selection(Kept::video, Kept::length) { all().distinctBy(Kept::video) }

class Swipes(val right: List<SwipeAction>, val left: List<SwipeAction>)

/** What the settings put beside a video. One taken out of Saved can [stay] there until the list closes. */
@Composable
fun swipesOf(id: String, stay: Boolean = false, video: () -> Kept): Swipes {
    val playback = LocalPlayback.current
    val shared = LocalShared.current
    val openChannel = LocalOpenChannel.current
    val videos = { listOf(video()) }
    val (next, last) = playback.queueing(videos)
    val (saved, list) = LocalMyLists.current.actions(id, stay, video)
    val watched = LocalWatched.current.marking(videos)
    val download = LocalDownloads.current.loading(videos)
    val places = LocalSettings.current.swiping.map {
        when (it) {
            Swiping.Next -> next
            Swiping.Last -> last
            Swiping.Saved -> saved
            Swiping.List -> list
            Swiping.Download -> download
            Swiping.Watched -> watched
            Swiping.Share -> SwipeAction(R.string.share, { R.drawable.ic_share }) { video().let { shared.value = Shared(it.title, linkOf(id), it) } }
            Swiping.Channel -> openChannel?.let { open -> SwipeAction(R.string.channel, { R.drawable.ic_people }) { playback.visit(video(), open) } }
            Swiping.Nothing -> null
        }
    }
    return Swipes(places.take(2).filterNotNull(), places.drop(2).filterNotNull())
}

/** Every video can be swiped to both sides and selected. */
@Composable
fun SwipeableVideo(
    id: String,
    selection: Selection<Kept>,
    colours: Colours,
    open: () -> Unit,
    swipes: Swipes? = null,
    video: () -> Kept,
    content: @Composable (picture: Modifier) -> Unit,
) {
    val sides = swipes ?: swipesOf(id, video = video)
    Swipeable(
        sides.left,
        colours,
        open,
        sides.right,
        marked = if (selection.active) id in selection else null,
        mark = { selection.tap(id) },
        content = content,
    )
}

fun Playback.queueing(videos: () -> List<Kept>) = listOf(
    SwipeAction(R.string.next, { R.drawable.ic_first }) { queueNext(videos()) },
    SwipeAction(R.string.last, { R.drawable.ic_last }) { queueLast(videos()) },
)

/** What a bar offers for the selected videos. */
@Composable
fun <T> Selection<T>.actions(loads: Boolean = true, kept: (T) -> Kept): List<SwipeAction> {
    val videos = { chosen.map(kept).distinctBy(Kept::video) }
    val mine = LocalMyLists.current
    val list = SwipeAction(R.string.list, { R.drawable.ic_folder }) {
        val chosen = videos()
        mine.ask(chosen.map(Kept::video)) { chosen }
    }
    val download = LocalDownloads.current.loading(videos).takeIf { loads }
    return LocalPlayback.current.queueing(videos) + listOfNotNull(list, download) + LocalWatched.current.marking(videos)
}

fun Modifier.marked(marked: Boolean?) = if (marked == null) this else drawWithContent {
    drawContent()
    val radius = 12.dp.toPx()
    val middle = Offset(8.dp.toPx() + radius, 8.dp.toPx() + radius)
    if (marked) drawRoundRect(Color(0x99000000), cornerRadius = CornerRadius(radius)) else drawCircle(Color(0x66000000), radius, middle)
    mark(marked, radius, middle, dark)
}

/** An empty ring, or a full one with a check. */
private fun DrawScope.mark(marked: Boolean, radius: Float, middle: Offset, colours: Colours) {
    if (!marked) return drawCircle(colours.text, radius - line.toPx() / 2, middle, style = Stroke(line.toPx()))
    drawCircle(colours.text, radius, middle)
    val check = Path().apply {
        moveTo(middle.x - radius * 0.42f, middle.y + radius * 0.02f)
        relativeLineTo(radius * 0.3f, radius * 0.3f)
        relativeLineTo(radius * 0.56f, -radius * 0.56f)
    }
    drawPath(check, colours.background, style = Stroke(line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Takes the place of what else stands at the top, where there is such a thing as all of them. */
@Composable
fun SelectedHead(selection: Selection<*>, colours: Colours, modifier: Modifier = Modifier) = Row(
    Modifier
        .drawWithCache {
            val brush = Brush.verticalGradient(0f to colours.background, 0.85f to colours.background, 1f to colours.background.copy(alpha = 0f))
            onDrawBehind { drawRect(brush) }
        }
        .then(modifier).fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    BasicText(stringResource(R.string.number_selected, selection.chosen.size), Modifier.semantics { heading() }, titleType.copy(colours.text), maxLines = 1)
    duration(selection.length)?.let { BasicText(it, style = metaType.copy(colours.secondary), maxLines = 1) }
    Spacer(Modifier.weight(1f))
    val complete = selection.complete
    Row(
        Modifier.toggleable(complete, role = Role.Checkbox) { if (it) selection.all() else selection.end() }.height(48.dp).padding(start = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        BasicText(stringResource(R.string.all), style = buttonType.copy(colours.text), maxLines = 1)
        Spacer(Modifier.size(24.dp).drawBehind { mark(complete, size.width / 2, center, colours) })
    }
}

/** Shows [pill] unless something is selected. The selection stays, unless one of the [actions] takes the selected away. */
@Composable
fun Selecting(selection: Selection<*>, actions: List<SwipeAction>, colours: Colours, pill: @Composable () -> Unit) =
    Crossfade(selection.active, animationSpec = tween(150)) { active ->
        if (!active) return@Crossfade pill()
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            actions.forEach {
                Box(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = it.run), Alignment.Center) {
                    val label = stringResource(it.label)
                    if (it.share == null) Icon(it.icon(), label, colours.text)
                    else Spacer(Modifier.size(20.dp).semantics { contentDescription = label }.drawBehind { ring(it.share(), colours) })
                }
            }
        }
    }
