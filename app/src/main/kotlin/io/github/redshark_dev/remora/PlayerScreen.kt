package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.graphics.Rect as WindowRect
import android.util.Rational
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(playback: Playback, inPictureInPicture: Boolean) {
    val player = playback.player
    var size by remember(playback.id) { mutableStateOf(player.videoSize) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var state by remember { mutableStateOf(player.playbackState) }
    var wanted by remember { mutableStateOf(player.playWhenReady) }
    var visibleId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player, playback.id) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                // Unknown for a moment when a refused stream is loaded again.
                if (player.videoSize != VideoSize.UNKNOWN) size = player.videoSize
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

    var loaded by remember(playback.id) { mutableStateOf(emptyList<LongRange>()) }
    LaunchedEffect(playback.id) {
        while (true) {
            if (player.bufferedPosition > player.currentPosition) loaded = loaded.with(player.currentPosition..player.bufferedPosition)
            delay(250)
        }
    }
    val ended = state == Player.STATE_ENDED
    val running = wanted && !ended
    val controls = remember { Controls(shown = !wanted) }
    val waiting = playback.video == null || wanted && state == Player.STATE_BUFFERING && !controls.scrubbing
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(1_000)
        loading = waiting
    }
    val dim by animateFloatAsState(if (controls.shown || playback.error != null) 1f else 0f, blink)
    val symbol by animateFloatAsState(if (controls.shown && !controls.scrubbing && playback.error == null) 1f else 0f, blink)
    val pause = painterResource(R.drawable.ic_pause)
    val play = painterResource(R.drawable.ic_play)
    val toPause by animateFloatAsState(if (running) 1f else 0f, Press.spring)
    val pressed by controls.press.collectIsPressedAsState()
    val depth by animateFloatAsState(if (pressed) 1f else 0f, Press.spring)
    val scope = rememberCoroutineScope()
    val fullscreen = remember { Fullscreen(activity, scope) }
    DisposableEffect(fullscreen) {
        fullscreen.start()
        onDispose(fullscreen::stop)
    }
    val sheet = remember(playback.id) { Sheet(scope) }
    val channelSheet = remember(playback.id) { Sheet(scope) }
    val openChannel = { id: String, name: String ->
        playback.openChannel(id, name)
        channelSheet.show()
    }
    BackHandler(fullscreen.on, fullscreen::toggle)
    BackHandler(sheet.open && (!fullscreen.on || sheet.page == Page.Chapters), sheet::close)
    BackHandler(channelSheet.open && !fullscreen.on, channelSheet::close)
    LaunchedEffect(sheet, fullscreen.moving) { if (fullscreen.moving && sheet.page == Page.Chapters) sheet.close() }
    LaunchedEffect(playback.id) { fullscreen.bars.snapTo(0f) }
    LaunchedEffect(playback.id, playing) { if (playing) fullscreen.watchBars() }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val sideways = fullscreen.sideways(window, ratio)
        val upright = if (sideways) IntSize(window.height, window.width) else window
        val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val top = if (sideways || fullscreen.moving) fullscreen.top else safe.getTop(density).toFloat()
        val bottom = safe.getBottom(density)
        SideEffect {
            fullscreen.window = window
            fullscreen.ratio = ratio
            fullscreen.top = top
            fullscreen.playing = playing
        }
        LaunchedEffect(ratio, window) { fullscreen.orient() }
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        val inline = remember(upright, ratio, top, bottom) {
            val room = Size(upright.width.toFloat(), upright.height - top - with(density) { 96.dp.toPx() } - bottom)
            val fitted = fit(room, ratio)
            Rect(Offset(fitted.left, top), fitted.size)
        }
        val panelWidth = with(density) { minOf(312.dp.toPx(), window.width * 0.45f) } + WindowInsets.displayCutout.getRight(density, LocalLayoutDirection.current)
        val panel = { if (sheet.beside) (1 - sheet.hidden) * panelWidth else 0f }
        val picture = { if (inPictureInPicture) full else fullscreen.picture(inline, panel()) }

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

        val standing = with(density) { Modifier.align(Alignment.Center).requiredSize(upright.width.toDp(), upright.height.toDp()) }
            .graphicsLayer { rotationZ = if (sideways) -fullscreen.degrees else 0f }
        val below = Modifier.graphicsLayer { alpha = (1 - 3 * fullscreen.turn).coerceAtLeast(0f) }
        val showsBelow = !inPictureInPicture && (!fullscreen.on || fullscreen.still != null)
        Box(
            standing
                .drawWithContent {
                    drawContent()
                    val still = fullscreen.still
                    if (inPictureInPicture || still == null && dim == 0f) return@drawWithContent
                    val turn = if (sideways && still == null) 1f else fullscreen.turn
                    val from = fullscreen.zoomed(inline)
                    val room = if (fullscreen.turns) Size(this.size.height, this.size.width) else this.size
                    val to = fit(room.copy(width = room.width - panel()), ratio, fullscreen.bars.value)
                    val side = fullscreen.degrees / 90
                    val down = if (fullscreen.turns) Offset(-side, 0f) else Offset(0f, 1f)
                    val left = if (fullscreen.turns) Offset(0f, -side) else Offset(-1f, 0f)
                    val centre = lerp(from.center, center + left * (panel() / 2), turn) + down * fullscreen.shift
                    val shown = lerp(from.size, to.size, turn)
                    val corner = Offset(-shown.width / 2, -shown.height / 2)
                    withTransform({
                        translate(centre.x, centre.y)
                        if (fullscreen.turns) rotate(fullscreen.degrees * turn, Offset.Zero)
                    }) {
                        still?.let { drawImage(it, dstOffset = corner.round(), dstSize = shown.roundToIntSize()) }
                        drawRect(Color.Black, corner, shown, alpha = 0.5f * dim)
                        val zoom = lerp(from.width / inline.width, 1f, turn)
                        for ((icon, part) in listOf(pause to toPause, play to 1 - toPause)) {
                            val edge = 40.dp.toPx() * zoom * (0.5f + 0.5f * part) * (1 - 0.15f * depth)
                            translate(-edge / 2, -edge / 2) { with(icon) { draw(Size(edge, edge), symbol * part.coerceIn(0f, 1f)) } }
                        }
                    }
                },
        ) {
            if (showsBelow) playback.video?.let {
                VideoDetails(playback, it, { sheet.show(Page.Description) }, { openChannel(it.channel, it.author) }, Modifier.offset { IntOffset(0, inline.bottom.roundToInt()) }.then(below))
            }
        }

        if (inPictureInPicture) return@BoxWithConstraints
        val reach = with(density) { if (fullscreen.on) fullscreen.room else inline.top.coerceAtLeast(24.dp.toPx()) }
        val stage = if (fullscreen.on) Modifier.fillMaxSize().layout { measurable, constraints ->
            val width = constraints.maxWidth - panel().roundToInt()
            val placed = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, 0) }
        }
        else with(density) { Modifier.offset { inline.topLeft.round() }.size(inline.width.toDp(), inline.height.toDp()) }
        Box(
            stage.draggable(
                rememberDraggableState { fullscreen.drag(it / reach) },
                Orientation.Vertical,
                onDragStarted = { fullscreen.grab(it.y) },
                onDragStopped = { fullscreen.release(it, reach) },
            ),
        ) {
            val settled = remember(fullscreen.on) { Animatable(0f) }
            LaunchedEffect(settled, fullscreen.moving) { if (!fullscreen.moving) settled.animateTo(1f) }
            Box(
                Modifier.graphicsLayer {
                    val zoom = if (fullscreen.on) 1f else fullscreen.zoomed(inline).width / inline.width
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = zoom
                    scaleY = zoom
                    translationY = fullscreen.shift
                    alpha = settled.value * (if (fullscreen.on) 3 * fullscreen.turn - 2 else 1 - 3 * fullscreen.turn).coerceAtLeast(0f)
                },
            ) {
                val beside = fullscreen.on && window.width > window.height
                PlayerControls(playback, running, loading, ended, controls, fullscreen, { loaded }, { 1 - minOf(if (sheet.beside) 1f else sheet.hidden, channelSheet.hidden).coerceAtLeast(0f) }, beside) {
                    sheet.show(Page.Chapters, beside)
                }
            }
        }

        if (!sheet.visible && !channelSheet.visible) return@BoxWithConstraints
        // A tall video leaves too little room to read, so the sheet covers a part of it.
        val height = with(density) { (upright.height - minOf(inline.bottom + 5.dp.toPx(), upright.height * 0.4f)).toDp() }
        val low = Modifier.align(Alignment.BottomCenter).height(height)
        val edge = with(density) { bottom.toDp() }
        if (sheet.visible) when {
            sheet.page == Page.Description -> if (showsBelow) playback.video?.let {
                Box(standing) { DescriptionSheet(playback, it, sheet, openChannel, edge, low.then(below)) }
            }
            sheet.beside -> ChapterSheet(playback, sheet, 0.dp, with(density) { Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panelWidth.toDp()) })
            else -> Box(standing) { ChapterSheet(playback, sheet, edge, low) }
        }
        if (channelSheet.visible && showsBelow) playback.channel?.let {
            val above = with(density) { upright.height.toDp() } - height
            val subscribe = { on: Boolean -> playback.subscribe(it.id, it.name, on) }
            Box(standing) { ChannelPage(it, playback.subscribed(it.id), subscribe, channelSheet, remember { Between(onSheet, dark, channelSheet::full) }, edge, low.then(below), above, with(density) { top.toDp() }, playback::open) }
        }
    }
}
