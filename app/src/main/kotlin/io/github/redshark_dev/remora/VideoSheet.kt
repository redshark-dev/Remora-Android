package io.github.redshark_dev.remora

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val numberStyle = nameType.copy(dark.text, fontFeatureSettings = DIGITS)
private val leftStyle = metaType.copy(dark.secondary, fontFeatureSettings = DIGITS)

/** What is set here holds for this video only. */
@Composable
fun VideoSheet(playback: Playback, sheet: Sheet, bottom: Dp, modifier: Modifier) {
    val player = playback.player
    val speed = playback.speed
    fun left() = maxOf(player.duration, (playback.video?.seconds ?: 0) * 1000L).let { if (it > 0) clock(timeLeft(playback.running(player.currentPosition), playback.running(it), speed)) else null }
    val left by produceState(left(), speed, playback.video) {
        while (true) {
            value = left()
            delay(250)
        }
    }
    SheetFrame(sheet, stringResource(R.string.video_settings), bottom, modifier) { end ->
        Column(
            (if (sheet.beside) Modifier.fillMaxHeight() else Modifier).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = end),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.clickable(onClickLabel = stringResource(R.string.normal_speed), role = Role.Button) { playback.speed = 1f }.padding(24.dp, 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText(speedName(speed), style = numberStyle)
                BasicText(left?.let { stringResource(R.string.time_left, it) }.orEmpty(), style = leftStyle)
            }
            Box(Modifier.padding(top = 8.dp, bottom = 16.dp)) { SpeedScale(speed, onSheet) { playback.speed = it } }
            Column(
                Modifier.size(96.dp, 68.dp).background(raised, RoundedCornerShape(12.dp)).clearAndSetSemantics {},
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(R.drawable.ic_speed, null, dark.text)
                BasicText(speedName(speed), style = buttonStyle)
            }
        }
    }
}
