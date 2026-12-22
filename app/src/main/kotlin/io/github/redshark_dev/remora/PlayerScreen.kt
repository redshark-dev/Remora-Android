package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.graphics.Rect as WindowRect
import android.util.Rational
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import kotlin.math.roundToInt

private val muted = Color(0xFFA3A3A3)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(playback: Playback, inPictureInPicture: Boolean) {
    val player = playback.player
    var size by remember { mutableStateOf(player.videoSize) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var state by remember { mutableStateOf(player.playbackState) }
    var wanted by remember { mutableStateOf(player.playWhenReady) }
    var visibleId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                size = player.videoSize
                playing = player.isPlaying
                state = player.playbackState
                wanted = player.playWhenReady
            }

            override fun onRenderedFirstFrame() {
                visibleId = playback.id
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val ratio = if (size == VideoSize.UNKNOWN) 16f / 9 else size.width * size.pixelWidthHeightRatio / size.height
    var bounds by remember { mutableStateOf(WindowRect()) }
    val activity = LocalActivity.current!!
    DisposableEffect(activity, playing, ratio, bounds) {
        // Android refuses windows that are narrower or wider than this.
        val window = Rational((ratio.coerceIn(0.42f, 2.39f) * 1000).toInt(), 1000)
        val params = PictureInPictureParams.Builder().setAspectRatio(window).setSourceRectHint(bounds)
        activity.setPictureInPictureParams(params.setAutoEnterEnabled(playing).build())
        onDispose { activity.setPictureInPictureParams(params.setAutoEnterEnabled(false).build()) }
    }

    val scope = rememberCoroutineScope()
    val fullscreen = remember { Fullscreen(activity, scope) }
    DisposableEffect(fullscreen) {
        fullscreen.start()
        onDispose(fullscreen::stop)
    }
    BackHandler(fullscreen.on, fullscreen::toggle)

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val sideways = fullscreen.sideways(window, ratio)
        val upright = if (sideways) IntSize(window.height, window.width) else window
        val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val top = if (sideways || fullscreen.moving) fullscreen.top else safe.getTop(density).toFloat()
        SideEffect {
            fullscreen.window = window
            fullscreen.ratio = ratio
            fullscreen.top = top
        }
        LaunchedEffect(ratio, window) { fullscreen.orient() }
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        val inline = remember(upright, ratio, top) {
            val room = Size(upright.width.toFloat(), upright.height - top - with(density) { 120.dp.toPx() })
            val fitted = fit(room, ratio)
            Rect(Offset(fitted.left, top), fitted.size)
        }
        val picture = { if (inPictureInPicture) full else fullscreen.picture(inline) }

        AndroidView(
            { SurfaceView(it).also { view -> player.setVideoSurfaceView(view); fullscreen.surface = view } },
            with(density) { Modifier.size(full.width.toDp(), full.height.toDp()) }
                .graphicsLayer {
                    val to = picture()
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = to.width / full.width
                    scaleY = to.height / full.height
                    translationX = to.left
                    translationY = to.top
                }
                .onGloballyPositioned { if (!fullscreen.moving) bounds = it.boundsInWindow().toAndroidRectF().toRect() },
            onRelease = player::clearVideoSurfaceView,
        ) { it.keepScreenOn = playing }

        Box(
            Modifier.fillMaxSize().drawBehind {
                if (visibleId != playback.id || fullscreen.still != null) drawRect(Color.Black)
            },
        )

        Box(
            with(density) { Modifier.align(Alignment.Center).requiredSize(upright.width.toDp(), upright.height.toDp()) }
                .graphicsLayer { rotationZ = if (sideways) -fullscreen.degrees else 0f }
                .drawWithContent {
                    drawContent()
                    val still = fullscreen.still ?: return@drawWithContent
                    val turn = fullscreen.turn
                    val from = fullscreen.zoomed(inline)
                    val to = fit(Size(this.size.height, this.size.width), ratio)
                    val centre = lerp(from.center, center, turn)
                    val shown = lerp(from.size, to.size, turn)
                    withTransform({
                        translate(centre.x, centre.y)
                        rotate(fullscreen.degrees * turn, Offset.Zero)
                    }) {
                        drawImage(
                            still,
                            dstOffset = IntOffset((-shown.width / 2).roundToInt(), (-shown.height / 2).roundToInt()),
                            dstSize = IntSize(shown.width.roundToInt(), shown.height.roundToInt()),
                        )
                    }
                },
        ) {
            if (!inPictureInPicture && (!fullscreen.on || fullscreen.still != null)) playback.video?.let {
                Column(
                    Modifier
                        .offset { IntOffset(0, inline.bottom.roundToInt()) }
                        .graphicsLayer { alpha = (1 - 3 * fullscreen.turn).coerceAtLeast(0f) }
                        .padding(16.dp),
                    Arrangement.spacedBy(4.dp),
                ) {
                    BasicText(it.title, style = TextStyle(Color.White, 18.sp, FontWeight.SemiBold, lineHeight = 23.sp))
                    BasicText(it.author, style = TextStyle(muted, 14.sp, lineHeight = 18.sp))
                }
            }
        }

        if (inPictureInPicture) return@BoxWithConstraints
        val reach = with(density) { if (fullscreen.on) 240.dp.toPx() else inline.top.coerceAtLeast(24.dp.toPx()) }
        val stage = if (fullscreen.on) Modifier.fillMaxSize()
        else with(density) { Modifier.offset { inline.topLeft.round() }.size(inline.width.toDp(), inline.height.toDp()) }
        Box(
            stage.draggable(
                rememberDraggableState { fullscreen.drag(it / reach) },
                Orientation.Vertical,
                onDragStarted = { fullscreen.grab() },
                onDragStopped = { fullscreen.release(it, reach) },
            ),
        ) {
            if (!fullscreen.moving) Box(
                Modifier.graphicsLayer {
                    val zoom = if (fullscreen.on) 1f else fullscreen.zoomed(inline).width / inline.width
                    transformOrigin = TransformOrigin(0.5f, if (fullscreen.on) 0.5f else 1f)
                    scaleX = zoom
                    scaleY = zoom
                    alpha = if (fullscreen.on) (3 * fullscreen.turn - 2).coerceAtLeast(0f) else 1f
                },
            ) { PlayerControls(playback, playing, wanted, state, fullscreen) }
        }
    }
}
