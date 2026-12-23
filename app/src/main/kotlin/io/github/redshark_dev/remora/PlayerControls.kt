package io.github.redshark_dev.remora

import android.view.ViewConfiguration
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Size as CoilSize
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.Storyboard
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val SKIP_SECONDS = 10
private val shade = Color(0x80000000)
private val noteStyle = TextStyle(Color.White, 16.sp, FontWeight.SemiBold, lineHeight = 22.sp, fontFeatureSettings = "tnum", shadow = Shadow(shade, blurRadius = 12f))
private val timeStyle = TextStyle(Color.White, 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")

fun clock(millis: Long): String {
    val seconds = millis / 1000
    val (hours, minutes) = seconds / 3600 to seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60) else "%d:%02d".format(minutes, seconds % 60)
}

/** The duration is negative while it is unknown. */
fun skipTo(position: Long, duration: Long, seconds: Int): Long {
    val to = (position + seconds * 1000L).coerceAtLeast(0)
    return if (duration < 0) to else to.coerceAtMost(duration)
}

/** The dimming and the play icon belong to the picture, so the player draws them and they turn with it. */
class Controls(shown: Boolean) {
    var shown by mutableStateOf(shown)
    var scrubbing by mutableStateOf(false)
    val press = MutableInteractionSource()
}

@Composable
fun BoxScope.PlayerControls(playback: Playback, playing: Boolean, loading: Boolean, ended: Boolean, controls: Controls, fullscreen: Fullscreen) {
    val player = playback.player
    var fast by remember { mutableStateOf(false) }
    var skipped by remember { mutableIntStateOf(0) }
    LaunchedEffect(ended) { if (ended) controls.shown = true }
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

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.controls)
    Box(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = label
                onClick {
                    if (playback.error != null) playback.retry() else controls.shown = !controls.shown
                    true
                }
            }
            .pointerInput(player) {
                var last = 0
                var toggle: Job? = null
                var tappedAt = 0L
                detectTapGestures(
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (fast) {
                                fast = false
                                player.setPlaybackSpeed(1f)
                            }
                        }
                    },
                    onLongPress = {
                        if (player.isPlaying) {
                            fast = true
                            controls.shown = false
                            player.setPlaybackSpeed(2f)
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onTap = {
                        val side = if (it.x < size.width / 3) -1 else if (it.x > size.width * 2 / 3) 1 else 0
                        val now = System.nanoTime() / 1_000_000
                        val again = side != 0 && side == last && (skipped != 0 || now - tappedAt < ViewConfiguration.getDoubleTapTimeout())
                        last = side
                        tappedAt = now
                        toggle?.cancel()
                        when {
                            playback.error != null -> playback.retry()
                            again -> {
                                if (player.playWhenReady) controls.shown = false
                                skipped = (if (skipped * side > 0) skipped else 0) + side * SKIP_SECONDS
                                player.seekTo(skipTo(player.currentPosition, player.duration, side * SKIP_SECONDS))
                            }
                            side == 0 -> controls.shown = !controls.shown
                            else -> toggle = scope.launch {
                                delay(ViewConfiguration.getDoubleTapTimeout().toLong())
                                controls.shown = !controls.shown
                            }
                        }
                    },
                )
            },
    )

    val failed = playback.error
    AnimatedVisibility(controls.shown && failed == null, Modifier.matchParentSize(), fadeIn(), fadeOut()) {
        val rest by animateFloatAsState(if (controls.scrubbing) 0f else 1f)
        Box(Modifier.fillMaxSize()) {
            val action = stringResource(if (playing) R.string.pause else R.string.play)
            Box(
                Modifier.align(Alignment.Center).size(64.dp).semantics { contentDescription = action }.clickable(controls.press, null) {
                    if (ended) player.seekTo(0)
                    player.playWhenReady = ended || !player.playWhenReady
                },
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (fullscreen.on) Modifier.safeDrawingPadding().padding(bottom = 32.dp) else Modifier)
                    .padding(end = 4.dp, bottom = 8.dp)
                    .graphicsLayer { alpha = rest }
                    .size(48.dp)
                    .clickable(onClick = fullscreen::toggle),
                Alignment.Center,
            ) {
                Image(
                    painterResource(if (fullscreen.on) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                    stringResource(if (fullscreen.on) R.string.leave_fullscreen else R.string.fullscreen),
                    Modifier.size(24.dp),
                )
            }
        }
    }
    if (failed == null && (controls.shown || !fullscreen.on)) playback.video?.let { Progress(player, it.storyboard, controls, fullscreen.on) }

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
                noteStyle,
            )
        }
    }
    AnimatedVisibility(fast, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
        val time by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)))
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0x4D000000), Color.Transparent)))
                .padding(top = 12.dp, bottom = 40.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            BasicText(stringResource(R.string.double_speed), style = noteStyle)
            Chevrons(2, back = false) { 0.5f + 0.5f * cos(2 * PI.toFloat() * (time - it / 3f)) }
        }
    }

    AnimatedVisibility(loading && failed == null, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) { Spinner() }
    AnimatedContent(failed, Modifier.align(Alignment.Center), { fadeIn() togetherWith fadeOut() using null }, Alignment.Center) {
        if (it == null) return@AnimatedContent
        Column(
            Modifier.padding(horizontal = 24.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterHorizontally,
        ) {
            if (playback.offline) Image(painterResource(R.drawable.ic_offline), null, Modifier.size(32.dp))
            BasicText(it, style = noteStyle.copy(textAlign = TextAlign.Center))
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .clickable(onClick = playback::retry)
                    .background(Color.White, RoundedCornerShape(10.dp))
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 24.dp),
                Alignment.Center,
            ) {
                BasicText(stringResource(R.string.try_again), style = TextStyle(Color.Black, 16.sp, FontWeight.SemiBold, lineHeight = 22.sp))
            }
        }
    }
}

@Composable
private fun Spinner() {
    val label = stringResource(R.string.loading)
    val turn = rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Spacer(
        Modifier
            .size(64.dp)
            .semantics { contentDescription = label }
            .graphicsLayer { rotationZ = turn.value }
            .drawBehind {
                val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                inset(stroke.width) {
                    drawCircle(Color.Black, alpha = 0.15f, style = Stroke(2 * stroke.width))
                    drawCircle(Color.White, alpha = 0.3f, style = stroke)
                    drawArc(Color.White, -90f, 90f, useCenter = false, style = stroke)
                }
            },
    )
}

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
            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                repeat(count) {
                    translate(it * 10.dp.toPx()) { drawPath(shape, Color.White, 0.35f + 0.65f * lit(it).coerceIn(0f, 1f), stroke) }
                }
            }
        },
)

@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.Progress(player: ExoPlayer, storyboard: Storyboard?, controls: Controls, fullscreen: Boolean) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var dragged by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    fun seek(to: Long) {
        player.seekTo(to)
        position = to
    }
    val fraction = { if (controls.scrubbing) dragged else if (duration > 0) position.toFloat() / duration else 0f }
    val shown = controls.shown
    val strength by animateFloatAsState(if (shown) 1f else 0f)
    val preview by animateFloatAsState(if (controls.scrubbing) 1f else 0f, tween(120))
    val inset = if (fullscreen) Modifier.safeDrawingPadding().padding(horizontal = 16.dp) else Modifier
    val label = stringResource(R.string.position)
    Box(Modifier.matchParentSize().then(inset)) {
        val time by remember { derivedStateOf { clock(position) to clock(duration) } }
        BasicText(
            stringResource(R.string.time, time.first, time.second),
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (fullscreen) 0.dp else 16.dp, bottom = if (fullscreen) 54.dp else 22.dp)
                .graphicsLayer { alpha = strength * (1 - preview) },
            timeStyle,
        )
        if (shown) Preview(storyboard, controls, if (fullscreen) 42.dp else 16.dp, { preview }, { dragged }, { duration })
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = if (fullscreen) 0.dp else 24.dp)
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction(), 0f..1f)
                    setProgress { seek((it * duration).toLong()); true }
                }
                .then(
                    if (!shown) Modifier else Modifier.pointerInput(player) {
                        awaitEachGesture {
                            fun follow(x: Float) {
                                dragged = (x / size.width).coerceIn(0f, 1f)
                                player.seekTo((dragged * duration).toLong())
                            }
                            val down = awaitFirstDown()
                            down.consume()
                            if (duration == 0L) return@awaitEachGesture
                            val before = player.currentPosition
                            var finished = false
                            player.isScrubbingModeEnabled = true
                            follow(down.position.x)
                            controls.scrubbing = true
                            try {
                                finished = horizontalDrag(down.id) {
                                    follow(it.position.x)
                                    it.consume()
                                }
                            } finally {
                                player.isScrubbingModeEnabled = false
                                seek(if (finished) (dragged * duration).toLong() else before)
                                controls.scrubbing = false
                            }
                        }
                    },
                )
                .drawBehind {
                    val bar = Size(size.width, (2 + 2 * strength + 3 * preview).dp.toPx())
                    val top = Offset(0f, if (fullscreen) center.y - bar.height / 2 else center.y - bar.height)
                    val round = CornerRadius(if (fullscreen) bar.height / 2 else 0f)
                    drawRoundRect(Color.White, top, bar, round, alpha = 0.3f)
                    drawRoundRect(Color.White, top, bar.copy(width = bar.width * fraction()), round)
                    drawCircle(Color.White, (7 + 2 * preview).dp.toPx() * strength, Offset(bar.width * fraction(), top.y + bar.height / 2))
                },
        )
    }
}

/** Everything that follows the finger is read while drawing, so a drag never recomposes. */
@Composable
private fun BoxScope.Preview(
    storyboard: Storyboard?,
    controls: Controls,
    above: Dp,
    visible: () -> Float,
    fraction: () -> Float,
    duration: () -> Long,
) {
    val context = LocalContext.current
    val position = { (fraction() * duration()).toLong() }
    val sheets = remember(storyboard) { mutableStateMapOf<Int, ImageBitmap>() }
    LaunchedEffect(storyboard, controls.scrubbing) {
        if (storyboard == null || !controls.scrubbing) return@LaunchedEffect
        val images = SingletonImageLoader.get(context)
        snapshotFlow { storyboard.tile(position(), duration()).sheet }.collectLatest { number ->
            val nearby = listOf(number, number + 1, number - 1)
            sheets.keys.retainAll(nearby)
            for (near in nearby - sheets.keys) {
                val request = ImageRequest.Builder(context).data(storyboard.sheet(near) ?: continue).size(CoilSize.ORIGINAL).build()
                sheets[near] = images.execute(request).image?.toBitmap()?.asImageBitmap() ?: continue
            }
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
                        translationX = (fraction() * constraints.maxWidth - preview.width / 2).coerceIn(edge, last)
                        alpha = visible()
                    }
                }
            }
            .width(128.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        storyboard?.let {
            Spacer(
                Modifier
                    .heightIn(max = 96.dp)
                    .aspectRatio(it.width.toFloat() / it.height)
                    .shadow(8.dp, RoundedCornerShape(8.dp))
                    .drawBehind {
                        val tile = it.tile(position(), duration())
                        val sheet = sheets[tile.sheet] ?: return@drawBehind drawRect(Color(0xFF1C1C1C))
                        drawImage(
                            sheet,
                            IntOffset(tile.x, tile.y),
                            IntSize(it.width, it.height),
                            dstSize = size.roundToIntSize(),
                        )
                    },
            )
        }
        Spacer(
            Modifier.fillMaxWidth().height(18.dp).drawBehind {
                val text = measurer.measure(clock(position()), timeStyle)
                drawText(text, topLeft = Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2))
            },
        )
    }
}
