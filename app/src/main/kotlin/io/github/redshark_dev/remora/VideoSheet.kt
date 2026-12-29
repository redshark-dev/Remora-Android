package io.github.redshark_dev.remora

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Date
import kotlinx.coroutines.delay

private val numberStyle = nameType.copy(dark.text, fontFeatureSettings = DIGITS)
private val leftStyle = metaType.copy(dark.secondary, fontFeatureSettings = DIGITS)

private enum class Card { Speed, Captions, Sleep }

/** What is set here holds for this video only, except for the sleep timer. */
@Composable
fun VideoSheet(playback: Playback, sheet: Sheet, bottom: Dp, modifier: Modifier) {
    val captioned = playback.video?.captions.orEmpty().isNotEmpty()
    var chosen by remember { mutableStateOf(Card.Speed) }
    val card = if (chosen == Card.Captions && !captioned) Card.Speed else chosen
    var all by remember(playback.id) { mutableStateOf(false) }
    if (all && captioned) return Languages(playback, sheet, bottom, modifier) { all = false }
    SheetFrame(sheet, stringResource(R.string.video_settings), bottom, modifier) { end ->
        Column(
            (if (sheet.beside) Modifier.fillMaxHeight() else Modifier).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = end),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            when (card) {
                Card.Speed -> SpeedChoice(playback)
                Card.Captions -> CaptionChoice(playback) { all = true }
                Card.Sleep -> SleepChoice(playback)
            }
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                Card(R.drawable.ic_speed, R.string.speed, speedName(playback.speed), card == Card.Speed) { chosen = Card.Speed }
                if (captioned) Card(R.drawable.ic_captions, R.string.captions, playback.track?.name ?: stringResource(R.string.off), card == Card.Captions) { chosen = Card.Captions }
                Card(R.drawable.ic_sleep, R.string.sleep_timer, sleepName(playback.sleep, R.string.end), card == Card.Sleep) { chosen = Card.Sleep }
            }
        }
    }
}

@Composable
private fun ColumnScope.SpeedChoice(playback: Playback) {
    val speed = playback.speed
    val left = leftOf(playback, ::clock)
    Number(speedName(speed), left?.let { stringResource(R.string.time_left, it) }.orEmpty(), stringResource(R.string.normal_speed)) { playback.speed = 1f }
    Box(Modifier.padding(top = 8.dp, bottom = 16.dp)) { SpeedScale(speed, onSheet) { playback.speed = it } }
}

@Composable
private fun ColumnScope.SleepChoice(playback: Playback) {
    val sleep = playback.sleep
    val context = LocalContext.current
    val about = when (sleep) {
        null -> ""
        Sleep.EndOfVideo -> leftOf(playback, ::minutes)?.let { stringResource(R.string.in_minutes, it) }.orEmpty()
        is Sleep.At -> stringResource(R.string.until, remember(sleep, context) { DateFormat.getTimeFormat(context).format(Date(System.currentTimeMillis() + sleep.left)) })
    }
    val name = sleepName(sleep, R.string.end_of_video)
    val end = stringResource(R.string.end)
    val off = stringResource(R.string.off)
    val labels = remember(end, off) { mapOf(-1 to end, 0 to off) + (3..SLEEPS.last step 3).associateWith { "${it * STEP_MIN}" } }
    Number(name, about, stringResource(R.string.turn_off)) { playback.sleep = null }
    Box(Modifier.padding(top = 8.dp, bottom = 16.dp)) {
        Scale(pullOf(sleep), SLEEPS, ::pullToSleep, ::sleepAt, labels, stringResource(R.string.sleep_timer), name, onSheet, 14.dp) { playback.sleep = sleepOf(it) }
    }
}

@Composable
private fun sleepName(sleep: Sleep?, @StringRes end: Int) = when (sleep) {
    null -> stringResource(R.string.off)
    Sleep.EndOfVideo -> stringResource(end)
    is Sleep.At -> stringResource(R.string.minutes, sleep.minutes)
}

/** What [show] makes of the ms the video still takes. */
@Composable
private fun <T> leftOf(playback: Playback, show: (Long) -> T): T? {
    val player = playback.player
    val speed = playback.speed
    fun left() = maxOf(player.duration, (playback.video?.seconds ?: 0) * 1000L).let { if (it > 0) show(timeLeft(playback.running(player.currentPosition), playback.running(it), speed)) else null }
    val left by produceState(left(), speed, playback.video) {
        while (true) {
            value = left()
            delay(250)
        }
    }
    return left
}

/** What the scale below it says. A tap takes it back. */
@Composable
private fun Number(name: String, about: String, back: String, reset: () -> Unit) = Column(
    Modifier.clickable(onClickLabel = back, role = Role.Button, onClick = reset).padding(24.dp, 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    BasicText(name, style = numberStyle)
    BasicText(about, style = leftStyle)
}

@Composable
private fun RowScope.Card(@DrawableRes icon: Int, @StringRes name: Int, value: String, chosen: Boolean, choose: () -> Unit) {
    val label = stringResource(name)
    val colour = if (chosen) dark.text else dark.secondary
    Column(
        Modifier
            .weight(1f, fill = false)
            .size(96.dp, 68.dp)
            .selectable(chosen, role = Role.Tab, onClick = choose)
            .background(if (chosen) raised else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp)
            .semantics { contentDescription = label },
        Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, colour)
        BasicText(value, style = buttonType.copy(colour), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}
