package io.github.redshark_dev.remora

import android.view.ViewConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SKIP_SECONDS = 10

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
    LaunchedEffect(skipped) {
        if (skipped != 0) {
            delay(700)
            skipped = 0
        }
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
                                controls.shown = false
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
        val button = Modifier.clip(RoundedCornerShape(10.dp))
        Box(Modifier.fillMaxSize()) {
            if (!loading) {
                val action = stringResource(if (playing) R.string.pause else R.string.play)
                Box(
                    Modifier.align(Alignment.Center).size(64.dp).then(button).semantics { contentDescription = action }.clickable {
                        if (ended) player.seekTo(0)
                        player.playWhenReady = ended || !player.playWhenReady
                    },
                )
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (fullscreen.on) Modifier.safeDrawingPadding().padding(bottom = 32.dp) else Modifier)
                    .padding(end = 4.dp, bottom = 8.dp)
                    .graphicsLayer { alpha = rest }
                    .size(48.dp)
                    .then(button)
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
    if (playback.video != null && failed == null && (controls.shown || !fullscreen.on)) Progress(player, playing, controls.shown, fullscreen.on) { controls.scrubbing = it }

    val note = when {
        failed != null -> stringResource(R.string.retry, failed)
        loading -> stringResource(R.string.loading)
        fast -> stringResource(R.string.double_speed)
        skipped != 0 -> stringResource(R.string.skipped, skipped)
        else -> null
    }
    note?.let {
        val place = when {
            failed != null || loading -> Alignment.Center
            fast -> Alignment.TopCenter
            skipped < 0 -> Alignment.CenterStart
            else -> Alignment.CenterEnd
        }
        BasicText(
            it,
            Modifier
                .align(place)
                .padding(horizontal = if (failed != null || loading || fast) 0.dp else 48.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xCC000000))
                .padding(12.dp, 8.dp),
            TextStyle(Color.White, 16.sp, FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun BoxScope.Progress(player: Player, playing: Boolean, shown: Boolean, fullscreen: Boolean, onScrub: (Boolean) -> Unit) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var dragged by remember { mutableFloatStateOf(Float.NaN) }
    LaunchedEffect(playing) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    fun seek(fraction: Float) {
        player.seekTo((fraction * player.duration.coerceAtLeast(0)).toLong())
        position = player.currentPosition
    }
    val fraction = { if (!dragged.isNaN()) dragged else if (duration > 0) position.toFloat() / duration else 0f }
    val strength by animateFloatAsState(if (shown) 1f else 0f)
    val inset = if (fullscreen) Modifier.safeDrawingPadding().padding(horizontal = 16.dp) else Modifier
    val label = stringResource(R.string.position)
    Box(Modifier.matchParentSize().then(inset)) {
        BasicText(
            stringResource(R.string.time, clock((fraction() * duration).toLong()), clock(duration)),
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (fullscreen) 0.dp else 16.dp, bottom = if (fullscreen) 54.dp else 22.dp)
                .graphicsLayer { alpha = strength },
            TextStyle(Color.White, 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = if (fullscreen) 0.dp else 24.dp)
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction(), 0f..1f)
                    setProgress { seek(it); true }
                }
                .then(
                    if (!shown) Modifier else Modifier.pointerInput(player) {
                        awaitEachGesture {
                            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                            val down = awaitFirstDown()
                            down.consume()
                            dragged = at(down.position.x)
                            onScrub(true)
                            val finished = horizontalDrag(down.id) {
                                dragged = at(it.position.x)
                                it.consume()
                            }
                            if (finished) seek(dragged)
                            dragged = Float.NaN
                            onScrub(false)
                        }
                    },
                )
                .drawBehind {
                    val bar = Size(size.width, (2 + 2 * strength).dp.toPx())
                    val top = Offset(0f, if (fullscreen) center.y - bar.height / 2 else center.y - bar.height)
                    drawRect(Color.White, top, bar, alpha = 0.3f)
                    drawRect(Color.White, top, bar.copy(width = bar.width * fraction()))
                    drawCircle(Color.White, 7.dp.toPx() * strength, Offset(bar.width * fraction(), top.y + bar.height / 2))
                },
        )
    }
}
