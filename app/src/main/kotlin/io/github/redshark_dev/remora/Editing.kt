package io.github.redshark_dev.remora

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** An own list while it is edited, in "My order". What is removed stays in it until the end. */
class Editing(name: String, videos: List<Kept>) {
    val name = TextFieldState(name)
    val videos = videos.arranged(ListOrder.Mine).toMutableStateList()
    var moved = false
        private set

    private fun at(video: String) = videos.indexOfFirst { it.video == video }

    /** To the place of the video [to]. */
    fun move(video: String, to: String) {
        moved = true
        videos.add(at(to), videos.removeAt(at(video)))
    }

    /** The one it changes places with [by] steps further, not counting the removed ones. */
    fun next(video: String, by: Int): String? {
        val there = videos.filterNot { it.gone }
        return there.getOrNull(there.indexOfFirst { it.video == video } + by)?.video
    }

    fun mark(video: String, gone: Boolean) {
        val at = at(video)
        videos[at] = videos[at].copy(gone = gone)
    }
}

private const val AUTOSCROLL = 0.12f

/** Lets a handle carry a row through the list, past those that can move too. */
class Carry(private val state: LazyGridState, private val scope: CoroutineScope, private val moves: (Any) -> Boolean, private val move: (Any, Any) -> Unit, private val tick: () -> Unit, private val drop: () -> Unit = {}) {
    var held by mutableStateOf<Any?>(null)
        private set
    private var at by mutableStateOf(Offset.Zero)
    private var job: Job? = null

    private fun item() = state.layoutInfo.visibleItemsInfo.find { it.key == held }

    /** How far it is from its place in the list. */
    fun shift() = item()?.let { at - it.offset.toOffset() } ?: Offset.Zero

    fun take(key: Any) {
        closeSwipe()
        job?.cancel()
        held = key
        at = item()?.offset?.toOffset() ?: return
        job = scope.launch {
            while (true) {
                withFrameNanos {}
                val height = item()?.size?.height ?: continue
                val room = state.layoutInfo.viewportEndOffset - state.layoutInfo.afterContentPadding - height
                val beyond = if (at.y < 0) at.y else (at.y - room).coerceAtLeast(0f)
                if (beyond != 0f && state.dispatchRawDelta(beyond * AUTOSCROLL) != 0f) settle()
            }
        }
    }

    fun drag(by: Offset) {
        at += if (state.layoutInfo.maxSpan > 1) by else by.copy(x = 0f)
        settle()
    }

    /** Takes the place it is nearest to. */
    private fun settle() {
        val held = held ?: return
        val nearest = state.layoutInfo.visibleItemsInfo
            .filter { moves(it.key) }
            .minByOrNull { (it.offset.toOffset() - at).getDistanceSquared() } ?: return
        if (nearest.key == held) return
        // Otherwise the list follows its first video to the new place.
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        move(held, nearest.key)
        tick()
    }

    fun release() {
        drop()
        job?.cancel()
        job = scope.launch {
            item()?.let { animate(Offset.VectorConverter, at, it.offset.toOffset(), animationSpec = spring(stiffness = 700f)) { now, _ -> at = now } }
            held = null
        }
    }
}

@Composable
fun NameField(name: TextFieldState, colours: Colours) {
    val focus = LocalFocusManager.current
    val style = nameType.copy(colours.text)
    EndsWithKeyboard()
    BasicTextField(
        name,
        textStyle = style,
        keyboardOptions = nameKeyboard,
        onKeyboardAction = { focus.clearFocus() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colours.text),
        decorator = { input ->
            Box(Modifier.height(48.dp), Alignment.CenterStart) {
                Box(
                    Modifier.drawBehind {
                        val below = size.height + 4.dp.toPx()
                        drawLine(colours.secondary, Offset(0f, below), Offset(size.width, below), 1.75.dp.toPx(), StrokeCap.Round)
                    },
                ) {
                    if (name.text.isEmpty()) BasicText(stringResource(R.string.name), style = style.copy(colours.secondary))
                    input()
                }
            }
        },
    )
}

@Composable
fun LazyGridItemScope.MovableVideo(
    key: Any,
    video: SearchResult,
    gone: Boolean,
    carry: Carry,
    colours: Colours,
    step: (by: Int) -> (() -> Unit)?,
    width: Dp = 100.dp,
    marked: Boolean? = null,
    select: (() -> Unit)? = null,
    open: () -> Unit = {},
    left: List<SwipeAction> = emptyList(),
    alone: Boolean = false,
    title: TextStyle = bodyType,
    cross: Boolean = false,
    mark: (Boolean) -> Unit,
) {
    val held = carry.held == key
    Box(
        if (held) Modifier.zIndex(1f).graphicsLayer {
            val shift = carry.shift()
            translationX = shift.x
            translationY = shift.y
        }.drawBehind {
            val around = 8.dp.toPx()
            drawRoundRect(colours.fill, Offset(-around, -around), Size(size.width + 2 * around, size.height + 2 * around), CornerRadius(12.dp.toPx()))
        } else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
    ) {
        Swipeable(
            if (gone) listOf(SwipeAction(R.string.bring_back, { R.drawable.ic_undo }) { mark(false) }) else left,
            colours,
            { if (gone) mark(false) else open() },
            if (gone) emptyList() else listOf(SwipeAction(R.string.remove, { R.drawable.ic_close }) { mark(true) }),
            spoken = if (gone) emptyList() else listOf(-1 to R.string.move_up, 1 to R.string.move_down).mapNotNull { (by, label) ->
                step(by)?.let { SwipeAction(label, { R.drawable.ic_handle }, it) }
            },
            alone = alone,
            marked = marked.takeUnless { gone },
            mark = select.takeUnless { gone },
        ) { picture ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (cross) Box(Modifier.clickable(role = Role.Button) { mark(!gone) }.size(36.dp, 48.dp), Alignment.CenterStart) {
                    Icon(if (gone) R.drawable.ic_undo else R.drawable.ic_close, stringResource(if (gone) R.string.bring_back else R.string.remove), colours.secondary)
                }
                CompactRow(video.copy(age = null), colours, gone, picture.width(width), title) {
                    if (gone) Spacer(Modifier.width(48.dp)) else Box(
                        Modifier.size(48.dp).pointerInput(carry, key) {
                            detectDragGestures({ carry.take(key) }, carry::release, carry::release) { change, by ->
                                change.consume()
                                carry.drag(by)
                            }
                        },
                        Alignment.CenterEnd,
                    ) { Icon(R.drawable.ic_handle, null, colours.secondary) }
                }
            }
        }
    }
}
