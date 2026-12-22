package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.graphics.Rect
import android.text.format.DateUtils
import android.util.Rational
import android.view.SurfaceView
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import kotlinx.coroutines.delay

private val muted = Color(0xFFA0A0A0)

@Composable
fun PlayerScreen(playback: Playback, inPictureInPicture: Boolean) {
    val player = playback.player
    var size by remember { mutableStateOf(player.videoSize) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var buffering by remember { mutableStateOf(false) }
    var visibleId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                size = player.videoSize
                playing = player.isPlaying
                buffering = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
            }

            override fun onRenderedFirstFrame() {
                visibleId = playback.id
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val ratio = if (size == VideoSize.UNKNOWN) 16f / 9 else size.width * size.pixelWidthHeightRatio / size.height
    var bounds by remember { mutableStateOf(Rect()) }
    val activity = LocalActivity.current!!
    DisposableEffect(activity, playing, ratio, bounds) {
        // Android refuses windows that are narrower or wider than this.
        val window = Rational((ratio.coerceIn(0.42f, 2.39f) * 1000).toInt(), 1000)
        val params = PictureInPictureParams.Builder().setAspectRatio(window).setSourceRectHint(bounds)
        activity.setPictureInPictureParams(params.setAutoEnterEnabled(playing).build())
        onDispose { activity.setPictureInPictureParams(params.setAutoEnterEnabled(false).build()) }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val playPause = stringResource(if (playing) R.string.pause else R.string.play)
        Box(
            Modifier.weight(1f, fill = false).fillMaxWidth().clickable(onClickLabel = playPause) {
                when {
                    playback.error != null -> playback.retry()
                    player.playbackState == Player.STATE_ENDED -> player.seekTo(0)
                    else -> player.playWhenReady = !player.playWhenReady
                }
            },
            Alignment.Center,
        ) {
            AndroidView(
                { SurfaceView(it).also(player::setVideoSurfaceView) },
                Modifier.aspectRatio(ratio).onGloballyPositioned { bounds = it.boundsInWindow().toAndroidRectF().toRect() },
                onRelease = player::clearVideoSurfaceView,
            ) { it.keepScreenOn = playing }
            if (visibleId != playback.id) Box(Modifier.matchParentSize().background(Color.Black))
            val status = when {
                playback.error != null -> stringResource(R.string.retry, playback.error!!)
                playback.video == null || buffering -> stringResource(R.string.loading)
                !playing -> stringResource(R.string.paused)
                else -> null
            }
            status?.let {
                BasicText(it, Modifier.background(Color(0xB3000000)).padding(12.dp), TextStyle(Color.White, 16.sp))
            }
        }
        if (!inPictureInPicture) playback.video?.let {
            SeekBar(player, playing)
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                BasicText(it.title, style = TextStyle(Color.White, 18.sp, FontWeight.SemiBold))
                BasicText(it.author, style = TextStyle(muted, 14.sp))
            }
        }
    }
}

@Composable
private fun SeekBar(player: Player, playing: Boolean) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(0) }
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
    val label = stringResource(R.string.position)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction(), 0f..1f)
                    setProgress { seek(it); true }
                }
                .pointerInput(player) {
                    awaitEachGesture {
                        fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                        val down = awaitFirstDown()
                        dragged = at(down.position.x)
                        val finished = horizontalDrag(down.id) {
                            dragged = at(it.position.x)
                            it.consume()
                        }
                        if (finished) seek(dragged)
                        dragged = Float.NaN
                    }
                }
                .drawBehind {
                    val bar = Size(size.width, 4.dp.toPx())
                    val top = center.copy(x = 0f, y = center.y - bar.height / 2)
                    drawRect(Color(0xFF404040), top, bar)
                    drawRect(Color.White, top, bar.copy(width = bar.width * fraction()))
                },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            val style = TextStyle(muted, 13.sp, fontFeatureSettings = "tnum")
            BasicText(DateUtils.formatElapsedTime((fraction() * duration).toLong() / 1000), style = style)
            BasicText(DateUtils.formatElapsedTime(duration / 1000), style = style)
        }
    }
}
