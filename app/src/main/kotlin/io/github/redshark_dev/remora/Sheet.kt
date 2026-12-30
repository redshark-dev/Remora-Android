package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.offset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Page { Description, Chapters, Video }

/** Follows the finger once its content has reached the top. */
class Sheet(private val scope: CoroutineScope, opened: Boolean = false, private val whole: Boolean = false) : NestedScrollConnection {
    var open by mutableStateOf(opened)
        private set
    var page by mutableStateOf(Page.Description)
        private set

    /** Slides in from the right instead of from below. */
    var beside by mutableStateOf(false)
        private set
    var extent = 0

    /** How far it can be pulled up beyond its own height. */
    var above by mutableIntStateOf(0)

    /** 1 is closed, 0 open, and below that it is pulled up. */
    var hidden by mutableFloatStateOf(if (opened) 0f else 1f)
        private set
    val visible by derivedStateOf { open || hidden < 1 }
    private val top get() = if (above == 0 || beside) 0f else -above.toFloat() / extent

    /** 1 is a page of its own up to the top of the screen, 0 a sheet. */
    val full by derivedStateOf { if (whole) 1f else if (above == 0) 0f else (hidden / top).coerceIn(0f, 1f) }
    private var up by mutableStateOf(false)

    /** Its head scrolls the rows, for there is nothing left to pull up. Holds for a whole gesture. */
    val risen get() = whole || beside || up
    private var settling: Job? = null

    /** Whoever scrolls back to the start and goes too far does not mean to close the sheet. */
    private var scrolled = false

    fun show(page: Page = this.page, beside: Boolean = false) {
        this.page = page
        // One that is open below fullscreen comes in anew.
        if (this.beside != beside) hidden = 1f
        this.beside = beside
        settle(0f)
    }

    fun close() = settle(1f)

    private fun settle(to: Float, speed: Float = 0f) {
        open = to < 1
        up = to < 0
        settling?.cancel()
        settling = scope.launch {
            // The frame that lays out a new sheet takes long, and a slide that already runs would skip its start.
            if (hidden == 1f) withFrameNanos {}
            animate(hidden, to, speed, spring(stiffness = 400f, visibilityThreshold = 0.001f)) { it, _ -> hidden = it.coerceIn(top, 1f) }
        }
    }

    /** Comes up with the finger, from being closed. */
    fun grab() {
        beside = false
        open = true
    }

    fun drag(by: Float): Float {
        settling?.cancel()
        if (extent == 0) return 0f
        val before = hidden
        val after = before + by / extent
        hidden = after.coerceIn(top, 1f)
        // Worked out from the places, it would be off by a rounding error, and what lies inside would move by that.
        return if (hidden == after) by else (hidden - before) * extent
    }

    fun release(velocity: Float) {
        if (extent == 0) return settle(0f)
        val speed = velocity / extent
        val aim = hidden + speed * 0.2f
        settle(listOf(0f, top, 1f).minBy { abs(it - aim) }, speed)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource) =
        if (source == NestedScrollSource.UserInput && hidden != 0f && hidden != top) pull(available) else Offset.Zero

    private fun pull(by: Offset) = if (beside) Offset(drag(by.x), 0f) else Offset(0f, drag(by.y))

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if ((if (beside) consumed.x else consumed.y) != 0f) scrolled = true
        return if (scrolled) Offset.Zero else pull(available)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        scrolled = false
        if (hidden == 0f || hidden == top) return Velocity.Zero
        release(if (beside) available.x else available.y)
        return available
    }
}

/** Moves [page] to the side with the finger. */
@Composable
fun Modifier.slides(page: () -> Sheet?) = draggable(rememberDraggableState { page()?.drag(it) }, Orientation.Horizontal, onDragStopped = { page()?.release(it) })

/** With a bar of its own at the bottom. */
@Composable
fun SheetFrame(sheet: Sheet, name: String, bottom: Dp, modifier: Modifier, pill: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.(bottom: Dp) -> Unit) =
    SheetFrame(sheet, name, modifier, onSheet, { Bar(onSheet, if (sheet.beside) R.drawable.ic_ahead else R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(bottom = bottom), pill = pill) }) { content(bottom + underBar()) }

@Composable
fun SheetFrame(sheet: Sheet, name: String, modifier: Modifier, colours: Colours, bar: @Composable BoxScope.() -> Unit = {}, above: Dp = 0.dp, status: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val moved = if (sheet.beside) {
        Modifier
            .onSizeChanged { sheet.extent = it.width }
            .graphicsLayer { translationX = sheet.hidden * size.width }
            .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
            .background(colours.background)
            .slides { sheet }
            .nestedScroll(sheet)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Right))
    } else {
        Modifier
            .fillMaxWidth()
            .onSizeChanged { sheet.extent = it.height }
            .layout { measurable, constraints ->
                sheet.above = above.roundToPx()
                val up = (-sheet.hidden * sheet.extent).roundToInt().coerceAtLeast(0)
                val placed = measurable.measure(constraints.offset(vertical = up))
                layout(placed.width, placed.height - up) { placed.place(0, -up) }
            }
            .graphicsLayer { translationY = sheet.hidden.coerceAtLeast(0f) * size.height }
            .drawBehind {
                val radius = 16.dp.toPx() * (1 - sheet.full)
                drawRoundRect(colours.background, size = size.copy(height = size.height + radius), cornerRadius = CornerRadius(radius))
            }
            .nestedScroll(sheet)
            .scrollable(rememberScrollableState { 0f }, Orientation.Vertical)
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(sheet.open) { if (!sheet.open) focus.clearFocus() }
    Box(modifier.then(moved).semantics { paneTitle = name }) {
        Column {
            if (!sheet.beside) Spacer(
                Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, lerp(12.dp, status, sheet.full).roundToPx()))
                    layout(placed.width, placed.height) { placed.place(0, 0) }
                }.drawBehind {
                    val handle = Size(36.dp.toPx(), 4.dp.toPx())
                    drawRoundRect(colours.chosen, Offset((size.width - handle.width) / 2, 8.dp.toPx()), handle, CornerRadius(handle.height / 2), alpha = 1 - sheet.full)
                },
            )
            content()
        }
        bar()
    }
}
