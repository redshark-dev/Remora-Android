package io.github.redshark_dev.remora

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Video

val titleStyle = TextStyle(dark.text, 18.sp, FontWeight.SemiBold, lineHeight = 23.sp)
val buttonStyle = TextStyle(dark.text, 14.sp, FontWeight.SemiBold, lineHeight = 18.sp)

@Composable
fun VideoDetails(playback: Playback, video: Video, describe: () -> Unit, modifier: Modifier) =
    // Both touch areas are 48 dp high and overlap where neither shows anything.
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy((-10).dp)) {
        val title = remember { MutableInteractionSource() }
        val pressed by title.collectIsPressedAsState()
        val strength by animateFloatAsState(if (pressed) 0.55f else 1f)
        val description = stringResource(R.string.description)
        Row(
            Modifier
                .clickable(title, LocalIndication.current, onClickLabel = description, role = Role.Button, onClick = describe)
                .graphicsLayer { alpha = strength }
                .heightIn(48.dp)
                .padding(horizontal = 16.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            BasicText(video.title, Modifier.weight(1f), titleStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
            Image(painterResource(R.drawable.ic_more), null, colorFilter = ColorFilter.tint(dark.secondary))
        }
        Row(Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp).height(48.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).pill(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(onClickLabel = description, role = Role.Button, onClick = describe)
                        .height(48.dp)
                        .padding(start = 4.dp, end = 8.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    AsyncImage(playback.about?.avatar, null, Modifier.size(28.dp).clip(CircleShape).background(hairline))
                    BasicText(video.author, style = buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                }
                Divider()
                Subscribe(playback, video)
            }
        }
    }

@Composable
private fun Divider() = Box(Modifier.size(1.dp, 18.dp).background(hairline))

@Composable
fun RoundButton(icon: Int, name: Int, modifier: Modifier) {
    val label = stringResource(name)
    Box(
        modifier.semantics { contentDescription = label }.size(48.dp).drawBehind { drawCircle(raised, 18.dp.toPx()) },
        Alignment.Center,
    ) { Image(painterResource(icon), null) }
}

@Composable
private fun Subscribe(playback: Playback, video: Video) {
    var stored by remember(video) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(video) { stored = playback.subscribed(video) }
    val on = stored
    if (on == null) {
        Box(Modifier.size(48.dp))
        return
    }
    val haptics = LocalHapticFeedback.current
    val added by animateFloatAsState(if (on) 1f else 0f, Press.spring)
    val label = stringResource(if (on) R.string.subscribed else R.string.subscribe)
    Box(
        Modifier
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
                stored = !on
                playback.subscribe(video, !on)
            }
            .semantics { contentDescription = label }
            .size(48.dp),
        Alignment.Center,
    ) {
        @Composable
        fun Symbol(icon: Int, colour: Color, part: () -> Float) = Image(
            painterResource(icon),
            null,
            Modifier.graphicsLayer {
                val shown = part()
                alpha = shown.coerceIn(0f, 1f)
                scaleX = 0.5f + 0.5f * shown
                scaleY = scaleX
            },
            colorFilter = ColorFilter.tint(colour),
        )
        Symbol(R.drawable.ic_add, dark.text) { 1 - added }
        Symbol(R.drawable.ic_added, dark.secondary) { added }
    }
}
