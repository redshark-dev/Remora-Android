package io.github.redshark_dev.remora

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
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

/** Lets a handle carry a video of [editing] through the list. */
class Carry(private val state: LazyGridState, private val scope: CoroutineScope, private val editing: Editing, private val tick: () -> Unit, private val drop: () -> Unit) {
    var video by mutableStateOf<String?>(null)
        private set
    private var at by mutableStateOf(Offset.Zero)
    private var job: Job? = null

    private fun item() = state.layoutInfo.visibleItemsInfo.find { it.key == video }

    /** How far it is from its place in the list. */
    fun shift() = item()?.let { at - it.offset.toOffset() } ?: Offset.Zero

    fun take(video: String) {
        closeSwipe()
        job?.cancel()
        this.video = video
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
        val video = video ?: return
        val nearest = state.layoutInfo.visibleItemsInfo
            .filter { item -> editing.videos.any { it.video == item.key } }
            .minByOrNull { (it.offset.toOffset() - at).getDistanceSquared() } ?: return
        if (nearest.key == video) return
        // Otherwise the list follows its first video to the new place.
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        editing.move(video, nearest.key as String)
        tick()
    }

    fun release() {
        drop()
        job?.cancel()
        job = scope.launch {
            item()?.let { animate(Offset.VectorConverter, at, it.offset.toOffset(), animationSpec = spring(stiffness = 700f)) { now, _ -> at = now } }
            video = null
        }
    }
}

@Composable
fun NameField(name: TextFieldState, colours: Colours) {
    val focus = LocalFocusManager.current
    Box(Modifier.padding(bottom = 4.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).ground { colours.fill }) {
        SearchField(name, colours, {}, name = true) { focus.clearFocus() }
    }
}

@Composable
fun LazyGridItemScope.EditedVideo(video: Kept, editing: Editing, carry: Carry, colours: Colours, moved: () -> Unit, mark: (Boolean) -> Unit) {
    val held = carry.video == video.video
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
            if (video.gone) listOf(SwipeAction(R.string.bring_back, { R.drawable.ic_undo }) { mark(false) }) else emptyList(),
            colours,
            { if (video.gone) mark(false) },
            if (video.gone) emptyList() else listOf(SwipeAction(R.string.remove, { R.drawable.ic_close }) { mark(true) }),
            spoken = if (video.gone) emptyList() else listOf(-1 to R.string.move_up, 1 to R.string.move_down).mapNotNull { (by, label) ->
                editing.next(video.video, by)?.let { to ->
                    SwipeAction(label, { R.drawable.ic_handle }) {
                        editing.move(video.video, to)
                        moved()
                    }
                }
            },
        ) {
            val result = video.result()
            CompactRow(if (video.gone) result else result.copy(age = null), colours, video.gone, Modifier.width(100.dp)) {
                if (!video.gone) Box(
                    Modifier.size(48.dp).pointerInput(carry, video.video) {
                        detectDragGestures({ carry.take(video.video) }, carry::release, carry::release) { change, by ->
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
