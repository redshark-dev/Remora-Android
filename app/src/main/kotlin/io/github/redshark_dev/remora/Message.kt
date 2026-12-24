package io.github.redshark_dev.remora

import androidx.annotation.StringRes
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

/** An error without an [action] is one where the place it concerns offers another try itself. */
class Message(val text: String, val error: Boolean = true, val action: Action? = null) {
    class Action(@StringRes val name: Int, val run: () -> Unit)
}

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
    var left by remember { mutableFloatStateOf(1f) }
    // Counted by hand, because an animation ends at once where the system turns them off.
    LaunchedEffect(Unit) {
        val time = accessibility?.calculateRecommendedTimeoutMillis(TIME_MS, containsText = true, containsControls = message.action != null) ?: TIME_MS
        val start = withFrameMillis { it }
        while (left > 0) left = withFrameMillis { 1 - (it - start) / time.toFloat() }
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
            .padding(start = 12.dp, end = if (message.action == null) 16.dp else 4.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Countdown(message.error, colours.text) { left }
        BasicText(
            message.text,
            Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
            buttonType.copy(colours.text),
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
        )
        message.action?.let {
            Box(
                Modifier.clickable(role = Role.Button) {
                    leave()
                    it.run()
                }.heightIn(min = 48.dp).padding(vertical = 4.dp).background(colours.chosen, CircleShape).padding(horizontal = 16.dp),
                Alignment.Center,
            ) { BasicText(stringResource(it.name), style = buttonType.copy(colours.text), maxLines = 1) }
        }
    }
}

/** An exclamation mark or a check whose ring runs down. */
@Composable
private fun Countdown(error: Boolean, colour: Color, left: () -> Float) = Spacer(
    Modifier.size(24.dp).drawBehind {
        val width = line.toPx()
        inset(width) { drawArc(colour, -90f, -360 * left(), useCenter = false, style = Stroke(width, cap = StrokeCap.Round)) }
        fun at(x: Float, y: Float) = center + Offset(x * size.width, y * size.height)
        if (error) {
            drawLine(colour, at(0f, -0.2f), at(0f, 0.04f), width, StrokeCap.Round)
            drawCircle(colour, width * 0.6f, at(0f, 0.2f))
        } else {
            drawLine(colour, at(-0.16f, 0.01f), at(-0.05f, 0.12f), width, StrokeCap.Round)
            drawLine(colour, at(-0.05f, 0.12f), at(0.17f, -0.11f), width, StrokeCap.Round)
        }
    },
)

private const val TIME_MS = 3_000L
