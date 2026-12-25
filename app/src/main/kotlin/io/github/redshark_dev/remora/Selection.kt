package io.github.redshark_dev.remora

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Some of [shown] that a place shows, in the order they stand there. */
class Selection<T>(private val key: (T) -> Any, private val seconds: (T) -> Long, private val shown: () -> List<T>) {
    private var keys by mutableStateOf(emptySet<Any>())

    /** Then [keys] are left out, and what has yet to load is in. */
    var whole by mutableStateOf(false)
        private set
    val chosen by derivedStateOf { if (keys.isEmpty() && !whole) emptyList() else shown().filter { key(it) in this } }
    val active get() = chosen.isNotEmpty()
    val length get() = chosen.sumOf(seconds)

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
fun selection(all: () -> List<Kept>) = Selection(Kept::video, Kept::seconds) { all().distinctBy(Kept::video) }

/** Every video can be swiped to both sides and selected. */
@Composable
fun SwipeableVideo(
    id: String,
    selection: Selection<Kept>,
    colours: Colours,
    open: () -> Unit,
    picture: Float? = null,
    left: List<SwipeAction>? = null,
    video: () -> Kept,
    content: @Composable (picture: Modifier) -> Unit,
) = Swipeable(
    left ?: LocalMyLists.current.actions(id, video = video),
    colours,
    open,
    LocalPlayback.current.queueing { listOf(video()) },
    picture,
    marked = if (selection.active) id in selection else null,
    mark = { selection.tap(id) },
    content = content,
)

fun Playback.queueing(videos: () -> List<Kept>) = listOf(
    SwipeAction(R.string.next, { R.drawable.ic_first }) { queueNext(videos()) },
    SwipeAction(R.string.last, { R.drawable.ic_last }) { queueLast(videos()) },
)

/** What a bar offers for the selected videos. */
@Composable
fun Selection<Kept>.actions(): List<SwipeAction> {
    val mine = LocalMyLists.current
    return LocalPlayback.current.queueing { chosen } + SwipeAction(R.string.list, { R.drawable.ic_folder }) {
        val videos = chosen
        mine.ask(videos.map(Kept::video)) { videos }
    }
}

fun Modifier.marked(marked: Boolean?) = if (marked == null) this else drawWithContent {
    drawContent()
    val radius = 12.dp.toPx()
    val middle = Offset(8.dp.toPx() + radius, 8.dp.toPx() + radius)
    if (marked) {
        drawRoundRect(Color(0x99000000), cornerRadius = CornerRadius(radius))
        drawCircle(Color.White, radius, middle)
        val check = Path().apply {
            moveTo(middle.x - radius * 0.42f, middle.y + radius * 0.02f)
            relativeLineTo(radius * 0.3f, radius * 0.3f)
            relativeLineTo(radius * 0.54f, -radius * 0.58f)
        }
        drawPath(check, Color.Black, style = Stroke(line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    } else {
        drawCircle(Color(0x66000000), radius, middle)
        drawCircle(Color.White, radius - line.toPx() / 2, middle, style = Stroke(line.toPx()))
    }
}

/** Takes the place of what else stands at the top. Without an [end] there is nothing such as "All". */
@Composable
fun SelectedHead(selection: Selection<*>, colours: Colours, end: Boolean, modifier: Modifier = Modifier) = Row(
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
    if (end) Box(Modifier.clickable(role = Role.Button, onClick = selection::all).height(48.dp).padding(start = 16.dp), Alignment.Center) {
        BasicText(stringResource(R.string.all), style = buttonType.copy(colours.text), maxLines = 1)
    }
}

/** Shows [pill] unless something is selected. Every one of the [actions] ends that. */
@Composable
fun Selecting(selection: Selection<*>, actions: List<SwipeAction>, colours: Colours, pill: @Composable () -> Unit) =
    Crossfade(selection.active, animationSpec = tween(150)) { active ->
        if (!active) return@Crossfade pill()
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            actions.forEach { action ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) {
                        action.run()
                        selection.end()
                    },
                    Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    Icon(action.icon(), null, colours.text)
                    BasicText(stringResource(action.label), style = labelType.copy(colours.text, fontWeight = buttonType.fontWeight), softWrap = false, maxLines = 1)
                }
            }
        }
    }
