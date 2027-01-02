package io.github.redshark_dev.remora

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.UPCOMING
import io.github.redshark_dev.remora.youtube.Video
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

val titleStyle = titleType.copy(dark.text)
val buttonStyle = buttonType.copy(dark.text)

@Composable
fun VideoDetails(playback: Playback, video: Video?, list: LazyGridState, selection: Selection<Kept>, edges: PaddingValues, start: Dp, standing: () -> Float, describe: () -> Unit, channel: (Video) -> Unit) {
    val related = playback.related
    val none = related.items.isEmpty()
    val request = playback.asking ?: related.request.takeIf { playback.about != null }
    val light = light(request)
    val error = playback.aboutError
    LoadAhead(related, list)
    FeedVideos(list, dark, edges, start) {
        wide("details", "details") { Details(playback, video, light, standing, describe, channel) }
        entries(light, request != null, list, related.items, { it.id }, "video", { index, row -> FeedShape(light, index, row, dark) }) {
            LocalTitles.current.Ask(it.id)
            FeedVideo(it, selection, dark) { video -> playback.open(video) }
        }
        if (!none) wide("rest") { Rest(related, light, Missing.Videos, dark, Modifier.fillMaxWidth()) }
    }
    if (none) Box(
        Modifier.padding(bottom = edges.calculateBottomPadding()).underHead(list, edges.calculateTopPadding() + UNDER_ROW),
        Alignment.Center,
    ) {
        if (error != null) {
            // A download played without a network misses nothing it was opened for.
            if (playback.about == null) ShowAtTop(error)
            Retry(bodyType.copy(dark.text), playback::loadAbout)
        } else if (playback.about == null) Late(light, dark, playback::loadAbout)
        else Rest(related, light, Missing.Videos, dark, Modifier)
    }
}

@Composable
private fun Details(playback: Playback, video: Video?, light: Light, standing: () -> Float, describe: () -> Unit, channel: (Video) -> Unit) =
    // The 48 dp touch area of the buttons overlaps the one of the title where neither shows anything.
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy((-6).dp)) {
        val known = playback.queue.current?.kept()?.result()
        val about = playback.about
        val waits = playback.asking != null
        // Opened by a link, nothing is known of a video that failed.
        if (playback.stopped && !waits && known?.title.isNullOrEmpty()) return@Column
        val title = remember { MutableInteractionSource() }
        val pressed by title.collectIsPressedAsState()
        val strength by animateFloatAsState(if (pressed) 0.55f else 1f)
        val description = stringResource(R.string.description)
        Row(
            Modifier
                .clickable(title, LocalIndication.current, video != null, onClickLabel = description, role = Role.Button, onClick = describe)
                .graphicsLayer { alpha = strength * standing() }
                .padding(vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val name = known?.title.orEmpty()
                key(playback.id) {
                    Part(name.isNotEmpty() || !waits, waits, { Bar(light, titleType, dark, Modifier.fillMaxWidth(0.7f)) }) {
                        BasicText(name, style = titleStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                    }
                    val later = playback.notStarted
                    val facts = if (later != null) listOf(announced(later.start)?.short ?: UPCOMING) else listOfNotNull(about?.views ?: playback.views, (about?.age ?: known?.age)?.let { if (playback.live) stringResource(if (millisOf(it) == null) R.string.live_since else R.string.live_for, it) else it })
                    Part(later != null || facts.size == 2 || !waits, waits, { Bar(light, metaType, dark, Modifier.padding(top = 3.dp).width(112.dp)) }) {
                        // An empty text keeps the height of the line.
                        Facts(facts.ifEmpty { listOf("") }, dark, Modifier.padding(top = 3.dp))
                    }
                }
            }
            Image(painterResource(R.drawable.ic_more), null, colorFilter = ColorFilter.tint(dark.secondary))
        }
        Row(Modifier.widthIn(max = 480.dp).height(48.dp), Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).pill(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(video != null, stringResource(R.string.channel), Role.Button) { video?.let(channel) }
                        .height(48.dp)
                        .padding(start = 4.dp, end = 8.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    key(playback.id) { RoundedImage(playback.picture ?: about?.avatar, 14.dp, { hairline }, Modifier.size(28.dp)) }
                    BasicText(video?.author ?: known?.channel.orEmpty(), style = buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                }
                Divider { hairline }
                key(playback.id) { Subscribe(playback, video) }
            }
            key(playback.id) {
                Thumbs(playback.shelves, about?.likes, playback.dislikes?.ifEmpty { null }, onSheet, { raised }, waits, playback.dislikes == null) { playback.tap(it) }
            }
            Save(playback)
        }
    }

@Composable
fun Divider(colour: () -> Color) = Box(Modifier.size(1.dp, 18.dp).ground(colour = colour))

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

/** Opens the lists to choose from, or switches Saved if the settings say so. */
@Composable
fun Modifier.saves(playback: Playback): Modifier {
    val mine = LocalMyLists.current
    val on = Shelf.Saved in playback.shelves.orEmpty()
    val atOnce = LocalSettings.current[bookmark] == Bookmarking.Save
    return semantics { selected = on }.clickable(playback.shelves != null, stringResource(if (atOnce) R.string.saved else R.string.save_to), Role.Button) {
        playback.listed?.run { if (atOnce) tap(Shelf.Saved) else mine.ask(ids, videos) }
    }
}

/** Nothing can be chosen while [chosen] is unknown. A number that is still awaited has its place. */
@Composable
fun Thumbs(chosen: Set<Shelf>?, likes: String?, dislikes: String?, colours: Colours, fill: () -> Color, awaitsLikes: Boolean = false, awaitsDislikes: Boolean = false, tap: (Shelf) -> Unit) =
    Row(Modifier.pill(fill), verticalAlignment = Alignment.CenterVertically) {
        Thumb(Shelf.Liked, chosen, tap, likes, colours, PaddingValues(start = 12.dp, end = 8.dp), awaitsLikes)
        Divider { colours.chosen }
        Thumb(Shelf.Disliked, chosen, tap, dislikes, colours, PaddingValues(start = 8.dp, end = 12.dp), awaitsDislikes)
    }

/** The chosen thumb hops and fills, the other one steps back. Taken back, it sinks and drains. Without [edges] the number stands below it and keeps its place while there is none. */
@Composable
fun Thumb(shelf: Shelf, chosen: Set<Shelf>?, tap: (Shelf) -> Unit, count: String?, colours: Colours, edges: PaddingValues? = null, waiting: Boolean = false) {
    val on = shelf in chosen.orEmpty()
    val down = shelf == Shelf.Disliked
    val behind = (if (down) Shelf.Liked else Shelf.Disliked) in chosen.orEmpty()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // A stored choice stands from the start; only a new one moves the thumbs.
    val motion = remember(chosen == null) { ThumbMotion(on, scope) }
    LaunchedEffect(on) { motion.turn(on) }
    val strength by key(chosen == null) { animateFloatAsState(if (behind) 0.4f else 1f, if (behind) spring() else tween(180, easing = LinearEasing)) }
    val button = Modifier
        .selectable(on, enabled = chosen != null, role = Role.Button) {
            haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
            tap(shelf)
            motion.turn()
        }
        .graphicsLayer { alpha = strength }
    val icon = @Composable {
        val hand = painterResource(R.drawable.ic_hand)
        val tint = ColorFilter.tint(colours.text)
        Image(
            painterResource(R.drawable.ic_like),
            stringResource(if (down) R.string.dislike else R.string.like),
            Modifier
                .graphicsLayer {
                    val hop = motion.hop.value
                    val dip = motion.dip.value
                    rotationZ = (if (down) 180 else 0) - 16 * hop + 12 * dip
                    scaleX = 1 + 0.25f * hop - 0.12f * dip
                    scaleY = scaleX
                    translationY = (if (down) -1.6f else 1.6f).dp.toPx() * dip
                }
                .drawWithContent {
                    drawContent()
                    // The hand reaches from 0.09 to 0.9 of the height.
                    clipRect(top = size.height * (0.9f - 0.81f * motion.fill.value)) { with(hand) { draw(size, colorFilter = tint) } }
                },
            colorFilter = tint,
        )
    }
    if (edges == null) Column(button.size(48.dp, 56.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        icon()
        val style = labelType.copy(colours.text, fontWeight = FontWeight.SemiBold)
        Part(count != null, true, { BasicText("", style = style) }) { BasicText(count.orEmpty(), style = style, maxLines = 1) }
    } else Row(button.animateContentSize().height(48.dp).padding(edges), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        icon()
        val held = remember { waiting }
        if (count != null || waiting) Box(Modifier.widthIn(min = if (held) 36.dp else 0.dp)) {
            Part(count != null) { BasicText(count.orEmpty(), style = buttonType.copy(colours.text), maxLines = 1) }
        }
    }
}

/** Each part goes on from where it is, so a tap in the middle never makes the thumb jump. */
private class ThumbMotion(private var on: Boolean, private val scope: CoroutineScope) {
    val fill = Animatable(if (on) 1f else 0f)
    val hop = Animatable(0f)
    val dip = Animatable(0f)

    fun turn(on: Boolean = !this.on) {
        if (on == this.on) return
        this.on = on
        scope.launch { fill.animateTo(if (on) 1f else 0f, tween(if (on) 200 else 240, easing = { 1 - (1 - it).pow(2.2f) })) }
        scope.launch { if (on) hop.hop() else dip.animateTo(0f, spring(0.6f, 256f), 29.4f) }
    }
}

@Composable
private fun Subscribe(playback: Playback, video: Video?) = Box(Modifier.size(48.dp)) {
    val on = video?.let { playback.subscribed(it.channel) }
    Part(on != null) {
        if (on != null) SubscribeButton(on, stringResource(if (on) R.string.subscribed else R.string.subscribe), dark) { playback.subscribe(video.channel, video.author, !on) }
    }
}

/** A check while subscribed, otherwise a plus. On a [pill], if it has one, the plus stands with its word. */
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
            .then(if (pill != null) Modifier.pill(pill).padding(horizontal = 8.dp) else Modifier.width(48.dp))
            .height(48.dp),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) {
        if (pill != null) AnimatedVisibility(!on) { Spacer(Modifier.width(4.dp)) }
        Added(on, hop, colours)
        if (pill != null) AnimatedVisibility(!on, Modifier.clearAndSetSemantics {}) {
            BasicText(stringResource(R.string.subscribe), Modifier.padding(horizontal = 8.dp), buttonType.copy(colours.text), maxLines = 1)
        }
    }
}

/** Swings when it is turned on. On a [pill], round without a [text]. */
@Composable
fun BellButton(on: Boolean, label: String, colours: Colours, pill: () -> Color, modifier: Modifier = Modifier, text: String? = null, tap: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    val filled by animateFloatAsState(if (on) 1f else 0f)
    Row(
        modifier
            .toggleable(on, role = Role.Switch) {
                haptics.performHapticFeedback(if (on) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
                tap()
                if (!on) scope.launch { hop.hop() }
            }
            .semantics { contentDescription = label }
            .pill(pill)
            .then(if (text == null) Modifier.width(36.dp) else Modifier.padding(horizontal = 16.dp))
            .height(48.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        Box(
            Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0.14f)
                rotationZ = 24 * hop.value
            },
        ) {
            Icon(R.drawable.ic_bell, null, colours.secondary, Modifier.graphicsLayer { alpha = 1 - filled })
            Icon(R.drawable.ic_bell_on, null, colours.text, Modifier.graphicsLayer { alpha = filled })
        }
        if (text != null) BasicText(text, style = buttonType.copy(colours.text), maxLines = 1)
    }
}
