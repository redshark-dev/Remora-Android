package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.graphics.Paint
import android.graphics.Rect as WindowRect
import android.util.Rational
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import coil3.compose.rememberAsyncImagePainter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(playback: Playback, mini: Mini, inPictureInPicture: Boolean) {
    val player = playback.player
    var size by remember(playback.id) { mutableStateOf(player.videoSize) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var state by remember { mutableIntStateOf(player.playbackState) }
    var wanted by remember { mutableStateOf(player.playWhenReady) }
    var visibleId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player, playback.id) {
        // The next video follows without a gap, and its first frame may come before its id.
        if (player.currentMediaItem?.mediaId == playback.id) visibleId = playback.id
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

    val corners = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    var loaded by remember(playback.id) { mutableStateOf(emptyList<LongRange>()) }
    LaunchedEffect(playback.id, playback.mini) {
        while (true) {
            if (player.bufferedPosition > player.currentPosition) loaded = loaded.with(player.currentPosition..player.bufferedPosition)
            delay(if (playback.mini) 5_000 else 250)
        }
    }
    val stood = remember(playback.id) { playback.standing }
    val poster = if (stood && visibleId != playback.id) rememberAsyncImagePainter(playback.queue.current?.thumbnail) else null
    val ended = state == Player.STATE_ENDED
    val running = wanted && !ended
    val controls = remember { Controls(shown = !wanted) }
    val waiting = playback.video == null && !playback.standing || wanted && state == Player.STATE_BUFFERING && !controls.scrubbing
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
    val fullscreen = remember { Fullscreen(activity, scope, mini) }
    DisposableEffect(fullscreen) {
        fullscreen.start()
        onDispose(fullscreen::stop)
    }
    val sheet = remember(playback.id) { Sheet(scope) }
    val channelSheet = remember(playback.id) { Sheet(scope) }
    val queueSheet = remember { Sheet(scope) }
    val related = remember(playback.id) { selection { playback.about?.related.orEmpty().map { it.kept(null) } } }
    val list = remember(playback.id) { LazyGridState() }
    val openChannel = { id: String, name: String ->
        playback.openChannel(id, name)
        channelSheet.show()
    }
    // The last one added goes first, and the screens below have added theirs meanwhile.
    key(playback.mini) {
        BackHandler(!playback.mini) { mini.settle(true) }
        BackHandler(fullscreen.on, fullscreen::toggle)
        BackHandler(related.active && !playback.mini && !fullscreen.on, related::end)
        BackHandler(sheet.open && (!fullscreen.on || sheet.page == Page.Chapters), sheet::close)
        BackHandler(channelSheet.open && !fullscreen.on, channelSheet::close)
        BackHandler(queueSheet.open, queueSheet::close)
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(playback.id, playback.mini) {
        mini.follow()
        controls.shown = !playback.mini && !wanted
        if (playback.mini) {
            sheet.close()
            channelSheet.close()
            queueSheet.close()
        } else focus.clearFocus()
    }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(playback.mini, playing) {
        while (playing && playback.mini) {
            seconds++
            delay(1_000)
        }
    }
    LaunchedEffect(sheet, fullscreen.moving) {
        if (!fullscreen.moving) return@LaunchedEffect
        queueSheet.close()
        if (sheet.page == Page.Chapters) sheet.close()
    }
    LaunchedEffect(playback.id) { fullscreen.bars.snapTo(0f) }
    LaunchedEffect(playback.id, playing, playback.mini) { if (playing && !playback.mini) fullscreen.watchBars() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val landscape = fullscreen.sideways(window, ratio)
        val sideways = landscape && mini.large
        val upright = if (sideways) IntSize(window.height, window.width) else window
        val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val top = if (sideways || fullscreen.moving) fullscreen.top else safe.getTop(density).toFloat()
        val bottom = safe.getBottom(density)
        SideEffect {
            fullscreen.window = window
            fullscreen.ratio = ratio
            if (!landscape) fullscreen.top = top
            fullscreen.playing = playing
            mini.sideways = landscape
        }
        LaunchedEffect(playback.mini) { if (landscape && !playback.mini && !fullscreen.on) fullscreen.enter() }
        LaunchedEffect(ratio, window, playback.mini) { fullscreen.orient(playback.mini) }
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        val barred = related.active || !playback.queue.isEmpty
        val inline = remember(upright, ratio, top, bottom, barred) {
            val beneath = with(density) { (if (barred) 96.dp + 16.dp + BAR else 96.dp).toPx() }
            val room = Size(upright.width.toFloat(), upright.height - top - beneath - bottom)
            val fitted = fit(room, ratio)
            Rect(Offset(fitted.left, top), fitted.size)
        }
        val panelWidth = with(density) { minOf(312.dp.toPx(), window.width * 0.45f) } + WindowInsets.displayCutout.getRight(density, LocalLayoutDirection.current)
        val panel = { listOf(sheet, queueSheet).maxOf { if (it.beside) 1 - it.hidden else 0f } * panelWidth }
        val colours = systemColours()
        val insets = WindowInsets.safeDrawing
        val direction = LocalLayoutDirection.current
        val sunk = LocalSunk.current
        val floor = { with(density) { window.height - insets.getBottom(this) - (8.dp + BAR).toPx() } }
        val bar = {
            with(density) {
                val end = floor() - CARD_GAP.toPx() + ABOVE.toPx() * sunk()
                val edge = (16.dp + CARD_EDGE).toPx()
                Rect(insets.getLeft(this, direction) + edge, end - BAR.toPx(), window.width - insets.getRight(this, direction) - edge, end)
            }
        }
        val thumb = with(density) { fit(Size(86.dp.toPx(), 48.dp.toPx()), ratio) }
        val small = { with(density) { Rect(bar().topLeft + Offset(4.dp.toPx(), 4.dp.toPx() + thumb.top), thumb.size) } }
        SideEffect {
            mini.reach = { small().center.y - fullscreen.picture(inline, 0f).center.y }
            mini.depth = with(density) { ABOVE.toPx() }
        }
        val frame = { lerp(window.toSize().toRect(), bar(), mini.way) }
        // The upper half of the card that the bar below draws whole.
        val card = { frame().inflate(with(density) { CARD_EDGE.toPx() } * mini.way) }
        val fill = { lerp(Color.Black, colours.fill, mini.way) }
        val upper = { lerp(fullscreen.zoomed(inline), small(), mini.way) }
        val picture = { if (inPictureInPicture) full else lerp(fullscreen.picture(inline, panel()), small(), mini.way) }
        // It sinks behind the bar, which lies below it.
        val visible = { if (sunk() > 0) floor() else Float.POSITIVE_INFINITY }

        Box(
            Modifier.fillMaxSize().drawBehind {
                if (mini.large || inPictureInPicture) return@drawBehind drawRect(Color.Black)
                val at = card()
                clipRect(bottom = minOf(this.size.height, visible())) { drawRoundRect(fill(), at.topLeft, at.size, CornerRadius(CARD_CORNER.toPx() * mini.way)) }
            },
        )

        AndroidView(
            { SurfaceView(it).also { view -> player.setVideoSurfaceView(view); fullscreen.surface = view } },
            with(density) { Modifier.size(full.width.toDp(), full.height.toDp()) }
                .layout { measurable, constraints ->
                    val placed = measurable.measure(constraints)
                    layout(placed.width, placed.height) {
                        val to = picture()
                        // Moved by a layer of Compose, the view is laid out again for each frame, which costs a third of the main thread.
                        // Moved by itself, it still catches the touches where Compose has put it, so the layer takes over in the bar.
                        val moved = if (mini.small) Rect(Offset.Zero, full.size) else to
                        fullscreen.surface?.run {
                            pivotX = 0f
                            pivotY = 0f
                            scaleX = moved.width / full.width
                            scaleY = moved.height / full.height
                            translationX = moved.left
                            translationY = moved.top
                        }
                        if (!fullscreen.moving && (mini.large || mini.small)) bounds = to.toAndroidRectF().toRect()
                        if (!mini.small) placed.place(0, 0) else placed.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = to.width / full.width
                            scaleY = to.height / full.height
                            translationX = to.left
                            translationY = to.top
                            clip = sunk() > 0
                            val height = ((visible() - to.top) / scaleY).coerceIn(0f, full.height)
                            shape = object : Shape {
                                override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rectangle(Rect(0f, 0f, size.width, height))
                            }
                        }
                    }
                },
            onRelease = player::clearVideoSurfaceView,
        ) { it.keepScreenOn = playing }

        Box(
            Modifier.fillMaxSize().drawBehind {
                val covered = visibleId != playback.id || fullscreen.still != null
                fun poster() {
                    val image = poster?.intrinsicSize?.takeIf { it.isSpecified } ?: return
                    val at = picture()
                    val whole = image * maxOf(at.width / image.width, at.height / image.height)
                    clipRect(at.left, at.top, at.right, at.bottom) {
                        translate(at.center.x - whole.width / 2, at.center.y - whole.height / 2) { with(poster) { draw(whole) } }
                    }
                }
                if (mini.large || inPictureInPicture) {
                    if (covered) drawRect(Color.Black)
                    poster()
                    return@drawBehind
                }
                clipRect(bottom = minOf(this.size.height, visible())) {
                    val at = picture()
                    if (covered) drawRect(Color.Black, at.topLeft, at.size)
                    poster()
                    val height = 2.dp.toPx()
                    seconds
                    val played = if (player.duration > 0) player.currentPosition.toFloat() / player.duration else 0f
                    drawRect(Color.White, Offset(at.left, at.bottom - height), Size(at.width * played, height), alpha = mini.arriving)
                    val outer = (CARD_CORNER - CARD_EDGE).toPx() * mini.way
                    val inner = outer - 4.dp.toPx() * mini.way
                    val hole = at.toAndroidRectF()
                    corners.color = fill().toArgb()
                    drawContext.canvas.nativeCanvas.drawDoubleRoundRect(at.inflate(1f).toAndroidRectF(), 0f, 0f, hole, inner, inner, corners)
                    corners.color = lerp(fill(), colours.inset, mini.arriving).toArgb()
                    drawContext.canvas.nativeCanvas.drawDoubleRoundRect(frame().toAndroidRectF(), outer, outer, hole, inner, inner, corners)
                }
            },
        )

        val edge = with(density) { bottom.toDp() }
        val standing = with(density) { Modifier.align(Alignment.Center).requiredSize(upright.width.toDp(), upright.height.toDp()) }
            .graphicsLayer { rotationZ = if (sideways) -fullscreen.degrees else 0f }
        val below = Modifier.graphicsLayer { alpha = (1 - 3 * fullscreen.turn).coerceAtLeast(0f) * mini.leaving }
        val showsBelow = !inPictureInPicture && (!fullscreen.on || fullscreen.still != null)
        Box(
            Modifier.showWhile { !mini.small }.then(standing)
                .draggable(
                    rememberDraggableState { if (!mini.large || it > 0) mini.drag(it) },
                    Orientation.Vertical,
                    enabled = showsBelow,
                    onDragStopped = { if (!mini.large) mini.release(it, density.density) },
                )
                .drawWithContent {
                    drawContent()
                    val still = fullscreen.still
                    if (inPictureInPicture || still == null && dim == 0f) return@drawWithContent
                    val turn = if (sideways && still == null) 1f else fullscreen.turn
                    val from = upper()
                    val dim = dim * mini.leaving
                    val symbol = symbol * mini.leaving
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
            if (!showsBelow) return@Box
            val height = with(density) { (upright.height - inline.bottom).toDp() }
            Box(
                Modifier.fillMaxWidth().height(height)
                    .graphicsLayer { translationY = upper().bottom.roundToInt().toFloat() }
                    .then(below)
                    .nestedScroll(remember(mini, density) { Shrinks(mini, density.density) }),
            ) {
                playback.video?.let {
                    VideoDetails(playback, it, list, related, edge + if (barred) underBar() else 16.dp, { sheet.show(Page.Description) }) { openChannel(it.channel, it.author) }
                }
                if (related.active) SelectedHead(related, dark, end = false)
            }
            AnimatedVisibility(barred, Modifier.align(Alignment.BottomCenter).then(below), fadeIn(), fadeOut()) {
                Box {
                    val leave = if (related.active) related::end else playback::next.takeIf { playback.queue.next != null }
                    val (icon, label) = if (related.active) R.drawable.ic_close to R.string.close else R.drawable.ic_next to R.string.next_video
                    Bar(dark, icon, label, leave, Modifier.padding(bottom = edge)) {
                        Selecting(related, related.actions(), dark) { NextUp(playback.queue, queueSheet) }
                    }
                }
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
            Modifier.showWhile { !mini.small }.then(stage).notes(controls).draggable(
                rememberDraggableState {
                    val shrinks = !fullscreen.on && !fullscreen.moving && (!mini.large || it > 0 && fullscreen.pull == 0f)
                    if (shrinks) mini.drag(it) else fullscreen.drag(it / reach)
                },
                Orientation.Vertical,
                onDragStarted = { fullscreen.grab(it.y) },
                onDragStopped = { if (mini.large) fullscreen.release(it, reach) else mini.release(it, density.density) },
            ),
        ) {
            val settled = remember(fullscreen.on) { Animatable(0f) }
            LaunchedEffect(settled, fullscreen.moving) { if (!fullscreen.moving) settled.animateTo(1f) }
            Box(
                Modifier.graphicsLayer {
                    val at = if (fullscreen.on) inline else upper()
                    val zoom = at.width / inline.width
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = zoom
                    scaleY = zoom
                    translationX = at.center.x - inline.center.x
                    translationY = at.bottom - inline.bottom + fullscreen.shift
                    alpha = settled.value * (if (fullscreen.on) 3 * fullscreen.turn - 2 else 1 - 3 * fullscreen.turn).coerceAtLeast(0f) * mini.leaving
                },
            ) {
                val beside = fullscreen.on && window.width > window.height
                PlayerControls(playback, running, loading, ended, controls, fullscreen, mini, { loaded }, { 1 - listOf(sheet, channelSheet, queueSheet).minOf { if (it.beside) 1f else it.hidden }.coerceAtLeast(0f) }, beside, {
                    sheet.close()
                    queueSheet.show(beside = beside)
                }) {
                    queueSheet.close()
                    sheet.show(Page.Chapters, beside)
                }
            }
        }

        MiniDetails(
            playback, running, colours,
            Modifier
                .showWhile { !mini.large }
                .layout { measurable, constraints ->
                    val placed = measurable.measure(Constraints.fixed(bar().width.roundToInt(), BAR.roundToPx()))
                    layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, 0) }
                }
                .graphicsLayer {
                    translationX = frame().left
                    translationY = frame().top
                    alpha = mini.arriving
                }
                .drawWithContent { clipRect(left = picture().right - frame().left, bottom = minOf(this.size.height, visible() - frame().top)) { this@drawWithContent.drawContent() } }
                .draggable(
                    rememberDraggableState(mini::drag),
                    Orientation.Vertical,
                    onDragStopped = { mini.release(it, density.density) },
                )
                .clickable(null, null, onClickLabel = stringResource(R.string.larger)) { mini.settle(false) }
                .padding(start = 4.dp + with(density) { thumb.width.toDp() } + 12.dp),
        )

        val lists = LocalMyLists.current
        val asked = lists.asked
        if (!sheet.visible && !channelSheet.visible && !queueSheet.visible && asked == null) return@BoxWithConstraints
        // A tall video leaves too little room to read, so the sheet covers a part of it.
        val height = with(density) { (upright.height - minOf(inline.bottom + 5.dp.toPx(), upright.height * 0.4f)).toDp() }
        val low = Modifier.align(Alignment.BottomCenter).height(height).then(if (showsBelow) below else Modifier)
        val side = with(density) { Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panelWidth.toDp()) }
        if (sheet.visible) when {
            sheet.page == Page.Description -> if (showsBelow) playback.video?.let {
                Box(standing) { DescriptionSheet(playback, it, sheet, openChannel, edge, low) }
            }
            sheet.beside -> ChapterSheet(playback, sheet, 0.dp, side)
            else -> Box(standing) { ChapterSheet(playback, sheet, edge, low) }
        }
        val above = with(density) { upright.height.toDp() } - height
        val status = with(density) { top.toDp() }
        if (channelSheet.visible && showsBelow) playback.channel?.let {
            val subscribe = { on: Boolean -> playback.subscribe(it.id, it.name, on) }
            Box(standing) { ChannelPage(it, playback.subscribed(it.id), subscribe, channelSheet, remember { Between(onSheet, dark, channelSheet::full) }, edge, low, above, status, playback::open) }
        }
        if (queueSheet.visible) {
            if (queueSheet.beside) QueueSheet(playback, queueSheet, onSheet, 0.dp, side)
            else Box(standing) { QueueSheet(playback, queueSheet, remember { Between(onSheet, dark, queueSheet::full) }, edge, low, above, status) }
        }
        if (asked == null || playback.mini) return@BoxWithConstraints
        if (showsBelow) Box(standing) { SaveTo(lists, asked, onSheet, edge, sheet.visible || channelSheet.visible || queueSheet.visible, low) }
        else if (queueSheet.beside) SaveTo(lists, asked, onSheet, 0.dp, true, side)
        else if (queueSheet.visible) SaveTo(lists, asked, onSheet, edge, true, low)
    }
}
