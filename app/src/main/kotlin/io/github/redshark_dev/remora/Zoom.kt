package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val MOST = 4f

/** How much further 2 fingers go until the picture leaves the full screen. */
private const val STICKS = 1.15f

/**
 * Where a video lies in the `room` of fullscreen. The level is 0 for the whole video and 1 where it fills the room,
 * whatever the shapes of both are, and above 1 it is the scale on top of that.
 */
class Frame(private val room: Size, ratio: Float, private val bars: Float) {
    private val whole = fit(room, ratio, bars)
    private val fill = maxOf(room.width / whole.width, room.height / (whole.height * (1 - 2 * bars))).let { if (it < 1.01f) 1f else it }
    private val sticks = if (fill > 1) STICKS else 1f
    private val most = maxOf(MOST, fill)

    fun scale(level: Float) = if (level < 1) lerp(1f, fill, level) else fill * level

    fun level(scale: Float) = when {
        scale <= 1 -> 0f
        scale < fill -> (scale - 1) / (fill - 1)
        else -> scale / fill
    }

    /** The scale for how far the fingers went. */
    fun snap(way: Float) = if (way <= fill) way.coerceAtLeast(1f) else (way / sticks).coerceIn(fill, most)

    fun way(scale: Float) = if (scale > fill) scale * sticks else scale

    fun within(way: Float) = way.coerceIn(1f, most * sticks)

    /** As much of the `offset` as leaves no room empty. */
    fun hold(level: Float, offset: Offset): Offset {
        val scale = scale(level)
        val x = ((whole.width * scale - room.width) / 2).coerceAtLeast(0f)
        val y = ((whole.height * (1 - 2 * bars) * scale - room.height) / 2).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    fun at(level: Float, offset: Offset): Rect {
        val size = whole.size * scale(level)
        return Rect(whole.center + hold(level, offset) - Offset(size.width / 2, size.height / 2), size)
    }

    /** The offset that keeps what was below the fingers at `focus` below them. */
    fun follow(from: Float, to: Float, offset: Offset, focus: Offset, pan: Offset): Offset {
        val centre = whole.center + hold(from, offset)
        return hold(to, focus + pan + (centre - focus) * (scale(to) / scale(from)) - whole.center)
    }
}

class Zoom(private val scope: CoroutineScope) {
    var level by mutableFloatStateOf(0f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** Whether its note shows. */
    var on by mutableStateOf(false)
        private set

    /** Whether 2 fingers are down. */
    var held = false
        private set
    private var scale by mutableFloatStateOf(1f)
    private var way = 1f
    private var settling: Job? = null

    val free by derivedStateOf { level > 1 }
    val note by derivedStateOf { if (level == 1f) null else "${(scale * 10).roundToInt() / 10f}×" }

    fun grab() {
        held = true
    }

    fun begin(frame: Frame) {
        settling?.cancel()
        scale = frame.scale(level)
        way = frame.way(scale)
        on = true
    }

    /** Whether that made it fill the screen. */
    fun pinch(frame: Frame, by: Float, focus: Offset, pan: Offset): Boolean {
        way = frame.within(way * by)
        val before = level
        scale = frame.snap(way)
        level = frame.level(scale)
        offset = frame.follow(before, level, offset, focus, pan)
        return level == 1f && before != 1f
    }

    fun move(frame: Frame, by: Offset) {
        offset = frame.hold(level, offset + by)
    }

    fun release(frame: Frame, onFill: () -> Unit) {
        held = false
        if (!on) return
        if (free) {
            on = false
            return
        }
        val from = level
        val to = if (from < 0.5f) 0f else 1f
        val moved = offset
        settling = scope.launch {
            animate(0f, 1f, animationSpec = spring(stiffness = 600f, visibilityThreshold = 0.005f)) { share, _ ->
                level = lerp(from, to, share)
                offset = lerp(moved, Offset.Zero, share)
                scale = frame.scale(level)
            }
            if (from != to && to == 1f) onFill()
            on = false
        }
    }

    fun reset() {
        settling?.cancel()
        on = false
        level = 0f
        offset = Offset.Zero
    }
}

/** 2 fingers go before everything below, 1 finger takes what nothing below wants. */
fun Modifier.zooms(zoom: Zoom, ready: () -> Boolean, frame: (Size) -> Frame, onBegin: () -> Unit, onFill: () -> Unit) = pointerInput(zoom) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
        var spread = 1f
        var way = Offset.Zero
        var begun = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!ready()) break
                val fingers = event.changes.count { it.pressed }
                if (fingers > 1) zoom.grab()
                if (zoom.held) {
                    val by = event.calculateZoom()
                    val pan = event.calculatePan()
                    if (begun) {
                        // Unspecified once no finger is left.
                        val focus = event.calculateCentroid(useCurrent = false)
                        if (focus.isSpecified && (fingers > 1 || zoom.free) && zoom.pinch(frame(size.toSize()), by, focus, pan)) onFill()
                    } else if (fingers > 1) {
                        spread *= by
                        way += pan
                        if (abs(1 - spread) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop || zoom.free && way.getDistance() > viewConfiguration.touchSlop) {
                            begun = true
                            zoom.begin(frame(size.toSize()))
                            onBegin()
                        }
                    }
                    event.changes.forEach { it.consume() }
                } else if (zoom.free) {
                    val finger = awaitPointerEvent().changes.first()
                    if (finger.isConsumed) break
                    way += finger.positionChange()
                    if (way.getDistance() > viewConfiguration.touchSlop) {
                        zoom.move(frame(size.toSize()), finger.positionChange())
                        finger.consume()
                    }
                }
            } while (event.changes.any { it.pressed })
        } finally {
            if (zoom.held) zoom.release(frame(size.toSize()), onFill)
        }
    }
}

@Composable
fun BoxScope.ZoomNote(zoom: Zoom) = TopNote(zoom.on) { BasicText(zoom.note ?: stringResource(R.string.fill), style = videoNoteStyle) }
