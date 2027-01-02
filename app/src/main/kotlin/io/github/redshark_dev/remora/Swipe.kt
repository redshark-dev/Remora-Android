/*
 * Adapted from Swipeable.kt of Diffusion, commit 8a17b393fdc5109a283834b4eac6cdae5c973c5b.
 * Copyright (C) 2024-2026 Leonhard Weiler, GPL-3.0
 */
package io.github.redshark_dev.remora

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private val SLOT = 58.dp

/** Of a button without another one beside it. It grows with the text, for its label can have 2 words. */
private val LONE = labelType.fontSize * 6.25f
private val CIRCLE = 36.dp

/** What a button that always shows takes from the row. */
val AHEAD = 48.dp
private val ENTRY = 22.dp

/** So much further than the buttons a swipe has to go at least to run the first one. */
private val STRETCH = 44.dp
private const val FULL = 0.58f
private const val OPENS_FROM = 0.42f
private const val TOSS_SECONDS = 0.05f

/** A side without buttons gives way only a little. */
private const val RESISTANCE = 0.15f

/** [icon] is asked for only once the button shows. While it has a [share], the bar draws a ring that fills up instead. */
class SwipeAction(@param:StringRes val label: Int, val icon: @Composable () -> Int, val share: (() -> Float)? = null, val run: () -> Unit)

/** Where something stays that was let go at [offset], having rested at [from]. The buttons are [left] and [right] wide, 0 without any. */
fun restOf(from: Float, offset: Float, velocity: Float, left: Float, right: Float): Float {
    val moved = offset - from + velocity * TOSS_SECONDS
    return when {
        from < 0 -> if (moved < left * OPENS_FROM) -left else 0f
        from > 0 -> if (-moved < right * OPENS_FROM) right else 0f
        offset < 0 && -moved > left * OPENS_FROM -> -left
        offset > 0 && moved > right * OPENS_FROM -> right
        else -> 0f
    }
}

/** How wide so many buttons are together. On something narrow 2 of them leave a part of it to be seen. */
fun Density.slots(buttons: Int, width: Int) = minOf(if (buttons == 1) LONE.toPx() else buttons * SLOT.toPx(), buttons * width * 0.42f)

/** From where letting go runs the first of so many buttons. */
fun Density.fullAt(buttons: Int, width: Int): Float {
    val all = slots(buttons, width)
    return maxOf(all + minOf(STRETCH.toPx(), (width - all) / 2), width * FULL)
}

/** Ends where it arrives: swinging past [at] and back would fill the ring once more. */
suspend fun settle(from: Float, at: Float, velocity: Float, move: (Float) -> Unit) {
    AnimationState(from, velocity.takeIf { it * (at - from) > 0 } ?: 0f).animateTo(at, spring(0.855f, 470f)) {
        val arrived = (at - value) * (at - from) <= 0
        move(if (arrived) at else value)
        if (arrived) cancelAnimation()
    }
}

/** What was taken out and can still be brought back. */
const val FADED = 0.35f

/** Only 1 at a time shows its buttons. */
private var opened: Swipe? = null

fun closeSwipe() {
    opened?.close()
    opened = null
}

/** Pulling the sheet a [list] is in does not move the list, and an open swipe stays. */
@Composable
fun ClosesSwipe(list: LazyGridState) = ClosesSwipe(list) { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }

@Composable
fun ClosesSwipe(list: LazyListState) = ClosesSwipe(list) { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }

@Composable
private fun ClosesSwipe(list: Any, place: () -> Any) = LaunchedEffect(list) { snapshotFlow(place).drop(1).collect { closeSwipe() } }

private class Swipe(private val scope: CoroutineScope, private val density: Density, private val haptics: HapticFeedback) {
    var left = emptyList<SwipeAction>()
    var right = emptyList<SwipeAction>()
    var ahead = false
    var width by mutableIntStateOf(0)
    var offset by mutableFloatStateOf(0f)
        private set

    /** The side whose buttons show: -1 is those that a swipe to the left uncovers. */
    var side by mutableIntStateOf(0)
        private set

    /** Letting go now runs the first one. */
    var full by mutableStateOf(false)
        private set
    var picture: LayoutCoordinates? = null
    private var restedAt = 0f
    private var settling: Job? = null
    val drag = DraggableState(::drag)

    fun actions(side: Float) = if (side < 0) left else right

    /** Where it stays open on this side. */
    private fun rest(side: Float) = if (ahead && side > 0) 0f else density.slots(actions(side).size, width)

    /** A button that always shows counts as uncovered already. */
    private fun uncovered() = abs(offset) + if (ahead && offset > 0) density.slots(right.size, width) else 0f

    /** How far it is from all [buttons] being uncovered to running the first one. */
    fun filled(buttons: Int) = part(uncovered(), density.slots(buttons, width), density.fullAt(buttons, width))

    fun start() {
        settling?.cancel()
        val shown = rest(offset)
        restedAt = if (shown > 0 && abs(offset) >= shown * OPENS_FROM) offset else 0f
        if (opened !== this) closeSwipe()
        opened = this
    }

    private fun drag(by: Float) {
        val next = offset + if (actions(offset + by).isEmpty()) by * RESISTANCE else by
        val room = width.toFloat()
        move(next.coerceIn(if (restedAt > 0) 0f else -room, if (restedAt < 0) 0f else room))
        val buttons = actions(offset).size
        val reached = buttons > 0 && uncovered() >= density.fullAt(buttons, width)
        if (reached == full) return
        full = reached
        haptics.performHapticFeedback(if (reached) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentTick)
    }

    fun stop(velocity: Float) {
        if (full) {
            full = false
            run(actions(offset).first())
        } else settle(restOf(restedAt, offset, velocity, rest(-1f), rest(1f)), velocity)
    }

    fun run(action: SwipeAction) {
        action.run()
        close()
    }

    fun close() = settle(0f)

    private fun move(to: Float) {
        offset = to
        side = sign(to).toInt()
    }

    private fun settle(at: Float, velocity: Float = 0f) {
        settling?.cancel()
        val from = offset
        settling = scope.launch {
            settle(from, at, velocity, ::move)
        }
    }
}

/**
 * A short swipe uncovers the buttons of [left] or [right], a long one runs the first of them.
 * [spoken] ones are only offered by a screen reader.
 * Holding it calls [mark]. While others are [marked] or not, a tap does so too and nothing slides.
 * The button on the [right] can stand [ahead] of the content all the time, and pulling on runs it.
 * With others beside it, it stays where it is and the buttons show in its picture, unless it stands [alone].
 * Something too low for their names is not [named].
 */
@Composable
fun Swipeable(
    left: List<SwipeAction>,
    colours: Colours,
    open: () -> Unit,
    right: List<SwipeAction> = emptyList(),
    spoken: List<SwipeAction> = emptyList(),
    alone: Boolean = false,
    named: Boolean = true,
    ahead: Boolean = false,
    marked: Boolean? = null,
    mark: (() -> Unit)? = null,
    content: @Composable (picture: Modifier) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val window = LocalWindowInfo.current
    val resources = LocalResources.current
    val swipe = remember(density) { Swipe(scope, density, haptics) }
    swipe.left = left
    swipe.right = right
    swipe.ahead = ahead
    val buttons = swipe.side < 0 || swipe.side > 0 && !ahead
    fun stays() = !alone && swipe.width * 2 < window.containerSize.width
    Box(
        Modifier
            .drawWithContent {
                // Its neighbours stay untouched. At the edges of the screen nothing cuts it off.
                if (swipe.side != 0 && size.width < window.containerSize.width - 40.dp.toPx()) clipRect { this@drawWithContent.drawContent() } else drawContent()
            }
            .draggable(swipe.drag, Orientation.Horizontal, marked == null, onDragStarted = { swipe.start() }, onDragStopped = { swipe.stop(it) }),
    ) {
        if (buttons && !stays()) Beside(swipe, named, colours)
        Box(
            Modifier
                .layout { measurable, constraints ->
                    swipe.width = constraints.maxWidth
                    val placed = measurable.measure(constraints.copy(minWidth = 0))
                    layout(constraints.maxWidth, placed.height) {
                        if (swipe.side == 0 || stays()) placed.place(0, 0)
                        else placed.placeWithLayer(0, 0) { translationX = swipe.offset }
                    }
                }
                .semantics {
                    if (marked != null) selected = marked
                    else customActions = (left + right + spoken).map {
                        CustomAccessibilityAction(resources.getString(it.label)) {
                            it.run()
                            true
                        }
                    }
                }
                .combinedClickable(onLongClickLabel = mark?.let { stringResource(R.string.select) }, onLongClick = mark) {
                    if (swipe.side != 0) swipe.close() else if (marked == null) open() else mark?.invoke()
                }
                .fillMaxWidth(),
        ) {
            val picture = Modifier.marked(marked).onPlaced { swipe.picture = it }
            if (ahead) Row(verticalAlignment = Alignment.CenterVertically) {
                Ahead(swipe, right.first(), colours)
                content(picture)
            } else content(picture)
        }
        if (buttons && stays()) Inside(swipe)
    }
}

@Composable
private fun Ahead(swipe: Swipe, action: SwipeAction, colours: Colours) =
    Box(Modifier.clickable(role = Role.Button) { swipe.run(action) }.size(AHEAD), Alignment.CenterStart) {
        Box(Modifier.size(CIRCLE).drawBehind { ring(if (swipe.offset > 0) swipe.filled(1) else 0f, colours) }, Alignment.Center) {
            Icon(action.icon(), stringResource(action.label), colours.text, Modifier.size(20.dp))
        }
    }

@Composable
private fun SwipeButton(@DrawableRes icon: Int?, @StringRes label: Int?, colours: Colours, modifier: Modifier, ground: DrawScope.() -> Unit) =
    Column(modifier, Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Box(Modifier.size(CIRCLE).drawBehind(ground), Alignment.Center) { if (icon != null) Icon(icon, null, colours.text, Modifier.size(20.dp)) }
        if (label != null) BasicText(stringResource(label), style = labelType.copy(colours.secondary), softWrap = false, maxLines = 1)
    }

/** A video that was swiped to one side. Its buttons, those at the 2 [places], open the menu of all actions. */
@Composable
fun SwipedExample(places: IntRange, @StringRes label: Int, colours: Colours) {
    val settings = LocalSettings.current
    val toRight = places.first == 0
    val buttons = @Composable {
        // The first one stands next to the video, as in the lists.
        Row {
            for (place in if (toRight) places.reversed() else places) Box {
                val menu = remember { MutableTransitionState(false) }
                val action = settings.swiping[place]
                SwipeButton(action.icon, action.label, colours, Modifier.clickable(role = Role.DropdownList) { menu.targetState = true }.size(SLOT, 84.dp)) { ring(0f, colours) }
                Choices(menu, Swiping.entries, action, { it.label }, colours, atEnd = !toRight, 72.dp) { settings.swiping = settings.swiping.choosing(place, it) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (toRight) buttons()
        Image(painterResource(R.drawable.example), stringResource(label), Modifier.padding(horizontal = 8.dp).size(148.dp, 84.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        if (!toRight) buttons()
    }
}

/** The first one stays next to what slides and fills its ring, the others disappear meanwhile. */
@Composable
private fun BoxScope.Beside(swipe: Swipe, named: Boolean, colours: Colours) {
    val side = swipe.side
    val actions = swipe.actions(side.toFloat())
    Box(
        Modifier.matchParentSize().clearAndSetSemantics {}.layout { measurable, constraints ->
            val picture = swipe.picture?.size?.takeIf { it.width * 2 > constraints.maxWidth }
            val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, picture?.height ?: constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, 0) }
        },
    ) {
        actions.forEachIndexed { index, action ->
            val first = index == 0
            val fromEdge = actions.lastIndex - index
            SwipeButton(
                action.icon(),
                action.label.takeIf { named },
                colours,
                Modifier
                    .layout { measurable, constraints ->
                        val slot = (slots(actions.size, constraints.maxWidth) / actions.size).roundToInt()
                        val placed = measurable.measure(Constraints.fixed(slot, constraints.maxHeight))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placed.place(if (side < 0) constraints.maxWidth - slot * (fromEdge + 1) else slot * fromEdge, 0)
                        }
                    }
                    .graphicsLayer {
                        val slot = size.width
                        val all = actions.size * slot
                        val uncovered = abs(swipe.offset)
                        val entered = if (fromEdge == 0) part(uncovered, 8.dp.toPx(), slot * 0.72f) else part(uncovered, slot * 0.55f, all * 0.85f)
                        val pulled = if (first) (uncovered - all).coerceAtLeast(0f) else 0f
                        alpha = if (first) entered else entered * (1 - part(uncovered, all, (all + fullAt(actions.size, swipe.width)) / 2))
                        translationX = side * (pulled - (1 - entered) * ENTRY.toPx())
                        scaleX = 0.78f + 0.22f * entered
                        scaleY = scaleX
                    }
                    .clickable(null, null, role = Role.Button) { swipe.run(action) },
            ) { if (first) ring(swipe.filled(actions.size), colours) else drawCircle(colours.chosen) }
        }
    }
}

/** On the picture, which gets darker. The first one moves to its middle, the others disappear meanwhile. */
@Composable
private fun BoxScope.Inside(swipe: Swipe) {
    val side = swipe.side
    val actions = swipe.actions(side.toFloat())
    Box(
        Modifier
            .matchParentSize()
            .clearAndSetSemantics {}
            .layout { measurable, constraints ->
                val picture = swipe.picture?.takeIf { it.isAttached }
                val placed = measurable.measure(picture?.size?.run { Constraints.fixed(width, height) } ?: constraints)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placed.place(picture?.let { coordinates?.localPositionOf(it) }?.round() ?: IntOffset.Zero)
                }
            }
            .drawBehind {
                val shown = part(abs(swipe.offset), 0f, slots(actions.size, swipe.width))
                drawRoundRect(Color.Black, cornerRadius = CornerRadius(12.dp.toPx()), alpha = 0.67f * shown)
            },
        Alignment.Center,
    ) {
        actions.forEachIndexed { index, action ->
            val first = index == 0
            Box(
                Modifier
                    .graphicsLayer {
                        val filled = swipe.filled(actions.size)
                        val entered = part(abs(swipe.offset), 8.dp.toPx(), slots(actions.size, swipe.width))
                        val place = side * ((actions.size - 1) / 2f - index) * (CIRCLE + 12.dp).toPx()
                        alpha = if (first) entered else entered * (1 - part(filled, 0f, 0.5f))
                        translationX = if (first) place * (1 - filled) else place
                        scaleX = 0.78f + 0.22f * entered
                        scaleY = scaleX
                    }
                    .size(CIRCLE)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { swipe.run(action) }
                    .drawBehind {
                        drawCircle(if (first && swipe.full) dark.text else dark.chosen)
                        if (first && !swipe.full) ring(swipe.filled(actions.size), dark)
                    },
                Alignment.Center,
            ) { Icon(action.icon(), null, if (first && swipe.full) dark.background else dark.text, Modifier.size(20.dp)) }
        }
    }
}

fun DrawScope.ring(filled: Float, colours: Colours, track: Color = colours.chosen) {
    val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
    inset(stroke.width / 2) {
        drawCircle(track, style = stroke)
        if (filled > 0) drawArc(colours.text, -90f, 360 * filled, useCenter = false, style = stroke)
    }
}

private fun part(at: Float, from: Float, to: Float) = ((at - from) / (to - from)).coerceIn(0f, 1f)
