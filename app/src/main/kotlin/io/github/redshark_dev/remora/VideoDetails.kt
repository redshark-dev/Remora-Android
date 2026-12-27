package io.github.redshark_dev.remora

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Video
import kotlinx.coroutines.launch

val titleStyle = titleType.copy(dark.text)
val buttonStyle = buttonType.copy(dark.text)

@Composable
fun VideoDetails(playback: Playback, video: Video?, list: LazyGridState, selection: Selection<Kept>, end: Dp, describe: () -> Unit, channel: (Video) -> Unit) =
    Videos(list, dark, PaddingValues(bottom = end), 0.dp) {
        wide("details", "details") { Details(playback, video, describe, channel) }
        if (video != null) items(playback.about?.related.orEmpty(), { it.id }, contentType = { "video" }) { LargeVideo(it, selection, dark, playback::open) }
    }

@Composable
private fun Details(playback: Playback, video: Video?, describe: () -> Unit, channel: (Video) -> Unit) =
    // Both touch areas are 48 dp high and overlap where neither shows anything.
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy((-10).dp)) {
        val known = playback.queue.current?.kept()?.result()
        val title = remember { MutableInteractionSource() }
        val pressed by title.collectIsPressedAsState()
        val strength by animateFloatAsState(if (pressed) 0.55f else 1f)
        val description = stringResource(R.string.description)
        Row(
            Modifier
                .clickable(title, LocalIndication.current, video != null, onClickLabel = description, role = Role.Button, onClick = describe)
                .graphicsLayer { alpha = strength }
                .padding(vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(known?.title.orEmpty(), style = titleStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                // An empty text keeps the height of the line.
                val facts = listOfNotNull(playback.about?.views ?: playback.views, playback.about?.age ?: known?.age)
                Facts(facts.ifEmpty { listOf("") }, dark, Modifier.padding(top = 3.dp))
            }
            Image(painterResource(R.drawable.ic_more), null, colorFilter = ColorFilter.tint(dark.secondary))
        }
        if (video != null) Row(Modifier.widthIn(max = 480.dp).height(48.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).pill(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(onClickLabel = stringResource(R.string.channel), role = Role.Button) { channel(video) }
                        .height(48.dp)
                        .padding(start = 4.dp, end = 8.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    AsyncImage(playback.about?.avatar, null, Modifier.size(28.dp).clip(CircleShape).background(hairline))
                    BasicText(video.author, style = buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                }
                Divider { hairline }
                key(video.channel) { Subscribe(playback, video) }
            }
            val waiting = playback.about == null && playback.aboutError == null
            Thumbs(playback.shelves, playback.about?.likes, playback.dislikes, waiting, onSheet, { raised }, { playback.listed?.tap(it) })
            Save(playback)
        }
    }

@Composable
private fun Divider(colour: () -> Color) = Box(Modifier.size(1.dp, 18.dp).ground(colour = colour))

@Composable
private fun Save(playback: Playback) {
    val label = stringResource(R.string.save)
    Box(
        Modifier
            .saves(playback)
            .semantics { contentDescription = label }
            .size(48.dp)
            .drawBehind { drawCircle(raised, 18.dp.toPx()) },
        Alignment.Center,
    ) { SaveIcon(playback) }
}

@Composable
fun SaveIcon(playback: Playback) = Box {
    Image(painterResource(R.drawable.ic_save), null)
    // A stored video has its check from the start; only a choice moves it.
    key(playback.shelves == null) {
        val on = Shelf.Saved in playback.shelves.orEmpty()
        val hop = remember { Animatable(0f) }
        val before = remember { mutableStateOf(on) }
        LaunchedEffect(on) {
            if (on && !before.value) hop.hop()
            before.value = on
        }
        Sign(on, hop, Offset(12f, 9.75f), 2.75f, saving, dark.text, dark.text)
    }
}

/** Swings out once and comes back to rest. */
suspend fun Animatable<Float, AnimationVector1D>.hop() = animateTo(0f, spring(0.4f, 150f), 20f)

@Composable
fun Added(on: Boolean, hop: Animatable<Float, AnimationVector1D>, colours: Colours) = Sign(on, hop, Offset(12f, 12f), 7f, adding, colours.text, colours.secondary)

private val adding = listOf(Offset(4.75f, 12.5f), Offset(9.5f, 17.25f), Offset(19.25f, 7.5f))
private val saving = listOf(Offset(9f, 10f), Offset(11f, 12f), Offset(15f, 8f))

/** The 2 strokes of a plus swing into the 2 of a check. Measured in the 24 units of the icons. */
@Composable
private fun Sign(on: Boolean, hop: Animatable<Float, AnimationVector1D>, centre: Offset, arm: Float, check: List<Offset>, plain: Color, checked: Color) {
    val added by animateFloatAsState(if (on) 1f else 0f, spring(0.7f, 250f))
    Spacer(
        Modifier.size(20.dp).drawBehind {
            val colour = lerp(plain, checked, added.coerceIn(0f, 1f))
            val (start, corner, end) = check
            fun line(from: Offset, to: Offset, checkFrom: Offset, checkTo: Offset) =
                drawLine(colour, lerp(from, checkFrom, added), lerp(to, checkTo, added), 2.1f, StrokeCap.Round)
            withTransform({
                scale(size.width / 24, size.height / 24, Offset.Zero)
                scale(1 + 0.25f * hop.value, 1 + 0.25f * hop.value, centre)
            }) {
                line(centre - Offset(0f, arm), centre + Offset(0f, arm), start, corner)
                line(centre - Offset(arm, 0f), centre + Offset(arm, 0f), corner, end)
            }
        },
    )
}

@Composable
fun Modifier.shelfButton(shelf: Shelf, chosen: Set<Shelf>?, tap: (Shelf) -> Unit, onChosen: () -> Unit = {}): Modifier {
    val haptics = LocalHapticFeedback.current
    val on = shelf in chosen.orEmpty()
    return selectable(on, enabled = chosen != null, role = Role.Button) {
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
        tap(shelf)
        if (!on) onChosen()
    }
}

/** Opens the lists to choose from. */
@Composable
fun Modifier.saves(playback: Playback): Modifier {
    val mine = LocalMyLists.current
    val on = Shelf.Saved in playback.shelves.orEmpty()
    return semantics { selected = on }.clickable(playback.shelves != null, stringResource(R.string.save_to), Role.Button) {
        playback.listed?.run { mine.ask(ids, videos) }
    }
}

/** Nothing can be chosen while [chosen] is unknown. [waiting] holds a place for the numbers, so little moves once they arrive. */
@Composable
fun Thumbs(chosen: Set<Shelf>?, likes: String?, dislikes: String?, waiting: Boolean, colours: Colours, fill: () -> Color, tap: (Shelf) -> Unit) =
    Row(Modifier.pill(fill), verticalAlignment = Alignment.CenterVertically) {
        Thumb(Shelf.Liked, chosen, tap, R.drawable.ic_like, R.string.like, likes, waiting, colours, 12.dp, 8.dp)
        Divider { colours.chosen }
        Thumb(Shelf.Disliked, chosen, tap, R.drawable.ic_dislike, R.string.dislike, dislikes, waiting, colours, 8.dp, 12.dp)
    }

/** The chosen thumb hops, the other one steps back. */
@Composable
private fun Thumb(shelf: Shelf, chosen: Set<Shelf>?, tap: (Shelf) -> Unit, icon: Int, name: Int, count: String?, waiting: Boolean, colours: Colours, start: Dp, end: Dp) {
    val other = if (shelf == Shelf.Liked) Shelf.Disliked else Shelf.Liked
    val strength by animateFloatAsState(if (other in chosen.orEmpty()) 0.4f else 1f)
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    Row(
        Modifier.shelfButton(shelf, chosen, tap) { scope.launch { hop.hop() } }.animateContentSize().height(48.dp).padding(start = start, end = end).graphicsLayer { alpha = strength },
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Image(
            painterResource(icon),
            stringResource(name),
            Modifier.graphicsLayer {
                rotationZ = -16 * hop.value
                scaleX = 1 + 0.25f * hop.value
                scaleY = scaleX
            },
            colorFilter = ColorFilter.tint(colours.text),
        )
        if (count != null || waiting) BasicText(count.orEmpty(), Modifier.widthIn(min = if (count == null) 32.dp else 0.dp), buttonType.copy(colours.text), maxLines = 1)
    }
}

@Composable
private fun Subscribe(playback: Playback, video: Video) {
    val on = playback.subscribed(video.channel)
    if (on == null) {
        Box(Modifier.size(48.dp))
        return
    }
    SubscribeButton(on, stringResource(if (on) R.string.subscribed else R.string.subscribe), dark) { playback.subscribe(video.channel, video.author, !on) }
}

/** A check while subscribed, otherwise a plus. Stands with its word on a [pill], if it has one. */
@Composable
fun SubscribeButton(on: Boolean, label: String, colours: Colours, pill: (() -> Color)? = null, tap: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    Row(
        Modifier
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
                tap()
                if (!on) scope.launch { hop.hop() }
            }
            .semantics { contentDescription = label }
            .then(if (pill != null) Modifier.pill(pill).padding(start = 12.dp, end = 16.dp) else Modifier.width(48.dp))
            .height(48.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        Added(on, hop, colours)
        // Both words are laid out, so the button keeps its size.
        if (pill != null) Box(Modifier.clearAndSetSemantics {}) {
            val done by animateFloatAsState(if (on) 1f else 0f)
            BasicText(stringResource(R.string.subscribe), Modifier.graphicsLayer { alpha = 1 - done }, buttonType.copy(colours.text))
            BasicText(stringResource(R.string.subscribed), Modifier.graphicsLayer { alpha = done }, buttonType.copy(colours.secondary))
        }
    }
}
