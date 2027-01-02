package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import io.github.redshark_dev.remora.youtube.Line
import io.github.redshark_dev.remora.youtube.Track
import java.text.Collator
import java.util.Locale

/** Lines of automatic captions overlap, so 2 of them stand there most of the time. */
fun List<Line>.at(position: Long) = filter { position >= it.from && position < it.until }.map { it.text }.distinct().joinToString("\n").ifEmpty { null }

private fun List<Track>.of(wanted: Locale) = filter { Locale.forLanguageTag(it.language).language == wanted.language }.minWithOrNull(
    compareBy({ it.automatic }, { Locale.forLanguageTag(it.language).script != wanted.script }, { Locale.forLanguageTag(it.language).country != wanted.country }, { Locale.forLanguageTag(it.language).country.isNotEmpty() }),
)

/** In the language the settings [wish] for and the one [spoken] in the video. */
fun List<Track>.usual(wish: Locale, spoken: String?) = listOfNotNull(of(wish), spoken?.let { of(Locale.forLanguageTag(it)) }).distinct().ifEmpty { take(1) }

/** The [first] ones, then the others in the language of the video, then by name. */
fun List<Track>.sorted(first: List<Track>, spoken: String?) =
    (first + filter { it.language == spoken } + sortedWith(compareBy<Track> { it.automatic }.thenBy(Collator.getInstance(Locale.ENGLISH)) { it.name })).distinct()

@Composable
fun Caption(text: String, style: TextStyle) {
    val settings = LocalSettings.current
    val scale = settings[captionSize].scale
    val ground = settings[captionGround].colour
    BasicText(
        text,
        Modifier.padding(horizontal = 16.dp).background(ground ?: Color.Transparent, RoundedCornerShape(8.dp)).padding(8.dp, 4.dp),
        style.copy(Color.White, style.fontSize * scale, lineHeight = style.lineHeight * scale, textAlign = TextAlign.Center, shadow = videoNoteStyle.shadow.takeIf { ground == null }),
    )
}

/** What the settings make of them, on a video held upright. */
@Composable
fun CaptionExample() = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Box(Modifier.heightIn(max = 240.dp).aspectRatio(16 / 9f), Alignment.BottomCenter) {
        Image(painterResource(R.drawable.example), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.padding(bottom = 8.dp)) { Caption(stringResource(R.string.caption_example), smallTitleType) }
    }
}

/** With captions off the one they would have. */
@Composable
fun trackToRead(playback: Playback) = playback.track ?: usualOf(playback).firstOrNull()

@Composable
private fun usualOf(playback: Playback): List<Track> {
    val video = playback.video ?: return emptyList()
    val wish = LocalSettings.current.languageOr(LocalConfiguration.current.locales[0])
    return remember(video, wish) { video.captions.usual(wish, video.language) }
}

/** As high as the scale for the speed, so the cards below stay in their place. */
@Composable
fun ColumnScope.CaptionChoice(playback: Playback, showAll: () -> Unit) {
    val track = playback.track
    val usual = usualOf(playback)
    Column(Modifier.padding(24.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(track?.name ?: stringResource(R.string.off), style = nameType.copy(dark.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
        BasicText(track?.let { stringResource(if (it.automatic) R.string.automatic else R.string.by_the_channel) }.orEmpty(), style = metaType.copy(dark.secondary))
    }
    Row(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp).height(68.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Chip(stringResource(R.string.off), track == null) { playback.pick(null) }
        for (it in usual) Chip(it.name, it == track, Modifier.weight(1f, fill = false)) { playback.pick(it) }
        if (playback.video?.captions.orEmpty().size > usual.size) {
            val chosen = track != null && track !in usual
            Box(Modifier.size(48.dp).selectable(chosen, role = Role.Button, onClick = showAll).pill { if (chosen) dark.text else raised }, Alignment.Center) {
                Icon(R.drawable.ic_more, stringResource(R.string.all_languages), if (chosen) dark.background else dark.text)
            }
        }
    }
}

@Composable
private fun Chip(name: String, chosen: Boolean, modifier: Modifier = Modifier, choose: () -> Unit) = Box(
    modifier.selectable(chosen, role = Role.RadioButton, onClick = choose).pill { if (chosen) dark.text else raised }.height(48.dp).padding(horizontal = 16.dp),
    Alignment.Center,
) {
    BasicText(name, style = buttonType.copy(if (chosen) dark.background else dark.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Languages(playback: Playback, sheet: Sheet, bottom: Dp, modifier: Modifier, leave: () -> Unit) {
    val video = playback.video ?: return
    val usual = usualOf(playback)
    val tracks = remember(video) { video.captions.sorted((listOfNotNull(playback.track) + usual), video.language) }
    val field = rememberTextFieldState()
    val focus = LocalFocusManager.current
    val edge = max(bottom, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    val query = field.text.trim()
    val found = tracks.filter { it.name.contains(query, ignoreCase = true) }
    fun choose(track: Track?) {
        playback.pick(track)
        leave()
    }
    BackHandler(sheet.open, leave)
    SheetFrame(sheet, stringResource(R.string.all_languages), modifier.fillMaxHeight(), onSheet, {
        Bar(onSheet, R.drawable.ic_back, R.string.back, leave, Modifier.padding(bottom = edge)) { SearchField(field, onSheet, {}, submit = focus::clearFocus) }
    }) {
        BasicText(stringResource(R.string.captions), Modifier.padding(16.dp, 12.dp), titleType.copy(dark.text))
        if (found.isEmpty()) return@SheetFrame Empty(R.drawable.ic_search, R.string.no_results, onSheet, Modifier.fillMaxWidth().weight(1f).padding(bottom = edge + underBar()))
        FlowRow(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = edge + underBar()), Arrangement.spacedBy(8.dp)) {
            if (query.isEmpty()) Chip(stringResource(R.string.off), playback.track == null) { choose(null) }
            for (it in found) Chip(if (it.automatic) stringResource(R.string.automatic_captions, it.name) else it.name, it == playback.track) { choose(it) }
        }
    }
}
