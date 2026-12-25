package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How far the player is on its [way] from the whole screen (0) to the bar above the search (1). */
class Mini(private val playback: Playback, private val scope: CoroutineScope) {
    var way by mutableFloatStateOf(if (playback.mini) 1f else 0f)
        private set
    private var held by mutableStateOf(false)
    val small get() = way == 1f && !held
    val large get() = way == 0f && !held

    /** What belongs to the large player leaves in the first third, what belongs to the bar comes in the last. */
    val leaving get() = (1 - 3 * way).coerceAtLeast(0f)
    val arriving get() = (3 * way - 2).coerceAtLeast(0f)

    /** The large player needs a phone upright. */
    var sideways by mutableStateOf(false)

    /** How many pixels the picture moves on its way. */
    var reach = { 1f }
    private var aim = playback.mini
    private var settling: Job? = null

    fun drag(by: Float) {
        settling?.cancel()
        held = true
        way = (way + by / reach()).coerceIn(0f, 1f)
    }

    /** `velocity` in px/s, `density` in px per dp. */
    fun release(velocity: Float, density: Float) {
        val forward = if (aim) -velocity else velocity
        settle(aim != flips(if (aim) 1 - way else way, forward / density), velocity / reach())
    }

    /** Opening another video asks for the large player, too. */
    fun follow() {
        if (aim != playback.mini) settle(playback.mini)
    }

    fun settle(small: Boolean, speed: Float = 0f) {
        aim = small
        held = false
        if (sideways) playback.mini = small
        settling?.cancel()
        settling = scope.launch {
            if (!small) withTimeoutOrNull(1_500) { snapshotFlow { sideways }.first { !it } }
            animate(way, if (small) 1f else 0f, speed, spring(stiffness = 400f, visibilityThreshold = 0.0005f)) { value, _ -> way = value.coerceIn(0f, 1f) }
            // Everything that depends on it is composed again, which would cost a frame in the middle of the way.
            playback.mini = small
        }
    }
}

/** While it does not [show], it waits outside the window: ready for the next frame, but neither drawn nor touched nor read out. */
fun Modifier.showWhile(show: () -> Boolean) = graphicsLayer { translationX = if (show()) 0f else 10_000f }

@Composable
fun MiniDetails(playback: Playback, running: Boolean, colours: Colours, modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        val title = textType.copy(colours.text, fontWeight = FontWeight.SemiBold)
        BasicText(playback.video?.title.orEmpty(), style = title, overflow = TextOverflow.Ellipsis, maxLines = 1)
        BasicText(playback.video?.author.orEmpty(), style = timeType.copy(colours.secondary, fontWeight = FontWeight.Normal), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
    @Composable
    fun Button(icon: Int, label: Int, size: Dp, press: () -> Unit) = Box(Modifier.clickable(role = Role.Button, onClick = press).size(48.dp), Alignment.Center) {
        Icon(icon, stringResource(label), colours.text, Modifier.size(size))
    }
    when {
        playback.error != null -> Button(R.drawable.ic_retry_small, R.string.try_again, 24.dp, playback::retry)
        running -> Button(R.drawable.ic_pause, R.string.pause, 28.dp, playback::toggle)
        else -> Button(R.drawable.ic_play, R.string.play, 28.dp, playback::toggle)
    }
    Button(R.drawable.ic_close, R.string.close, 20.dp, playback::close)
}
