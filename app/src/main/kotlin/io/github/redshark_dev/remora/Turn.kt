package io.github.redshark_dev.remora

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.IntOffset
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.roundToInt

/** Moves from Short to Short with the finger. Only 1 video has a surface, the others show their picture. */
class Turn(private val playback: Playback, private val height: Float, private val density: Float) {
    /** How far the open Short is from its place. */
    var offset by mutableFloatStateOf(0f)
        private set

    private fun leads(offset: Float) = (if (offset < 0) playback.after else playback.before) != null

    val drag = DraggableState {
        val to = offset + it
        offset = (if (leads(to)) to else offset + it / 2).coerceIn(-height, height)
    }

    suspend fun release(velocity: Float) = drag.drag {
        val up = if (offset == 0f) velocity < 0 else offset < 0
        val towards = if (up) -velocity else velocity
        val turns = flips(abs(offset) / height, towards / density)
        val goes = turns && leads(if (up) -1f else 1f)
        val turn = { if (up) playback.next() else playback.previous() }
        // Without a neighbour it says why, if loading failed.
        if (turns && !goes) turn()
        val way = if (!goes) 0f else if (up) -height else height
        var turned = false
        AnimationState(offset, velocity).animateTo(way, spring(stiffness = 500f, visibilityThreshold = 0.5f)) {
            if (goes && !turned && abs(value) >= 0.9f * height) {
                turned = true
                turn()
            }
            offset = if (turned) value - way else value
        }
    }
}

/** The open Short lies under its picture until the first frame is there. */
@Composable
fun Pictures(playback: Playback, turn: Turn, height: Float, covered: () -> Boolean, place: (Size, Float) -> Size) {
    val scale = object : ContentScale {
        override fun computeScaleFactor(srcSize: Size, dstSize: Size) =
            place(dstSize, srcSize.width / srcSize.height).let { ScaleFactor(it.width / srcSize.width, it.height / srcSize.height) }
    }
    for ((id, at) in listOf(playback.before?.id to -1, playback.short?.video to 0, playback.after?.id to 1)) if (id != null) key(id) {
        Box(
            Modifier
                .offset { IntOffset(0, (turn.offset + at * height).roundToInt()) }
                .graphicsLayer { alpha = if (at != 0 || covered()) 1f else 0f }
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (at != 0 || !playback.stopped) AsyncImage("https://i.ytimg.com/vi/$id/oar2.jpg", null, Modifier.fillMaxSize(), contentScale = scale)
        }
    }
}
