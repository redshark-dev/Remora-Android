package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.copyQualities
import io.github.redshark_dev.remora.youtube.sizeOfCopy
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

@Composable
fun Modifier.behindCard(): Modifier {
    val downloads = LocalDownloads.current
    val shown = animateFloatAsState(if (downloads.asked == null) 1f else 0.4f, spring(stiffness = 400f))
    return graphicsLayer { alpha = shown.value }
}

/** Asks for the quality of a video or of all videos of a list or the newest of a channel: a sheet upright, a card at the lower right in landscape. */
@Composable
fun BoxScope.DownloadSheet(asked: Asked, downloads: Downloads, playback: Playback, overPlayer: Boolean) {
    val scope = rememberCoroutineScope()
    val sheet = remember(asked) { Sheet(scope) }
    val landscape = playback.window.run { width > height }
    LaunchedEffect(sheet, landscape) {
        sheet.show(beside = landscape)
        snapshotFlow { sheet.visible }.first { !it }
        downloads.asked = null
    }
    BackHandler(sheet.open, sheet::close)

    val list = asked.list
    val single = asked.videos.singleOrNull().takeIf { list == null }
    var follows by remember(asked) { mutableStateOf(list?.follows == true) }
    val usual = list?.quality ?: LocalSettings.current[downloadQuality].quality
    var chosen by remember(asked) { mutableIntStateOf(usual) }
    val video by produceState(playback.video?.takeIf { playback.id == single?.video }, asked) { if (value == null && single != null) value = downloads.video(single.video) }
    val pictures = video?.copyQualities ?: CopyQuality.entries.map { it.quality } - Copy.SOUND_ONLY
    val qualities = listOf(Copy.SOUND_ONLY) + pictures
    val quality = if (chosen == Copy.SOUND_ONLY) chosen else pictures.lastOrNull { it <= chosen } ?: pictures.firstOrNull() ?: Copy.SOUND_ONLY
    val names = qualities.map { if (it == Copy.SOUND_ONLY) stringResource(R.string.sound_only) else stringResource(R.string.quality_name, it) }
    val name = names[qualities.indexOf(quality)]
    val wanted = downloads.wanted.collectAsState().value
    val missing = remember(asked, wanted) { asked.videos - wanted.orEmpty().ids }
    val size = when (val known = video) {
        null -> {
            val reckoned = bytes(missing.length(Kept::length) * CopyQuality.entries.first { it.quality == quality }.rate)
            val count = if (list?.channel == true) pluralStringResource(R.plurals.newest_videos, asked.videos.size, asked.videos.size) else pluralStringResource(R.plurals.count, missing.size, missing.size)
            val unknown = missing.length(Kept::length) == 0L
            if (list == null) if (unknown) "" else stringResource(R.string.about_size, reckoned)
            else if (unknown) count else stringResource(R.string.count_about_size, count, reckoned)
        }
        else -> known.sizeOfCopy(quality)?.let { bytes(it.first) }.orEmpty()
    }

    val title = if (asked.name == null) stringResource(R.string.download) else stringResource(R.string.download_list, asked.name)
    val colours = if (overPlayer) onSheet else systemColours()
    val haptics = LocalHapticFeedback.current
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val content = @Composable {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(name, style = nameType.copy(colours.text, fontFeatureSettings = DIGITS))
            BasicText(size, style = metaType.copy(colours.secondary, fontFeatureSettings = DIGITS))
            Box(Modifier.padding(top = 8.dp)) {
                key(qualities) {
                    val labels = remember(names) { names.withIndex().associate { it.index to it.value } }
                    Scale(qualities.indexOf(quality).toFloat(), qualities.indices, Int::toFloat, { it.roundToInt() }, labels, stringResource(R.string.quality), name, colours, 62.dp) { chosen = qualities[it] }
                }
            }
            if (list != null) Box(Modifier.padding(16.dp, 8.dp)) {
                GreyCard(colours) { Line(stringResource(R.string.new_videos_too), colours, Modifier.toggleable(follows, role = Role.Switch) { follows = it }) { Knob(follows, colours) } }
            }
        }
    }
    val bar: @Composable BoxScope.(Modifier) -> Unit = { modifier ->
        Bar(colours, if (sheet.beside) R.drawable.ic_ahead else R.drawable.ic_down, R.string.close, sheet::close, modifier) {
            PillButton(R.drawable.ic_download, R.string.download, colours, white = true) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                if (list != null) downloads.load(list.copy(quality = quality, follows = follows), asked.videos) else downloads.add(asked.videos[0], quality)
                sheet.close()
            }
        }
    }
    Scrim(sheet, if (overPlayer && sheet.beside) 0f else 0.6f)
    if (!sheet.beside) {
        val bottom = safe.calculateBottomPadding()
        SheetFrame(sheet, title, Modifier.align(Alignment.BottomCenter), colours, { bar(Modifier.padding(bottom = bottom)) }) {
            BasicText(title, Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
            Box(Modifier.padding(bottom = bottom + underBar())) { content() }
        }
        return
    }
    val beyond = with(LocalDensity.current) { (safe.calculateRightPadding(LocalLayoutDirection.current) + 16.dp).roundToPx() }
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(safe)
            .padding(16.dp)
            .width(328.dp)
            .onSizeChanged { sheet.extent = it.width + beyond }
            .graphicsLayer { translationX = sheet.hidden * (this.size.width + beyond) }
            .clip(RoundedCornerShape(16.dp))
            .ground { colours.background }
            .slides { sheet }
            .semantics { paneTitle = title },
    ) {
        Box(Modifier.padding(bottom = underBar())) { content() }
        bar(Modifier)
    }
}
