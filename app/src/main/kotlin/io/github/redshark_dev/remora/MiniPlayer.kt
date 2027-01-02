package io.github.redshark_dev.remora

import android.graphics.Paint
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Moves nothing by more than a pixel, but off the whole ones. */
private const val REHEARSAL = 0.0005f

/** How far the player is on its [way] from the whole screen (0) to the bar above the search (1). */
class Mini(private val playback: Playback, private val scope: CoroutineScope, private val sunk: MutableFloatState) {
    var way by mutableFloatStateOf(if (playback.mini) 1f else 0f)
        private set
    private var held by mutableStateOf(false)
    val small get() = way == 1f && !held
    val large get() = way == 0f && !held

    val rehearses get() = way == REHEARSAL

    /** From the first step on, the card hides the page below the video. */
    val covers get() = !large && !rehearses

    /** What belongs to the large player leaves in the first third, what belongs to the bar comes in the last. */
    val leaving get() = (1 - 3 * way).coerceAtLeast(0f)
    val arriving get() = if (rehearses) 1.01f / 255 else arriving(way)
    val arrives by derivedStateOf { arriving > 0 }

    val lock = Lock()

    /** On a phone held sideways the large player is fullscreen. */
    var sideways = false

    /** How many pixels the picture moves on its way. */
    var reach = { 1f }

    /** How many pixels it sinks behind the bar until it is gone. */
    var depth = 1f
    private var aim = playback.mini
    private var settling: Job? = null

    /** Draws all parts of the way once, too faint, too close to the start or too covered to see. The first drag would else wait for their shaders. */
    suspend fun rehearse() {
        withFrameNanos { if (large) way = REHEARSAL }
        withFrameNanos { if (rehearses) way = 0f }
    }

    fun drag(by: Float) {
        settling?.cancel()
        held = !aim || way < 1f || sunk.floatValue * depth + by <= 0
        sunk.floatValue = if (held) 0f else (sunk.floatValue + by / depth).coerceAtMost(1f)
        if (held) way = (way + by / reach()).coerceIn(0f, 1f)
    }

    /** `velocity` in px/s, `density` in px per dp. */
    fun release(velocity: Float, density: Float) {
        if (sunk.floatValue > 0) return sink(flips(sunk.floatValue, velocity / density), velocity / depth)
        val forward = if (aim) -velocity else velocity
        settle(aim != flips(if (aim) 1 - way else way, forward / density), velocity / reach())
    }

    private fun sink(close: Boolean, speed: Float) {
        settling = scope.launch {
            animate(sunk.floatValue, if (close) 1f else 0f, speed, spring(stiffness = 700f, visibilityThreshold = 0.005f)) { value, _ -> sunk.floatValue = value.coerceIn(0f, 1f) }
            if (close) playback.close()
        }
    }

    /** Opening another video asks for the large player, too. */
    fun follow() {
        if (aim != playback.mini) settle(playback.mini)
    }

    fun settle(small: Boolean, speed: Float = 0f) {
        aim = small
        held = false
        sunk.floatValue = 0f
        if (sideways) playback.mini = small
        settling?.cancel()
        settling = scope.launch {
            animate(way, if (small) 1f else 0f, speed, spring(stiffness = 400f, visibilityThreshold = 0.0005f)) { value, _ -> way = value.coerceIn(0f, 1f) }
            // Everything that depends on it is composed again, which would cost a frame in the middle of the way.
            playback.mini = small
        }
    }
}

/** How far the text of a bar is there while the video is on its [way]. */
fun arriving(way: Float) = (3 * way - 2).coerceAtLeast(0f)

/** Makes the player small once the list in it stands at its start. */
class Shrinks(private val mini: Mini, private val density: Float) : NestedScrollConnection {
    /** Whoever scrolls back to the start and goes too far does not mean to leave the player. */
    private var scrolled = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || mini.large) return Offset.Zero
        mini.drag(available.y)
        return available
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y != 0f) scrolled = true
        if (scrolled || available.y <= 0) return Offset.Zero
        mini.drag(available.y)
        return available
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        scrolled = false
        if (mini.large) return Velocity.Zero
        mini.release(available.y, density)
        return available
    }
}

/** The round shapes of the way, which at its start have no corners yet, and what covers them. */
fun DrawScope.rehearseShapes() {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val corner = 16.dp.toPx()
    val outer = Rect(0.5f, 0.5f, 8 * corner, 8 * corner)
    val inner = outer.deflate(corner).toAndroidRectF()
    drawRoundRect(Color.Black, outer.topLeft, outer.size, CornerRadius(corner))
    for (round in listOf(0f, corner)) drawContext.canvas.nativeCanvas.drawDoubleRoundRect(outer.toAndroidRectF(), round, round, inner, corner, corner, paint)
    // Skia skips whatever lies below 1 rectangle over the whole window.
    val half = Size(size.width, size.height / 2)
    drawRect(Color.Black, size = half)
    drawRect(Color.Black, Offset(0f, half.height), half)
}

/** While it does not [show], it waits outside the window: ready for the next frame, but neither drawn nor touched nor read out. */
fun Modifier.showWhile(show: () -> Boolean) = graphicsLayer { translationX = if (show()) 0f else 10_000f }

/** The text has the room beside the picture at rest, whose right edge is [slot], and moves with its [edge]. What then runs out of the room fades into the [fill] of the bar. */
@Composable
fun MiniDetails(playback: Playback, running: Boolean, colours: Colours, fill: () -> Color, slot: () -> Float, edge: () -> Float, modifier: Modifier) {
    val close = CustomAccessibilityAction(stringResource(R.string.close)) { playback.close(); true }
    val over = { edge() - slot() }
    val following = playback.following
    Row(modifier.semantics { customActions = listOf(close) }, verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).clipToBounds().drawWithContent {
                drawContent()
                val fade = over().coerceAtMost(32.dp.toPx())
                if (fade < 1f) return@drawWithContent
                // Between 2 pixels it would need another shader.
                val start = (size.width - fade).roundToInt().toFloat()
                val end = fill()
                drawRect(Brush.horizontalGradient(listOf(end.copy(alpha = 0f), end), start, size.width), Offset(start, 0f))
            }.layout { measurable, constraints ->
                val gap = 12.dp.toPx()
                val placed = measurable.measure(Constraints.fixedWidth((constraints.maxWidth - slot() - gap).roundToInt().coerceAtLeast(0)))
                layout(constraints.maxWidth, placed.height) { placed.placeWithLayer(0, 0) { translationX = (edge() + gap).roundToInt().toFloat() } }
            },
        ) {
            val title = textType.copy(colours.text, fontWeight = FontWeight.SemiBold)
            val video = playback.queue.current
            BasicText(following?.video?.title ?: video?.title.orEmpty(), style = title, overflow = TextOverflow.Ellipsis, maxLines = 1)
            val style = timeType.copy(colours.secondary, fontWeight = FontWeight.Normal)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (playback.live && following == null) {
                    LiveDot { colours.secondary }
                    BasicText(stringResource(R.string.live), style = style)
                }
                BasicText(if (following != null) stringResource(R.string.next) else video?.channel.orEmpty(), style = style, overflow = TextOverflow.Ellipsis, maxLines = 1)
            }
        }
        val (icon, label, press) = when {
            playback.stopped -> Triple(R.drawable.ic_retry_small, R.string.try_again, playback::retry)
            following != null -> Triple(R.drawable.ic_pause_small, R.string.cancel, playback::decline)
            running -> Triple(R.drawable.ic_pause_small, R.string.pause, playback::toggle)
            else -> Triple(R.drawable.ic_play_small, R.string.play, playback::toggle)
        }
        Box(Modifier.clickable(role = Role.Button) { press() }.size(48.dp), Alignment.Center) {
            if (following != null) Spacer(Modifier.size(32.dp).drawBehind { countdown(colours.text, following.left) })
            Icon(icon, stringResource(label), colours.text)
        }
    }
}
