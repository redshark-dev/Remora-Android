package io.github.redshark_dev.remora

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.redshark_dev.remora.youtube.Chapter
import io.github.redshark_dev.remora.youtube.NotStarted
import io.github.redshark_dev.remora.youtube.Storyboard
import io.github.redshark_dev.remora.youtube.Video
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val OFFER_MS = 5_000L
private val shade = Color(0x80000000)
val videoNoteStyle = bodyType.copy(Color.White, fontWeight = FontWeight.SemiBold, fontFeatureSettings = DIGITS, shadow = Shadow(shade, blurRadius = 12f))
val onVideoStyle = titleType.copy(videoNoteStyle.color, shadow = videoNoteStyle.shadow)
private val timeStyle = timeType.copy(videoNoteStyle.color, fontFeatureSettings = DIGITS, shadow = videoNoteStyle.shadow)
private const val MAGNIFIED = 8

/** How near the highlight a finger jumps to it. */
private val SNAP = 8.dp

/** Shows and hides the controls. */
val blink = tween<Float>(80, easing = LinearOutSlowInEasing)

/** In a shorter video a finger is precise enough without the magnifier. */
private const val MAGNIFIABLE = 5 * 60_000L

fun clock(millis: Long): String {
    val seconds = millis / 1000
    val (hours, minutes) = seconds / 3600 to seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60) else "%d:%02d".format(minutes, seconds % 60)
}

/** -1 before the first one. */
fun List<Chapter>.at(position: Long) = indexOfLast { it.second * 1000L <= position }

/** The duration is negative while it is unknown. */
fun skipTo(position: Long, duration: Long, seconds: Int): Long {
    val to = (position + seconds * 1000L).coerceAtLeast(0)
    return if (duration < 0) to else to.coerceAtMost(duration)
}

/** Where each chapter starts and ends on the line. A short one gets a smaller gap, so it never disappears. */
fun segments(starts: List<Float>, end: Float, gap: Float) = starts.mapIndexed { index, start ->
    val next = starts.getOrNull(index + 1) ?: return@mapIndexed start to end
    start to next - minOf(gap, (next - start) / 2)
}

/** Seeking back must not forget what was loaded before. */
fun List<LongRange>.with(part: LongRange): List<LongRange> {
    val (touching, apart) = partition { it.first <= part.last && part.first <= it.last }
    val joined = touching.plusElement(part)
    return apart.plusElement(joined.minOf { it.first }..joined.maxOf { it.last })
}

/** Has to see a finger before the buttons do. */
fun Modifier.notes(controls: Controls) = pointerInput(controls) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
        controls.quick = down.uptimeMillis - controls.tappedAt < viewConfiguration.doubleTapTimeoutMillis
    }
}

/** The dimming and the play icon belong to the picture, so the player draws them and they turn with it. */
class Controls(private val lock: Lock, shown: Boolean) {
    private var wanted by mutableStateOf(shown)

    /** Once unlocked, they are as they would have been. */
    var shown
        get() = wanted && !lock.on
        set(shown) {
            wanted = shown
        }
    var scrubbing by mutableStateOf(false)
    var tappedAt = 0L
    /** Whether the finger came down so soon after the last tap that both belong together. */
    var quick = false
    var side = 0
    var toggled = false
    val press = MutableInteractionSource()
}

@Composable
fun BoxScope.PlayerControls(playback: Playback, playing: Boolean, loading: Boolean, ended: Boolean, controls: Controls, fullscreen: Fullscreen, mini: Mini, loaded: () -> List<LongRange>, covered: () -> Float, beside: Boolean, showDescription: (() -> Unit)?, showComments: (() -> Unit)?, showQueue: () -> Unit, showChapters: () -> Unit, showSettings: () -> Unit) {
    val player = playback.player
    val settings = LocalSettings.current
    val locks = fullscreen.on && settings[Switch.LockInFullscreen]
    val icons = if (fullscreen.on) 2 + listOf(locks, showComments != null).count { it } else 1
    var skipped by remember { mutableIntStateOf(0) }
    LaunchedEffect(ended, playback.following == null) { if (ended) controls.shown = playback.following == null }
    LaunchedEffect(playback.offer) { if (playback.offer != null) controls.shown = false }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(controls.shown, playing, controls.scrubbing) {
        if (controls.shown && playing && !controls.scrubbing) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(3_000, containsControls = true) ?: 3_000)
            controls.shown = false
        }
    }
    val run = remember { Animatable(0f) }
    val seen = remember { Animatable(0f) }
    LaunchedEffect(skipped) {
        if (skipped == 0) return@LaunchedEffect
        launch {
            run.snapTo(0f)
            run.animateTo(1f, tween(700, easing = LinearEasing))
        }
        seen.snapTo(1f)
        delay(700)
        seen.animateTo(0f, tween(200))
        skipped = 0
    }

    fun quick() = skipped != 0 || controls.quick
    fun tap(side: Int) {
        val again = side != 0 && side == controls.side && quick() && playback.canSkip(side)
        controls.side = side
        controls.tappedAt = SystemClock.uptimeMillis()
        controls.quick = false
        when {
            playback.stopped -> playback.retry()
            playback.asks -> {
                playback.decline()
                controls.toggled = false
            }
            again -> {
                // The first tap already showed or hid them.
                if (player.playWhenReady) controls.shown = false else if (controls.toggled) controls.shown = !controls.shown
                controls.toggled = false
                val jump = side * settings[doubleTap].seconds
                skipped = (if (skipped * side > 0) skipped else 0) + jump
                player.seekTo(skipTo(player.currentPosition, playback.length, jump))
            }
            else -> {
                controls.shown = !controls.shown
                controls.toggled = true
            }
        }
    }

    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.controls)
    Box(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = label
                onClick {
                    if (playback.stopped) playback.retry() else if (playback.asks) playback.decline() else controls.shown = !controls.shown
                    true
                }
            }
            .pointerInput(player) {
                tapsAndHolds(playback, settings, haptics, { controls.shown = false }) {
                    tap(if (it.x < size.width / 3) -1 else if (it.x > size.width * 2 / 3) 1 else 0)
                }
            },
    )

    val stopped = playback.stopped
    AnimatedVisibility(controls.shown && !stopped, Modifier.matchParentSize(), fadeIn(blink), fadeOut(blink)) {
        val rest by animateFloatAsState(if (controls.scrubbing) 0f else 1f)
        Box(Modifier.fillMaxSize()) {
            val action = stringResource(if (playing) R.string.pause else R.string.play)
            Box(
                Modifier.align(Alignment.Center).size(64.dp).semantics { contentDescription = action }.clickable(controls.press, null, role = Role.Button, onClick = playback::toggle),
            )
            for ((side, icon, name) in listOf(Triple(-1, R.drawable.ic_previous, R.string.previous_video), Triple(1, R.drawable.ic_next, R.string.next_video))) {
                if ((if (side < 0) playback.queue.before else playback.queue.next) == null) continue
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .offset(x = (if (fullscreen.on) 96.dp else 76.dp) * side)
                        .graphicsLayer { alpha = rest }
                        .size(48.dp)
                        // The second tap of 2 may meet a button that the first one has just shown.
                        .clickable(role = Role.Button) { if (quick()) tap(side) else if (side < 0) playback.previous() else playback.next() },
                    Alignment.Center,
                ) { Image(painterResource(icon), stringResource(name)) }
            }
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .then(if (fullscreen.on) Modifier.safeDrawingPadding() else Modifier)
                    .padding(end = 4.dp, top = 4.dp)
                    .graphicsLayer { alpha = rest },
            ) {
                val title = playback.video?.title
                if (showDescription != null && title != null) Box(Modifier.weight(1f)) {
                    Row(
                        Modifier
                            // As with the buttons for skipping, it may be the second tap of 2.
                            .clickable(onClickLabel = stringResource(R.string.description), role = Role.Button) { if (quick()) tap(controls.side) else showDescription() }
                            .height(48.dp)
                            .padding(horizontal = 12.dp),
                        Arrangement.spacedBy(8.dp),
                        Alignment.CenterVertically,
                    ) {
                        BasicText(title, Modifier.weight(1f, fill = false), onVideoStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                        Image(painterResource(R.drawable.ic_forward), null)
                    }
                }
                Corner(R.drawable.ic_settings, R.string.video_settings, showSettings)
            }
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (fullscreen.on) Modifier.safeDrawingPadding().padding(bottom = 24.dp + 8.dp) else Modifier)
                    .padding(end = 4.dp, bottom = 8.dp)
                    .graphicsLayer { alpha = rest },
            ) {
                if (locks) Corner(R.drawable.ic_lock, R.string.lock) {
                    if (fullscreen.moving) return@Corner
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    mini.lock.on = true
                }
                if (fullscreen.on) {
                    showComments?.let {
                        val chat = playback.chat.takeIf { playback.comments == null }
                        Corner(chat?.icon ?: R.drawable.ic_comments, chat?.name ?: R.string.comments, it)
                    }
                    Corner(R.drawable.ic_lists, R.string.queue, showQueue)
                }
                Corner(if (fullscreen.on) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen, if (fullscreen.on) R.string.leave_fullscreen else R.string.fullscreen, fullscreen::toggle)
            }
        }
    }
    if (!stopped && (controls.shown || !fullscreen.on)) playback.video?.let { Progress(playback, it, playing, mini, controls, fullscreen.on, icons, loaded, covered, beside, showChapters) }

    if (skipped != 0) {
        val back = skipped < 0
        val dark = listOf(Color.Transparent, Color(0x4D000000))
        Column(
            Modifier
                .align(if (back) Alignment.CenterStart else Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(0.38f)
                .graphicsLayer { alpha = seen.value }
                .background(Brush.horizontalGradient(if (back) dark.reversed() else dark)),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Chevrons(3, back) { 1 - abs(run.value * 5 - it - 0.6f) / 1.3f }
            BasicText(
                stringResource(R.string.skipped, skipped),
                Modifier.graphicsLayer {
                    scaleX = 1 + 0.2f * (1 - 4 * run.value).coerceAtLeast(0f)
                    scaleY = scaleX
                },
                videoNoteStyle,
            )
        }
    }
    Faster(playback.held != null)
    LevelBar(fullscreen.levels)
    ZoomNote(fullscreen.zoom)

    // Above the buttons, or in their place.
    val raised by animateFloatAsState(if (controls.shown) 40f else if (mini.lock.on && mini.lock.shown) 96f else 0f, blink)
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .then(if (fullscreen.on) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).padding(bottom = 24.dp + 8.dp) else Modifier)
            .padding(bottom = 8.dp)
            .graphicsLayer { translationY = -raised.dp.toPx() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!stopped && !controls.scrubbing) playback.caption?.let { Caption(it, if (fullscreen.on) titleType else smallTitleType) }
        Pills(
            playback,
            Modifier.align(Alignment.End).then(if (fullscreen.on) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier),
            room = if (controls.shown && !fullscreen.on) 1 else 2,
        )
    }

    AnimatedVisibility(loading && !stopped, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) { Spinner(64.dp, Color.White, shadow = 0.15f) }
    AnimatedContent(playback.offer.takeIf { !stopped }, Modifier.align(Alignment.Center), { fadeIn(blink) togetherWith fadeOut(blink) using null }, Alignment.Center) {
        if (it != null) Offered(it, playback)
    }
    AnimatedContent(playback.following, Modifier.align(Alignment.Center), { fadeIn(blink) togetherWith fadeOut(blink) using null }, Alignment.Center) {
        if (it != null) Following(it, playback, !mini.lock.on)
    }
    Stopped(playback)
}

/** Why the video does not play: it failed, or it has yet to start. */
@Composable
fun BoxScope.Stopped(playback: Playback) {
    AnimatedContent(playback.error ?: playback.notStarted, Modifier.align(Alignment.Center), { fadeIn() togetherWith fadeOut() using null }, Alignment.Center) {
        when (it) {
            is NotStarted -> {
                val start = announced(it.start)
                Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    BasicText(
                        if (start == null) stringResource(R.string.not_started) else stringResource(R.string.starts, start.day, start.time),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        videoNoteStyle.copy(textAlign = TextAlign.Center),
                    )
                    it.start?.takeUnless(::givenUp)?.let { start ->
                        val reminders = LocalReminders.current
                        val ask = rememberPermission()
                        val on = playback.id in reminders.videos
                        val label = stringResource(R.string.remind_me)
                        BellButton(on, label, dark, { raised }, text = label) {
                            reminders.remind(Reminder(playback.id ?: return@BellButton, it.video.title, it.video.author, start), !on)
                            if (!on) ask()
                        }
                    }
                }
            }
            is Message -> {
                ShowAtTop(it)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(it.text, Modifier.padding(horizontal = 24.dp), videoNoteStyle.copy(textAlign = TextAlign.Center), overflow = TextOverflow.Ellipsis, maxLines = 3)
                    Retry(videoNoteStyle, playback::retry)
                }
            }
        }
    }
}

/** Holding plays faster until the finger lets go. */
suspend fun PointerInputScope.tapsAndHolds(playback: Playback, settings: LiveSettings, haptics: HapticFeedback, onHold: () -> Unit, onTap: (Offset) -> Unit) = detectTapGestures(
    onPress = {
        try {
            tryAwaitRelease()
        } finally {
            playback.held = null
        }
    },
    onLongPress = {
        if (playback.player.isPlaying && (!playback.live || playback.behind > 0)) {
            onHold()
            playback.held = settings[holding].speed
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    },
    onTap = onTap,
)

@Composable
fun BoxScope.TopNote(shown: Boolean, top: Dp = 0.dp, content: @Composable RowScope.() -> Unit) = AnimatedVisibility(shown, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0x4D000000), Color.Transparent)))
            .padding(top = top + 12.dp, bottom = 24.dp + 16.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
        content,
    )
}

@Composable
fun BoxScope.Faster(held: Boolean, top: Dp = 0.dp) = TopNote(held, top) {
    val time by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)))
    BasicText(stringResource(LocalSettings.current[holding].label), style = videoNoteStyle)
    Chevrons(2, back = false) { 0.5f + 0.5f * cos(2 * PI.toFloat() * (time - it / 3f)) }
}

/** How much of the time since an offer came is left, from 1 to 0, and then its [end]. */
@Composable
private fun left(since: Long, end: () -> Unit): () -> Float {
    val accessibility = LocalAccessibilityManager.current
    var left by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        val time = accessibility?.calculateRecommendedTimeoutMillis(OFFER_MS, containsText = true, containsControls = true) ?: OFFER_MS
        runDown(time, since) { left = it }
        end()
    }
    return { left }
}

@Composable
private fun Offered(offer: Playback.Offer, playback: Playback) {
    val left = left(offer.since) { if (playback.offer === offer) playback.decline() }
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.clickable(role = Role.Button, onClick = playback::takeOffer),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).drawBehind { countdown(Color.White, left()) }, Alignment.Center) {
            Image(painterResource(if (offer.place == 0L) R.drawable.ic_previous else R.drawable.ic_next), null)
        }
        BasicText(if (offer.place == 0L) stringResource(R.string.from_start) else stringResource(R.string.go_on_at, clock(playback.running(offer.place))), style = videoNoteStyle)
    }
}

/** A part may run while the button for the highlight shows, so each has its place. With [room] for 1, that of the part stays: a second one would cover the button to pause. */
@Composable
fun Pills(playback: Playback, modifier: Modifier, room: Int = 2) = Column(modifier, horizontalAlignment = Alignment.End) {
    val part = (playback.skip ?: playback.skippable).takeIf { !playback.stopped }
    AnimatedContent(playback.jump.takeIf { !playback.stopped && (part == null || room > 1) }, Modifier, { fadeIn(blink) togetherWith fadeOut(blink) using null }, Alignment.BottomEnd) {
        if (it != null) Pill(stringResource(R.string.highlight_at, clock(playback.running(it.place))), R.drawable.ic_next, R.string.skip, left(it.since) { playback.forget(it) }, playback::toHighlight)
    }
    AnimatedContent(part, Modifier, { fadeIn(blink) togetherWith fadeOut(blink) using null }, Alignment.BottomEnd) {
        when (it) {
            is Playback.Skip -> Pill(ofPart(R.string.part_skipped, it.part), R.drawable.ic_undo, R.string.undo, left(it.since) { playback.forget(it) }, playback::bringBack)
            is Segment -> Skippable(it, playback)
        }
    }
}

@Composable
private fun ofPart(@StringRes text: Int, part: Segment) = stringResource(text, stringResource(part.kind.part)).replaceFirstChar(Char::uppercase)

@Composable
private fun Skippable(part: Segment, playback: Playback) {
    val player = playback.player
    fun left() = ((part.until - player.currentPosition).toFloat() / (part.until - part.from)).coerceIn(0f, 1f)
    var left by remember { mutableFloatStateOf(left()) }
    LaunchedEffect(part) {
        while (true) {
            left = left()
            if (player.isPlaying) withFrameMillis {} else delay(250)
        }
    }
    Pill(ofPart(R.string.skip_part, part), R.drawable.ic_next, R.string.skip, { left }, playback::skipPart)
}

@Composable
private fun Pill(text: String, @DrawableRes icon: Int, @StringRes action: Int, left: () -> Float, press: () -> Unit) = Row(
    Modifier
        .padding(top = 8.dp, end = 12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }
        .clip(CircleShape)
        .background(Color(0x99000000))
        .clickable(onClickLabel = stringResource(action), role = Role.Button, onClick = press)
        .padding(start = 16.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    BasicText(text, style = videoNoteStyle, maxLines = 1)
    Box(Modifier.size(48.dp).drawBehind { countdown(Color.White, left()) }, Alignment.Center) { Image(painterResource(icon), null) }
}

/** Above and below the ring is the same room, so it stands in the middle of the video. */
@Composable
private fun Following(following: Playback.Following, playback: Playback, free: Boolean) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Column(
        Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.Bottom,
        Alignment.CenterHorizontally,
    ) {
        BasicText(stringResource(R.string.next), style = metaType.copy(videoNoteStyle.color, shadow = videoNoteStyle.shadow))
        BasicText(following.video.title, style = videoNoteStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
    Box(Modifier.clickable(role = Role.Button, onClick = playback::follow).size(64.dp).drawBehind { countdown(Color.White, following.left) }, Alignment.Center) {
        Image(painterResource(R.drawable.ic_next), stringResource(R.string.next_video))
    }
    Box(Modifier.heightIn(min = 56.dp)) {
        if (free) BasicText(stringResource(R.string.cancel), Modifier.clickable(role = Role.Button, onClick = playback::decline).padding(horizontal = 24.dp, vertical = 12.dp), videoNoteStyle)
    }
}

@Composable
fun Corner(@DrawableRes icon: Int, @StringRes label: Int, press: () -> Unit) =
    Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = press), Alignment.Center) { Image(painterResource(icon), stringResource(label)) }

/** [lit] is how bright each one is, from 0 to 1, read while drawing. */
@Composable
private fun Chevrons(count: Int, back: Boolean, lit: (Int) -> Float) = Spacer(
    Modifier
        .size((count * 10).dp, 16.dp)
        .graphicsLayer { scaleX = if (back) -1f else 1f }
        .drawWithCache {
            val shape = Path().apply {
                moveTo(2.dp.toPx(), 2.dp.toPx())
                relativeLineTo(6.dp.toPx(), 6.dp.toPx())
                relativeLineTo(-6.dp.toPx(), 6.dp.toPx())
            }
            val stroke = Stroke(line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                repeat(count) {
                    translate(it * 10.dp.toPx()) { drawPath(shape, Color.White, 0.35f + 0.65f * lit(it).coerceIn(0f, 1f), stroke) }
                }
            }
        },
)

/** The line as TalkBack knows it. */
@Composable
fun Modifier.spoken(playback: Playback, position: Long, duration: Long, seek: (Long) -> Unit): Modifier {
    val label = stringResource(R.string.position)
    val spoken = when {
        !playback.live -> stringResource(R.string.time, clock(playback.running(position)), clock(playback.running(duration)))
        duration > position -> stringResource(R.string.behind_live, clock(duration - position))
        else -> stringResource(R.string.live)
    }
    return semantics {
        contentDescription = label
        stateDescription = spoken
        progressBarRangeInfo = ProgressBarRangeInfo(if (duration > 0) position.toFloat() / duration else 0f, 0f..1f)
        setProgress { seek((it * duration).toLong()); true }
    }
}

/** The video follows the finger to the [place] below it. A drag that is cancelled goes back to where it was. */
@OptIn(UnstableApi::class)
suspend fun PointerInputScope.seeks(player: ExoPlayer, ready: () -> Boolean, place: (Offset) -> Long, seek: (Long) -> Unit, scrubbing: (Boolean) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    if (!ready()) return@awaitEachGesture
    val before = player.currentPosition
    var to = place(down.position)
    var finished = false
    player.isScrubbingModeEnabled = true
    player.seekTo(to)
    scrubbing(true)
    try {
        finished = drag(down.id) {
            to = place(it.position)
            player.seekTo(to)
            it.consume()
        }
    } finally {
        player.isScrubbingModeEnabled = false
        seek(if (finished) to else before)
        scrubbing(false)
    }
}

@Composable
private fun BoxScope.Progress(
    playback: Playback,
    video: Video,
    playing: Boolean,
    mini: Mini,
    controls: Controls,
    fullscreen: Boolean,
    icons: Int,
    loaded: () -> List<LongRange>,
    covered: () -> Float,
    beside: Boolean,
    showChapters: () -> Unit,
) {
    val player = playback.player
    val chapters = playback.chapters
    val shown = controls.shown
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(video.seconds * 1000) }
    var behind by remember { mutableLongStateOf(playback.behind) }
    var dragged by remember { mutableFloatStateOf(0f) }
    var finger by remember { mutableFloatStateOf(0f) }
    var magnified by remember { mutableStateOf(false) }
    LaunchedEffect(player, mini) {
        fun look() {
            position = player.currentPosition
            // Unknown for a moment when a refused stream is loaded again.
            playback.length.let { if (it > 0) duration = it }
            behind = playback.behind
        }
        snapshotFlow { mini.small }.collectLatest { small ->
            if (small) return@collectLatest
            look()
            while (true) {
                delay(250)
                if (mini.large) look()
            }
        }
    }
    // TalkBack speaks every change, so this one does not follow the playback.
    var announced by remember(shown, playing) { mutableLongStateOf(player.currentPosition) }
    val length = if (playback.live) remember(announced, playing, shown) { playback.length } else duration
    fun seek(to: Long) {
        player.seekTo(to)
        position = to
        announced = to
    }
    val fraction = { if (controls.scrubbing) dragged else if (duration > 0) position.toFloat() / duration else 0f }
    val strength by animateFloatAsState(if (shown) 1f else 0f, blink)
    val preview by animateFloatAsState(if (controls.scrubbing) 1f else 0f, tween(120))
    val lens by animateFloatAsState(if (magnified) 1f else 0f)
    val current by remember(chapters) { derivedStateOf { chapters.at(if (controls.scrubbing) (dragged * duration).toLong() else position) } }
    val raisedChapter by animateFloatAsState(current.toFloat())
    val haptics = LocalHapticFeedback.current
    fun x(at: Float, width: Float) = lerp(at * width, finger + (at - dragged) * width * MAGNIFIED, lens)
    val inset = if (fullscreen) Modifier.safeDrawingPadding().padding(horizontal = 16.dp) else Modifier
    Box(Modifier.matchParentSize().then(inset)) {
        val time by remember { derivedStateOf { clock(playback.running(position)) to clock(playback.running(duration)) } }
        val chapter = chapters.getOrNull(current)
        val open = if (shown && chapter != null) Modifier.clickable(onClickLabel = stringResource(R.string.chapters), role = Role.Button, onClick = showChapters) else Modifier
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (fullscreen) 0.dp else 16.dp, end = 48.dp * icons + 8.dp, bottom = if (fullscreen) 48.dp + 8.dp else 24.dp)
                .graphicsLayer { alpha = strength * (1 - preview) }
                .then(open)
                .height(48.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.Bottom,
        ) {
            if (playback.live) LiveTime({ behind }, shown, playback::goLive) else BasicText(stringResource(R.string.time, time.first, time.second), style = timeStyle)
            if (chapter != null) {
                Row(Modifier.weight(1f, fill = false), Arrangement.spacedBy(4.dp)) {
                    BasicText(chapter.title, Modifier.weight(1f, fill = false), timeStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                    Image(painterResource(R.drawable.ic_more), null, Modifier.height(18.dp).requiredSize(20.dp).graphicsLayer { rotationZ = if (beside) -90f else 0f })
                }
            }
        }
        if (!playback.seekable) return@Box
        val live = stringResource(R.string.live)
        val name = { at: Long -> if (!playback.live) clock(playback.running(at)) else if (at < duration) lag(duration - at) else live }
        if (shown) Preview(video.storyboard, chapters, name, controls, if (fullscreen) 42.dp else 16.dp, { preview }, { dragged }, { x(dragged, it) }, { duration }, { lens })
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = if (fullscreen) 0.dp else 12.dp)
                .fillMaxWidth()
                .height(if (fullscreen) 48.dp else 36.dp)
                .then(
                    if (!shown) Modifier else Modifier.spoken(playback, announced, length, ::seek).pointerInput(player) {
                        // Where the finger is without the snapping, or 8× zoom could never leave the highlight.
                        var pulled = 0f
                        seeks(player, { duration > 0 }, {
                            pulled = (if (magnified) pulled + (it.x - finger) / size.width / MAGNIFIED else it.x / size.width).coerceIn(0f, 1f)
                            finger = it.x
                            if (!magnified && duration >= MAGNIFIABLE && it.y < -32.dp.toPx()) {
                                magnified = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            val mark = playback.highlight?.let { it.toFloat() / duration }
                            val to = snapped(pulled, mark, SNAP.toPx() / size.width / if (magnified) MAGNIFIED else 1)
                            if (to == mark && !(controls.scrubbing && dragged == mark)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            dragged = to
                            (to * duration).toLong()
                        }, ::seek) {
                            controls.scrubbing = it
                            if (!it) magnified = false
                        }
                    },
                )
                .drawBehind {
                    val width = size.width
                    val room = width * lerp(1f, MAGNIFIED.toFloat(), lens) / chapters.size.coerceAtLeast(1)
                    val split = (room / 4.dp.toPx() - 3).coerceIn(0f, 1f)
                    val starts = if (split == 0f || duration == 0L) listOf(0f) else listOf(0f) + chapters.drop(1).map { it.second * 1000f / duration }
                    val parts = segments(starts.map { x(it, width) }, x(1f, width), 2.dp.toPx() * split)
                    fun height(raised: Float) = (2 + (1.5f + preview) * raised * split * strength).dp.toPx()
                    val middle = 24.dp.toPx()
                    val dot = 2.dp.toPx()
                    val gap = 3.5.dp.toPx()
                    val heights = List(parts.size) { height((1 - abs(it - raisedChapter)).coerceAtLeast(0f)) }
                    val rows = if (duration == 0L) emptyList() else rows(
                        playback.parts.filter { it.from < duration }.map { x(it.from.toFloat() / duration, width) to x(it.until.toFloat() / duration, width) },
                        parts,
                        dot,
                        gap,
                    )
                    val mark = playback.highlight?.takeIf { it < duration }?.let { x(it.toFloat() / duration, width) }
                    val around = mark?.let { it - 4.5.dp.toPx() to it + 4.5.dp.toPx() }
                    val pieces = parts.map { it.beside(rows + listOfNotNull(around)) }
                    val dots = rows.map { row ->
                        val thick = heights[parts.indexOfLast { it.first <= (row.first + row.second) / 2 }.coerceAtLeast(0)]
                        row.dots(dot, gap, thick).filter { around == null || it + thick / 2 <= around.first || it - thick / 2 >= around.second }.map { Offset(it, middle) } to thick
                    }
                    fun fill(from: Float, until: Float, alpha: Float) {
                        val first = x(from, width).coerceAtLeast(0f)
                        val last = x(until, width).coerceAtMost(width)
                        pieces.forEachIndexed { index, piece ->
                            for ((start, end) in piece) {
                                val left = maxOf(start, first)
                                val right = minOf(end, last)
                                val height = heights[index]
                                if (right > left) drawRoundRect(Color.White, Offset(left, middle - height / 2), Size(right - left, height), CornerRadius(height / 2), alpha = alpha)
                            }
                        }
                        if (dots.isNotEmpty() && last > first) clipRect(first, right = last) {
                            for ((places, thick) in dots) drawPoints(places, PointMode.Points, Color.White, thick, StrokeCap.Round, alpha = alpha)
                        }
                    }
                    fill(0f, 1f, 0.25f)
                    if (duration > 0) loaded().forEach { fill(it.first.toFloat() / duration, it.last.toFloat() / duration, 0.45f) }
                    fill(0f, fraction(), 1f)
                    if (mark != null && mark in 0f..width) drawCircle(Color.White, 3.dp.toPx(), Offset(mark, middle))
                    val height = height(if (current < 0) 0f else 1f)
                    drawCircle(Color.White, ((3.5f + 1.5f * preview).dp.toPx() + height / 2) * strength * (1 - covered()), Offset(x(fraction(), width), middle))
                },
        )
    }
}

/** Stands where the time is otherwise. */
@Composable
private fun LiveTime(behind: () -> Long, shown: Boolean, goLive: () -> Unit) {
    val late by remember { derivedStateOf { behind().let { if (it > 0) lag(it) else null } } }
    val label = stringResource(R.string.go_to_live)
    val back = if (shown && late != null) Modifier.clickable(role = Role.Button, onClick = goLive).semantics { contentDescription = label } else Modifier
    Box(back.widthIn(min = 48.dp).fillMaxHeight(), Alignment.BottomStart) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LiveDot { if (late == null) Color.White else Color.White.copy(alpha = 0.5f) }
            BasicText(late ?: stringResource(R.string.live), style = timeStyle)
        }
    }
}

@Composable
fun LiveDot(colour: () -> Color) = Spacer(Modifier.size(8.dp).drawBehind { drawCircle(colour()) })

/** Everything that follows the finger is read while drawing, so a drag never recomposes. */
@Composable
private fun BoxScope.Preview(
    storyboard: Storyboard?,
    chapters: List<Chapter>,
    name: (Long) -> String,
    controls: Controls,
    above: Dp,
    visible: () -> Float,
    fraction: () -> Float,
    x: (Float) -> Float,
    duration: () -> Long,
    lens: () -> Float,
) {
    val context = LocalContext.current
    val position = { (fraction() * duration()).toLong() }
    val sheets = remember(storyboard) { mutableStateMapOf<Int, ImageBitmap>() }
    var overview by remember(storyboard) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(storyboard, controls.scrubbing) {
        if (storyboard == null || !controls.scrubbing) return@LaunchedEffect
        launch { storyboard.overview?.let { overview = context.sheet(it, 0) } }
        snapshotFlow { storyboard.tile(position(), duration()).sheet }.collectLatest { number ->
            val nearby = listOf(number, number + 1, number - 1)
            sheets.keys.retainAll(nearby)
            for (near in nearby - sheets.keys) sheets[near] = context.sheet(storyboard, near) ?: continue
        }
    }
    val measurer = rememberTextMeasurer()
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .padding(bottom = above)
            .layout { measurable, constraints ->
                val preview = measurable.measure(constraints.copy(minWidth = 0))
                val edge = 8.dp.toPx()
                val last = (constraints.maxWidth - preview.width - edge).coerceAtLeast(edge)
                layout(constraints.maxWidth, preview.height) {
                    preview.placeWithLayer(0, 0) {
                        translationX = (x(constraints.maxWidth.toFloat()) - preview.width / 2).coerceIn(edge, last)
                        alpha = visible()
                    }
                }
            }
            .width(128.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        if (duration() >= MAGNIFIABLE) Box(Modifier.clearAndSetSemantics {}, Alignment.Center) {
            Row(Modifier.graphicsLayer { alpha = 1 - lens() }, verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_more), null, Modifier.graphicsLayer { rotationZ = 180f })
                BasicText(stringResource(R.string.pull_to_zoom), style = timeStyle, maxLines = 1)
            }
            BasicText(stringResource(R.string.zoomed, MAGNIFIED), Modifier.graphicsLayer { alpha = lens() }, timeStyle)
        }
        storyboard?.let {
            Spacer(
                Modifier
                    .heightIn(max = 96.dp)
                    .aspectRatio(it.width.toFloat() / it.height)
                    .shadow(8.dp, RoundedCornerShape(8.dp))
                    .drawBehind {
                        val tile = it.tile(position(), duration())
                        val sheet = sheets[tile.sheet]
                        val coarse = overview
                        when {
                            sheet != null -> drawTile(sheet, it, tile)
                            coarse != null -> it.overview?.let { drawTile(coarse, it, it.tile(position(), duration())) }
                            else -> drawRect(Color(0xFF1C1C1C))
                        }
                    },
            )
        }
        @Composable
        fun Note(text: () -> String) = Spacer(
            Modifier.fillMaxWidth().height(18.dp).drawBehind {
                val note = measurer.measure(text(), timeStyle, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = size.width.toInt()))
                drawText(note, topLeft = Offset((size.width - note.size.width) / 2, (size.height - note.size.height) / 2))
            },
        )
        if (chapters.isNotEmpty()) Note { chapters.getOrNull(chapters.at(position()))?.title.orEmpty() }
        Note { name(position()) }
    }
}
