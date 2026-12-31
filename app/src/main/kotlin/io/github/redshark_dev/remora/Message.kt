package io.github.redshark_dev.remora

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Without [retry] the place it concerns offers another try itself. With [undo] it tells what was done, with [longer] what is about to end, with [settings] what those of the phone can change, with [browser] what only that one opens. */
class Message(val text: String, val retry: (() -> Unit)? = null, val undo: (() -> Unit)? = null, val longer: (() -> Unit)? = null, val settings: (() -> Unit)? = null, val browser: (() -> Unit)? = null)

/** The one at the top of the screen; a newer one takes its place. */
val LocalMessage = staticCompositionLocalOf<MutableState<Message?>> { error("No message") }

@Composable
fun ShowAtTop(message: Message) {
    var current by LocalMessage.current
    LaunchedEffect(message) { current = message }
}

@Composable
fun Messages(colours: Colours) {
    var current by LocalMessage.current
    AnimatedContent(
        current,
        Modifier.fillMaxWidth(),
        { slideInVertically(spring(0.8f, 400f)) { -it } + fadeIn() togetherWith slideOutVertically { -it } + fadeOut() using null },
        Alignment.TopCenter,
    ) { message ->
        if (message != null) Box(Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp, 8.dp), Alignment.TopCenter) {
            Card(message, colours) { if (current === message) current = null }
        }
    }
}

@Composable
private fun Card(message: Message, colours: Colours, leave: () -> Unit) {
    val accessibility = LocalAccessibilityManager.current
    val action = message.undo ?: message.longer ?: message.settings ?: message.browser ?: message.retry
    var left by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        val usual = if (action == message.retry) TIME_MS else ONLY_WAY_MS
        val time = accessibility?.calculateRecommendedTimeoutMillis(usual, containsText = true, containsControls = action != null) ?: usual
        runDown(time, SystemClock.uptimeMillis()) { left = it }
        leave()
    }
    val away = with(LocalDensity.current) { -24.dp.toPx() }
    var lifted by remember { mutableFloatStateOf(0f) }
    Row(
        Modifier
            .graphicsLayer { translationY = lifted }
            .draggable(
                rememberDraggableState { lifted = (lifted + it).coerceAtMost(0f) },
                Orientation.Vertical,
                onDragStopped = { speed ->
                    if (lifted + speed * 0.2f < away) leave() else animate(lifted, 0f, speed) { value, _ -> lifted = value }
                },
            )
            .semantics {
                liveRegion = LiveRegionMode.Polite
                dismiss { leave(); true }
            }
            .widthIn(max = 480.dp)
            .shadow(8.dp, CircleShape)
            .background(colours.fill)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = if (action == null) 16.dp else 4.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Countdown(colours.text, message) { left }
        BasicText(
            message.text,
            Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
            buttonType.copy(colours.text),
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
        )
        action?.let {
            Box(
                Modifier.clickable(role = Role.Button) {
                    leave()
                    it()
                }.heightIn(min = 48.dp).padding(vertical = 4.dp).background(colours.chosen, CircleShape).padding(horizontal = 16.dp),
                Alignment.Center,
            ) { BasicText(stringResource(if (message.undo != null) R.string.undo else if (message.longer != null) R.string.longer else if (message.settings != null) R.string.settings else if (message.browser != null) R.string.browser else R.string.try_again), style = buttonType.copy(colours.text), maxLines = 1) }
        }
    }
}

/** A check, the hands of a clock or an exclamation mark in a ring that runs down. */
@Composable
private fun Countdown(colour: Color, message: Message, left: () -> Float) = Spacer(
    Modifier.size(24.dp).drawBehind {
        val width = line.toPx()
        countdown(colour, -left())
        if (message.undo != null) {
            val corner = center + Offset(-size.width * 0.04f, size.height * 0.13f)
            drawLine(colour, center + Offset(-size.width * 0.18f, 0f), corner, width, StrokeCap.Round)
            return@drawBehind drawLine(colour, corner, center + Offset(size.width * 0.18f, -size.height * 0.11f), width, StrokeCap.Round)
        }
        if (message.longer != null) {
            drawLine(colour, center - Offset(0f, size.height * 0.2f), center, width, StrokeCap.Round)
            return@drawBehind drawLine(colour, center, center + Offset(size.width * 0.14f, size.height * 0.08f), width, StrokeCap.Round)
        }
        drawLine(colour, center - Offset(0f, size.height * 0.2f), center + Offset(0f, size.height * 0.04f), width, StrokeCap.Round)
        drawCircle(colour, width * 0.6f, center + Offset(0f, size.height * 0.2f))
    },
)

/** Goes from 1 to 0 within [time] ms. Counted by hand, because an animation ends at once where the system turns them off. */
suspend fun runDown(time: Long, start: Long, show: (Float) -> Unit) {
    do {
        val left = withFrameMillis { 1 - (it - start) / time.toFloat() }.coerceIn(0f, 1f)
        show(left)
    } while (left > 0)
}

/** A ring of which the part [left] still stands, clockwise from the top, or the other way round if it is negative. */
fun DrawScope.countdown(colour: Color, left: Float) {
    val width = line.toPx()
    inset(width) { drawArc(colour, -90f, 360 * left, useCenter = false, style = Stroke(width, cap = StrokeCap.Round)) }
}

private const val TIME_MS = 3_000L

/** For what cannot be tried again later. */
private const val ONLY_WAY_MS = 8_000L
