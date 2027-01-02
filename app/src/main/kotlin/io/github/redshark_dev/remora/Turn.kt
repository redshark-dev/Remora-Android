package io.github.redshark_dev.remora

import android.view.SurfaceView
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Moves from Short to Short with the finger. */
class Turn(private val playback: Playback, private val height: Float, private val density: Float) {
    /** How far the open Short is from its place. */
    var offset by mutableFloatStateOf(0f)
        private set

    private fun leads(offset: Float) = (if (offset < 0) playback.after else playback.before) != null

    val drag = DraggableState {
        val to = offset + it
        offset = (if (leads(to)) to else offset + it / 2).coerceIn(-height, height)
    }

    /** The next Short plays from here on, while it still comes to its place. */
    suspend fun release(velocity: Float) = drag.drag {
        val up = if (offset == 0f) velocity < 0 else offset < 0
        val towards = if (up) -velocity else velocity
        if (flips(abs(offset) / height, towards / density)) {
            val goes = leads(if (up) -1f else 1f)
            // Without a neighbour it says why, if loading failed.
            if (up) playback.next() else playback.previous()
            if (goes) offset += if (up) height else -height
        }
        AnimationState(offset, velocity).animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium, 4f)) { offset = value }
    }
}

/** The open Short and those beside it, each under a shape until its first picture is there. */
@Composable
fun Scenes(playback: Playback, turn: Turn, height: Float, awake: Boolean, place: (Scene) -> Rect) {
    for (scene in playback.scenes) key(scene) {
        AndroidView(
            { SurfaceView(it).also(scene.player::setVideoSurfaceView) },
            Modifier.graphicsLayer {
                // One that waits for nothing keeps its surface out of sight.
                val at = if (scene === playback.scene) 0 else listOf(playback.before?.id, null, playback.after?.id).indexOf(scene.waiting ?: "") - 1
                translationY = if (at < -1) 2 * height else (turn.offset + at * height).roundToInt().toFloat()
            }.layout { measurable, constraints ->
                val room = place(scene).roundToIntRect()
                val placed = measurable.measure(Constraints.fixed(room.width, room.height))
                layout(constraints.maxWidth, constraints.maxHeight) { placed.place(room.left, room.top) }
            },
            onRelease = scene.player::clearVideoSurfaceView,
        ) { it.keepScreenOn = awake }
    }
    for (at in -1..1) key(at) {
        val bare by remember(playback, turn) {
            derivedStateOf {
                when (at) {
                    0 -> !playback.framed || playback.soundOnly
                    else -> (if (at < 0) playback.before else playback.after)?.takeIf { turn.offset * at < 0 }?.let { beside -> playback.scenes.none { it.waiting == beside.id && it.framed } } ?: false
                }
            }
        }
        if (bare) Box(Modifier.offset { IntOffset(0, (turn.offset + at * height).roundToInt()) }.fillMaxSize().background(Color.Black)) {
            if (at != 0 || !playback.stopped && !playback.soundOnly) {
                val light = remember { Light(true) }
                val seen = LocalSeen.current
                LaunchedEffect(light) { light.shine(seen) }
                Box(Modifier.fillMaxSize().shape(light, dark, 0.dp))
            }
        }
    }
}
