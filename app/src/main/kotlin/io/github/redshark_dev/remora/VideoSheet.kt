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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Copy
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val numberStyle = nameType.copy(dark.text, fontFeatureSettings = DIGITS)
private val leftStyle = metaType.copy(dark.secondary, fontFeatureSettings = DIGITS)

private const val IN_ROW = 3

private enum class Card { Speed, Quality, Audio, Captions, Sleep }

/** What is set here holds for this video only, except for the sleep timer. */
@Composable
fun VideoSheet(playback: Playback, sheet: Sheet, bottom: Dp, modifier: Modifier) {
    val captioned = playback.video?.captions.orEmpty().isNotEmpty()
    val dubbed = playback.video?.sounds.orEmpty().size > 1
    var chosen by remember { mutableStateOf(Card.Speed) }
    val cards = listOfNotNull(Card.Speed, Card.Quality.takeIf { playback.qualities.isNotEmpty() }, Card.Audio.takeIf { dubbed }, Card.Captions.takeIf { captioned }, Card.Sleep)
    val card = chosen.takeIf { it in cards } ?: Card.Speed
    var all by remember(playback.id) { mutableStateOf(false) }
    if (all && card == Card.Audio) return AllSounds(playback, sheet, bottom, modifier) { all = false }
    if (all && card == Card.Captions) return AllCaptions(playback, sheet, bottom, modifier) { all = false }
    val track = playback.toRead
    var whole by remember(playback.id) { mutableStateOf(false) }
    if (whole && track != null) return WholeTranscript(playback, track, sheet, bottom, modifier) { whole = false }
    val below = track.takeIf { !sheet.beside }
    SheetFrame(sheet, stringResource(R.string.video_settings), if (below != null) modifier.fillMaxHeight() else modifier, onSheet, {
        if (below != null) Bar(onCard, R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(end = 12.dp, bottom = bottom + 12.dp), pill = null)
        else Bar(onSheet, if (sheet.beside) R.drawable.ic_ahead else R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(bottom = bottom), pill = if (track != null) ({ ToTranscript { whole = true } }) else null)
    }) {
        // With little room the controls scroll, and a strip of the transcript stays.
        val rest = if (below != null) bottom + 80.dp else 0.dp
        Column(
            (if (sheet.beside) Modifier.fillMaxHeight() else Modifier).fillMaxWidth().layout { measurable, constraints ->
                val placed = measurable.measure(constraints.copy(maxHeight = (constraints.maxHeight - rest.roundToPx()).coerceAtLeast(constraints.minHeight)))
                layout(placed.width, placed.height) { placed.place(0, 0) }
            }.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = if (below != null) 16.dp else bottom + underBar()),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            when (card) {
                Card.Speed -> SpeedChoice(playback)
                Card.Quality -> QualityChoice(playback)
                Card.Audio -> SoundChoice(playback) { all = true }
                Card.Captions -> CaptionChoice(playback) { all = true }
                Card.Sleep -> SleepChoice(playback)
            }
            val low = cards.size > IN_ROW
            Column(Modifier.padding(horizontal = 16.dp)) {
                for (row in cards.chunked(IN_ROW)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (it in row) {
                        val choose = { chosen = it }
                        when (it) {
                            Card.Speed -> Card(R.drawable.ic_speed, R.string.speed, speedName(playback.speed), it == card, low, choose)
                            Card.Quality -> Card(R.drawable.ic_quality, R.string.quality, qualityName(playback.quality), it == card, low, choose)
                            Card.Audio -> Card(R.drawable.ic_audio, R.string.audio, playback.sound?.name.orEmpty(), it == card, low, choose)
                            Card.Captions -> Card(R.drawable.ic_captions, R.string.captions, playback.track?.name ?: stringResource(R.string.off), it == card, low, choose)
                            Card.Sleep -> Card(R.drawable.ic_sleep, R.string.sleep_timer, sleepName(playback.sleep, R.string.end), it == card, low, choose)
                        }
                    }
                    if (low) repeat(IN_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (below != null) SmallTranscript(playback, below, Modifier.weight(1f).padding(start = 16.dp, end = 16.dp, bottom = bottom + 8.dp)) { whole = true }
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
private fun ColumnScope.QualityChoice(playback: Playback) {
    LaunchedEffect(playback.video) { playback.lookOnline() }
    val quality = playback.quality
    val qualities = playback.qualities
    val name = qualityName(quality)
    val names = qualities.map { qualityName(it) } + stringResource(R.string.auto)
    val labels = remember(names) { names.withIndex().associate { it.index to it.value } }
    val at = qualities.indexOf(quality).takeIf { it >= 0 } ?: qualities.size
    val about = playback.bitsPerSecond?.let { stringResource(R.string.megabytes_per_minute, megabytesPerMinute(it)) }.orEmpty()
    Number(name, about, stringResource(R.string.back_to_auto)) { playback.quality = null }
    Box(Modifier.padding(top = 8.dp, bottom = 16.dp)) {
        key(qualities) {
            Scale(at.toFloat(), 0..qualities.size, Int::toFloat, { it.roundToInt() }, labels, stringResource(R.string.quality), name, onSheet, 62.dp) { playback.quality = qualities.getOrNull(it) }
        }
    }
}

@Composable
private fun qualityName(quality: Int?) = when (quality) {
    null -> stringResource(R.string.auto)
    Copy.SOUND_ONLY -> stringResource(R.string.sound_only)
    else -> stringResource(R.string.quality_name, quality)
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
    fun left() = if (playback.live) null else maxOf(player.duration, (playback.video?.seconds ?: 0) * 1000L).let { if (it > 0) show(timeLeft(playback.running(player.currentPosition), playback.running(it), speed)) else null }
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

/** A [low] one has its value next to the icon. */
@Composable
private fun RowScope.Card(@DrawableRes icon: Int, @StringRes name: Int, value: String, chosen: Boolean, low: Boolean, choose: () -> Unit) {
    val label = stringResource(name)
    val colour = if (chosen) dark.text else dark.secondary
    val content = @Composable {
        Icon(icon, null, colour)
        BasicText(value, style = buttonType.copy(colour), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
    val card = Modifier
        .weight(1f, fill = low)
        .then(if (low) Modifier.height(48.dp) else Modifier.size(96.dp, 68.dp))
        .selectable(chosen, role = Role.Tab, onClick = choose)
        .background(if (chosen) raised else Color.Transparent, RoundedCornerShape(12.dp))
        .padding(horizontal = if (low) 4.dp else 8.dp)
        .semantics { contentDescription = label }
    if (low) Row(card, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { content() }
    else Column(card, Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { content() }
}
