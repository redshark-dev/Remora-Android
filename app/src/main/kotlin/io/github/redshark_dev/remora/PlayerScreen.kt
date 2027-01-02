package io.github.redshark_dev.remora

import android.app.PictureInPictureParams
import android.graphics.Outline as AndroidOutline
import android.graphics.Paint
import android.graphics.Rect as WindowRect
import android.util.Rational
import android.view.SurfaceView
import android.view.View
import android.view.ViewOutlineProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import coil3.compose.rememberAsyncImagePainter
import io.github.redshark_dev.remora.youtube.Owner
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(playback: Playback, mini: Mini, inPictureInPicture: Boolean) {
    val player = playback.player
    val playing = playback.playing
    val stage = shown(playback)
    val size = playback.scene.size
    val ratio = playback.scene.ratio ?: (16f / 9)
    // Unknown until the next video has loaded, so the picture keeps its shape until then.
    val slot = remember { Animatable(ratio.coerceAtLeast(1f)) }
    val empty = playback.standing || playback.stopped
    LaunchedEffect(size, empty) { if (empty || size != VideoSize.UNKNOWN) slot.animateTo(ratio.coerceAtLeast(1f), spring(stiffness = 400f)) }
    var bounds by remember { mutableStateOf(WindowRect()) }
    val activity = LocalActivity.current!!
    SmallWindow(playing, ratio, bounds)

    val corners = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    var loaded by remember(playback.id) { mutableStateOf(emptyList<LongRange>()) }
    LaunchedEffect(playback.id, playback.mini) {
        while (true) {
            if (player.bufferedPosition > player.currentPosition) loaded = (if (playback.live) emptyList() else loaded).with(player.currentPosition..player.bufferedPosition)
            delay(if (playback.mini) 5_000 else 250)
        }
    }
    val thumbnail = remember(playback.id) { playback.queue.current?.thumbnail?.takeIf { playback.standing || playback.mini } }
    val hidden = !playback.framed || playback.soundOnly
    val glowing = LocalSettings.current[Switch.Glow]
    val still = playback.notStarted?.video?.thumbnail ?: if (playback.soundOnly) player.mediaMetadata.artworkUri else thumbnail
    val poster = if (still != null && hidden) rememberAsyncImagePainter(still) else null
    val following = playback.following
    val coming = following?.let { rememberAsyncImagePainter(it.video.thumbnail) }
    LaunchedEffect(following) { following?.run { runDown(time.last - time.first, time.first) { left = it } } }
    val ended = stage.state == Player.STATE_ENDED
    val running = stage.wanted && !ended
    val controls = remember { Controls(mini.lock, shown = !stage.wanted) }
    val waiting = playback.video == null && !playback.standing || stage.wanted && stage.state == Player.STATE_BUFFERING && !controls.scrubbing
    val loading = lasts(waiting)
    val dim by animateFloatAsState(if (controls.shown || playback.stopped || playback.asks) 1f else 0f, blink)
    val symbol by animateFloatAsState(if (controls.shown && !controls.scrubbing && !playback.stopped) 1f else 0f, blink)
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
    LaunchedEffect(inPictureInPicture) { fullscreen.light(inPictureInPicture) }
    val sheet = remember(playback.id) { Sheet(scope) }
    val commentSheet = remember(playback.id) { Sheet(scope) }
    val channelSheet = remember(playback.id) { Sheet(scope) }
    val queueSheet = remember { Sheet(scope) }
    val sheets = listOf(sheet, commentSheet, channelSheet, queueSheet)
    val related = remember(playback.id) { selection { playback.related.items.map { it.kept(null) } } }
    val list = remember(playback.id) { LazyGridState() }
    LaunchedEffect(list, following) {
        if (following == null) return@LaunchedEffect
        snapshotFlow { sheet.open || commentSheet.open || channelSheet.open || related.active || list.isScrollInProgress }.first { it }
        playback.decline()
    }
    val head = remember { VideoHead() }
    // The next video starts at the start of its list, so the picture grows there from where it is.
    val grown = remember(playback.id) { Animatable(head.last) }
    LaunchedEffect(grown) { grown.animateTo(0f, spring(stiffness = 400f)) }
    LaunchedEffect(playback.mini) { if (playback.mini) list.requestScrollToItem(0) }
    val lists = LocalMyLists.current
    val shared = LocalShared.current
    val asking by animateFloatAsState(if (lists.asked == null && shared.value == null) 0f else 1f, spring(stiffness = 400f))
    val openChannel = { id: String, name: String ->
        playback.openChannel(id, name)
        channelSheet.show()
    }
    val visit = { owner: Owner ->
        queueSheet.close()
        if (fullscreen.on) fullscreen.toggle()
        openChannel(owner.id, owner.name)
    }
    // The last one added goes first, and the screens below have added theirs meanwhile.
    key(playback.mini) {
        BackHandler(!playback.mini) { mini.settle(true) }
        BackHandler(fullscreen.on, fullscreen::toggle)
        BackHandler(related.active && !playback.mini && !fullscreen.on, related::end)
        BackHandler(sheet.open && (!fullscreen.on || sheet.beside || sheet.page != Page.Description), sheet::close)
        BackHandler(commentSheet.open, commentSheet::close)
        BackHandler(channelSheet.open && !fullscreen.on, channelSheet::close)
        BackHandler(queueSheet.open, queueSheet::close)
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(playback.id, playback.mini) {
        mini.follow()
        controls.shown = !playback.mini && !stage.wanted
        if (playback.mini) {
            sheets.forEach(Sheet::close)
        } else focus.clearFocus()
    }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing) {
        while (playing) {
            seconds++
            delay(1_000)
        }
    }
    LaunchedEffect(sheet, fullscreen.moving, mini.lock.on) {
        if (!fullscreen.moving && !mini.lock.on) return@LaunchedEffect
        shared.value = null
        queueSheet.close()
        commentSheet.close()
        if (sheet.beside || sheet.page != Page.Description) sheet.close()
    }
    LaunchedEffect(playback.id) {
        fullscreen.bars.snapTo(0f)
        if (fullscreen.zoom.free) fullscreen.zoom.reset()
    }
    val settings = LocalSettings.current
    val zoom = fullscreen.zoom
    LaunchedEffect(settings[Switch.ZoomWithTwoFingers]) { if (!settings[Switch.ZoomWithTwoFingers]) zoom.reset() }
    LaunchedEffect(playback.id, playing, playback.mini) { if (playing && !playback.mini) fullscreen.watch() }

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
        LaunchedEffect(mini, landscape, playing) {
            if (!landscape && playing) (activity as MainActivity).repeatOnLifecycle(Lifecycle.State.STARTED) { mini.rehearse() }
        }
        LaunchedEffect(playback.mini) { if (landscape && !playback.mini && !fullscreen.on) fullscreen.enter() }
        LaunchedEffect(playback.mini, fullscreen.moving) { if (playback.mini && fullscreen.on && !fullscreen.moving) fullscreen.leave() }
        LaunchedEffect(ratio, window, playback.mini) { fullscreen.orient(playback.mini) }
        val full = fit(Size(window.width.toFloat(), window.height.toFloat()), ratio)
        val inline = remember(upright, ratio, top, bottom) {
            val beneath = with(density) { (120.dp + 16.dp + BAR).toPx() }
            val room = Size(upright.width.toFloat(), upright.height - top - beneath - bottom)
            val fitted = fit(room, ratio)
            Rect(Offset(fitted.left, top), fitted.size)
        }
        val panelWidth = with(density) { minOf((if (listOf(commentSheet, queueSheet).any { it.beside && it.visible }) 360.dp else when (sheet.page) {
            Page.Description -> 300.dp
            Page.Chapters -> 312.dp
            Page.Video -> 280.dp
        }).toPx(), window.width * 0.45f) } + WindowInsets.displayCutout.getRight(density, LocalLayoutDirection.current)
        val panel = { sheets.maxOf { if (it.beside) 1 - it.hidden else 0f } * panelWidth }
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
        val thumb = { at: Offset -> with(density) { fit(Size(MINI_WIDTH.dp.toPx(), MINI_HEIGHT.dp.toPx()), slot.value).let { Rect(at + Offset(4.dp.toPx(), 4.dp.toPx() + it.top), it.size) } } }
        val small = { thumb(bar().topLeft) }
        val pinned = with(density) {
            val edge = 16.dp.toPx()
            Rect(Offset(edge, inline.top + 4.dp.toPx()), Size(upright.width - 2 * edge, BAR.toPx()))
        }
        val run = inline.bottom - pinned.bottom + with(density) { TITLE.toPx() }
        // Sheets end below the large video. Without a transcript the one with its settings leaves room above it, where the list goes on.
        val covered = { maxOf(asking, 1 - sheets.minOf { if (it.beside || it.page == Page.Video && playback.toRead == null) 1f else it.hidden.coerceIn(0f, 1f) }) }
        val shrunk = {
            maxOf(shrunk(list.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }?.offset?.y, run), grown.value) * (1 - covered()) * (1 - fullscreen.turn)
        }
        val rest = { shrink(inline, thumb(pinned.topLeft), shrunk(), ratio) }
        val rounded = { with(density) { 16.dp.toPx() } * lerp(if (inPictureInPicture) 0f else shrunk(), 1f, mini.way) }
        val leaving = { mini.leaving * (1 - 5 * shrunk()).coerceAtLeast(0f) }
        SideEffect {
            mini.reach = { small().center.y - fullscreen.picture(rest(), 0f).center.y }
            mini.depth = with(density) { ABOVE.toPx() }
        }
        val frame = { lerp(window.toSize().toRect(), bar(), mini.way) }
        // The upper half of the card that the bar below draws whole.
        val card = { frame().inflate(with(density) { CARD_EDGE.toPx() } * mini.way) }
        val fill = { lerp(Color.Black, colours.fill, mini.way) }
        val inset = { lerp(fill(), colours.inset, mini.arriving) }
        val pinnedFill = { lerp(Color.Black, dark.fill, shrunk()) }
        val upper = { shrink(fullscreen.zoomed(rest()), small(), mini.way, ratio) }
        val picture = { if (inPictureInPicture) full else shrink(fullscreen.picture(rest(), panel()), small(), mini.way, ratio) }
        val glows = glowing && !hidden && !fullscreen.moving && !inPictureInPicture
        val lit = animateFloatAsState(if (glows) 1f else 0f, if (playback.mini || inPictureInPicture) snap() else tween(300))
        val shine: DrawScope.(Rect, Float) -> Unit = { room, corner ->
            val alpha = lit.value * leaving()
            if (alpha > 0) with(fullscreen.glow) { shine(picture(), alpha, room, corner) }
        }
        SideEffect { fullscreen.glows = { glows && leaving() > 0 && picture().run { width < window.width - 1 || height < window.height - 1 } } }
        // It sinks behind the bar, which lies below it.
        val visible = { if (sunk() > 0) floor() else Float.POSITIVE_INFINITY }

        Box(
            Modifier.fillMaxSize().drawBehind {
                if (mini.covers && !inPictureInPicture) {
                    val at = card()
                    val corner = (CARD_CORNER.toPx() * mini.way).coerceAtLeast(1f)
                    clipRect(bottom = minOf(this.size.height, visible())) { drawRoundRect(fill(), at.topLeft, at.size, CornerRadius(corner)) }
                    shine(at, corner)
                } else {
                    if (mini.rehearses && !inPictureInPicture) rehearseShapes() else drawRect(Color.Black)
                    shine(this.size.toRect(), 0f)
                }
            },
        )

        val edge = with(density) { bottom.toDp() }
        val standing = with(density) { Modifier.align(Alignment.Center).requiredSize(upright.width.toDp(), upright.height.toDp()) }
            .graphicsLayer { rotationZ = if (sideways) -fullscreen.degrees else 0f }
        val below = Modifier.graphicsLayer { alpha = (1 - 3 * fullscreen.turn).coerceAtLeast(0f) }
        val showsBelow = !inPictureInPicture && (!fullscreen.on || fullscreen.still != null)
        Box(
            Modifier.showWhile { !mini.small }.then(standing)
                .graphicsLayer { alpha = if (mini.covers) 0f else 1f }
                .draggable(
                    rememberDraggableState { if (!mini.large || it > 0) mini.drag(it) },
                    Orientation.Vertical,
                    enabled = showsBelow,
                    onDragStopped = { if (!mini.large) mini.release(it, density.density) },
                )
        ) {
            if (!showsBelow) return@Box
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationY = (upper().bottom - rest().bottom).roundToInt().toFloat()
                        // Else a scrolled list shows between the video and a sheet.
                        alpha = (5 * (1 - covered())).coerceAtMost(1f)
                    }
                    .then(below)
                    .nestedScroll(remember(mini, density) { Shrinks(mini, density.density) }),
            ) {
                val edges = with(density) { PaddingValues(top = safe.getTop(this).toDp(), bottom = edge + underBar()) }
                // On the way out of picture-in-picture the window is still small for a moment.
                val start = (with(density) { inline.bottom.toDp() } - edges.calculateTopPadding()).coerceAtLeast(0.dp)
                CompositionLocalProvider(LocalOpenChannel provides visit) {
                    VideoDetails(playback, playback.video, list, related, edges, start, { 1 - shrunk() }, { sheet.show(Page.Description) }) { openChannel(it.channel, it.author) }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(below)) {
                if (related.active) Bar(dark, R.drawable.ic_close, R.string.close, related::end, Modifier.padding(bottom = edge)) { Selecting(related, related.actions { it }, dark) {} }
                else SheetButton(playback.comments, playback.chat, commentSheet, playback.queue.coming.size, queueSheet, Modifier.align(Alignment.BottomCenter).padding(16.dp, 0.dp, 16.dp, edge + 8.dp))
            }
            Box(
                Modifier
                    .showWhile { shrunk() > 0 }
                    .then(below)
                    .fillMaxSize()
                    .graphicsLayer {
                        val share = shrunk()
                        val at = lerp(Rect(0f, 0f, upright.width.toFloat(), inline.bottom), pinned, share)
                        shadowElevation = 8.dp.toPx() * share
                        clip = true
                        shape = object : Shape {
                            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
                                Outline.Rounded(RoundRect(at, CornerRadius((CARD_CORNER - CARD_EDGE).toPx() * share)))
                        }
                    }
                    .drawBehind {
                        drawRect(pinnedFill())
                        shine(this.size.toRect(), 0f)
                    }
                    .clickable(null, null, onClickLabel = stringResource(R.string.to_start)) { scope.launch { list.animateScrollToItem(0) } },
            ) {
                MiniDetails(
                    playback, running, dark, pinnedFill, { thumb(Offset.Zero).right }, { if (shrunk() > 0) picture().right - pinned.left else 0f },
                    with(density) {
                        Modifier.offset { pinned.topLeft.round() }.size(pinned.width.toDp(), pinned.height.toDp())
                            .graphicsLayer { alpha = arriving(shrunk()) }
                    },
                )
            }
        }

        val hole = remember { WindowRect() }
        val corner = remember { FloatArray(1) }
        AndroidView(
            {
                SurfaceView(it).also { view ->
                    player.setVideoSurfaceView(view)
                    fullscreen.surface = view
                    view.clipToOutline = true
                    view.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: AndroidOutline) = outline.setRoundRect(hole, corner[0])
                    }
                }
            },
            with(density) { Modifier.size(full.width.toDp(), full.height.toDp()) }
                .layout { measurable, constraints ->
                    val placed = measurable.measure(constraints)
                    layout(placed.width, placed.height) {
                        val seen = picture()
                        val to = cover(seen, ratio)
                        val scale = to.width / full.width
                        head.last = shrunk()
                        // Moved by a layer of Compose, the view is laid out again for each frame, which costs a third of the main thread.
                        // Moved by itself, it still catches the touches where Compose has put it, so it stands above the window until the layer takes over in the bar.
                        val moved = if (mini.small) Rect(Offset.Zero, full.size) else to
                        // On the way the window draws the corners over the video, and round ones here would need more shaders.
                        corner[0] = if (mini.large) rounded() / scale else 0f
                        hole.set(seen.translate(-to.topLeft).let { Rect(it.topLeft / scale, it.size / scale) }.toAndroidRectF().toRect())
                        fullscreen.surface?.run {
                            invalidateOutline()
                            pivotX = 0f
                            pivotY = 0f
                            scaleX = moved.width / full.width
                            scaleY = moved.height / full.height
                            translationX = moved.left
                            translationY = moved.top + if (mini.small) 0f else full.height
                        }
                        if (!fullscreen.moving && (mini.small || mini.large && shrunk() % 1 == 0f) && (zoom.level == 0f || zoom.level >= 1)) bounds = seen.intersect(window.toSize().toRect()).toAndroidRectF().toRect()
                        if (!mini.small) placed.place(0, -placed.height) else placed.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = scale
                            scaleY = scale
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
                val waits = hidden || fullscreen.still != null
                val still = poster?.takeIf { it.intrinsicSize.isSpecified }
                val next = coming?.takeIf { it.intrinsicSize.isSpecified }
                val at = picture()
                val line = maxOf(mini.arriving, arriving(shrunk()))
                val inner = rounded()
                clipRect(bottom = if (mini.large) this.size.height else minOf(this.size.height, visible())) {
                    // The surface ends on whole pixels, up to one further out.
                    if (waits || still != null || next != null && line > 0) clipPath(Path().apply { addRoundRect(RoundRect(at.inflate(1f), CornerRadius(inner))) }) {
                        if (waits) drawRect(Color.Black)
                        for ((shown, alpha) in listOf(still to 1f, next to line)) shown?.run {
                            // A thumbnail in 4:3 has black bars above and below.
                            val whole = intrinsicSize * maxOf(at.width / intrinsicSize.width, at.height / minOf(intrinsicSize.height, intrinsicSize.width * 9 / 16))
                            translate(at.center.x - whole.width / 2, at.center.y - whole.height / 2) { draw(whole, alpha) }
                        }
                    }
                    if (inPictureInPicture) return@clipRect
                    val progress = {
                        val height = 2.dp.toPx()
                        seconds
                        val length = playback.length
                        val played = if (length > 0 && playback.seekable) player.currentPosition.toFloat() / length else 0f
                        if (coming == null) drawRect(Color.White, Offset(at.left, at.bottom - height), Size(at.width * played, height), alpha = line)
                    }
                    if (mini.large) {
                        if (line > 0) clipPath(Path().apply { addRoundRect(RoundRect(at, CornerRadius(inner))) }) { progress() }
                        return@clipRect
                    }
                    // The bar drawn next covers its corners.
                    if (line > 0) progress()
                    if (!mini.covers) return@clipRect
                    // Skia has other shaders for corners below half a pixel.
                    val outer = ((CARD_CORNER - CARD_EDGE).toPx() * mini.way).coerceAtLeast(1f)
                    val within = inner.coerceAtLeast(1f)
                    val hole = at.toAndroidRectF()
                    corners.color = fill().toArgb()
                    drawContext.canvas.nativeCanvas.drawDoubleRoundRect(at.inflate(1f).toAndroidRectF(), 0f, 0f, hole, within, within, corners)
                    corners.color = inset().toArgb()
                    drawContext.canvas.nativeCanvas.drawDoubleRoundRect(frame().toAndroidRectF(), outer, outer, hole, within, within, corners)
                }
            },
        )

        Box(
            Modifier.showWhile { !mini.small }.then(standing)
                .drawBehind {
                    val still = fullscreen.still
                    if (inPictureInPicture || still == null && dim == 0f) return@drawBehind
                    val turn = if (sideways && still == null) 1f else fullscreen.turn
                    val from = upper()
                    val dim = dim * leaving()
                    val symbol = symbol * leaving()
                    val room = if (fullscreen.turns) Size(this.size.height, this.size.width) else this.size
                    val seen = room.copy(width = room.width - panel())
                    val to = fullscreen.frame(seen).at(zoom.level, zoom.offset)
                    val side = fullscreen.degrees / 90
                    val down = if (fullscreen.turns) Offset(-side, 0f) else Offset(0f, 1f)
                    val left = if (fullscreen.turns) Offset(0f, -side) else Offset(-1f, 0f)
                    val centre = lerp(from.center, center + left * (panel() / 2), turn) + down * fullscreen.shift
                    val shown = lerp(from.size, to.size, turn)
                    val corner = Offset(-shown.width / 2, -shown.height / 2) + (to.center - seen.center) * turn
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
        )

        if (inPictureInPicture) return@BoxWithConstraints
        val reach = with(density) { if (fullscreen.on) fullscreen.room else inline.top.coerceAtLeast(24.dp.toPx()) }
        val room = if (fullscreen.on) Modifier.fillMaxSize().layout { measurable, constraints ->
            val width = constraints.maxWidth - panel().roundToInt()
            val placed = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, 0) }
        }
        else with(density) { Modifier.offset { inline.topLeft.round() }.size(inline.width.toDp(), inline.height.toDp()) }
        val haptics = LocalHapticFeedback.current
        Box(
            Modifier.showWhile { !mini.small && shrunk() < 0.2f }.then(room).notes(controls).zooms(
                zoom,
                { settings[Switch.ZoomWithTwoFingers] && fullscreen.on && !fullscreen.moving && !controls.scrubbing },
                fullscreen::frame,
                { controls.shown = false },
            ) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }.draggable(
                rememberDraggableState {
                    val shrinks = !fullscreen.on && !fullscreen.moving && (!mini.large || it > 0 && fullscreen.pull == 0f)
                    if (shrinks) mini.drag(it) else fullscreen.drag(it / reach) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                },
                Orientation.Vertical,
                enabled = !zoom.free,
                onDragStarted = {
                    fullscreen.grab(it.y, sideAt(it.x / (window.width - panel()), settings[onLeft], settings[onRight]))
                    if (fullscreen.levels.on) controls.shown = false
                },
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
                    alpha = settled.value * (if (fullscreen.on) 3 * fullscreen.turn - 2 else 1 - 3 * fullscreen.turn).coerceAtLeast(0f) * leaving()
                },
            ) {
                val beside = fullscreen.on && window.width > window.height
                PlayerControls(playback, running, loading, ended, controls, fullscreen, mini, { loaded }, { 1 - sheets.minOf { if (it.beside) 1f else it.hidden }.coerceAtLeast(0f) }, beside, if (!beside || sheet.open && sheet.beside && sheet.page == Page.Description) null else {
                    {
                        queueSheet.close()
                        commentSheet.close()
                        sheet.show(Page.Description, beside = true)
                    }
                }, if (playback.comments == null && playback.chat == null) null else {
                    {
                        sheet.close()
                        queueSheet.close()
                        if (commentSheet.open) commentSheet.close() else commentSheet.show(beside = beside)
                    }
                }, {
                    sheet.close()
                    commentSheet.close()
                    if (queueSheet.open) queueSheet.close() else queueSheet.show(beside = beside)
                }, {
                    queueSheet.close()
                    commentSheet.close()
                    sheet.show(Page.Chapters, beside)
                }) {
                    queueSheet.close()
                    commentSheet.close()
                    if (sheet.open && sheet.page == Page.Video) sheet.close() else sheet.show(Page.Video, beside)
                }
            }
        }

        MiniDetails(
            playback, running, colours, inset, { thumb(Offset.Zero).right }, { if (mini.arrives) picture().right - frame().left else 0f },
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
                .drawWithContent { clipRect(bottom = minOf(this.size.height, visible() - frame().top)) { this@drawWithContent.drawContent() } }
                .draggable(
                    rememberDraggableState(mini::drag),
                    Orientation.Vertical,
                    onDragStopped = { mini.release(it, density.density) },
                )
                .clickable(null, null, onClickLabel = stringResource(R.string.larger)) { mini.settle(false) },
        )

        val asked = lists.asked
        if (sheets.none(Sheet::visible) && asked == null && shared.value == null) return@BoxWithConstraints
        // A tall video leaves too little room to read, so the sheet covers a part of it.
        val height = with(density) { (upright.height - minOf(inline.bottom + 5.dp.toPx(), upright.height * 0.4f)).toDp() }
        val lowest = Modifier.align(Alignment.BottomCenter).then(if (showsBelow) below else Modifier)
        val low = lowest.height(height)
        val side = with(density) { Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panelWidth.toDp()).behindCard() }
        if (sheet.visible) when {
            sheet.page == Page.Description -> playback.video?.let {
                if (sheet.beside) DescriptionSheet(playback, it, sheet, { id, name -> visit(Owner(id, name, null)) }, 0.dp, side)
                else if (showsBelow) Box(standing) { DescriptionSheet(playback, it, sheet, openChannel, edge, low) }
            }
            sheet.page == Page.Video -> if (sheet.beside) VideoSheet(playback, sheet, 0.dp, side) else Box(standing) { VideoSheet(playback, sheet, edge, lowest.heightIn(max = height)) }
            sheet.beside -> ChapterSheet(playback, sheet, 0.dp, side)
            else -> Box(standing) { ChapterSheet(playback, sheet, edge, low) }
        }
        val above = with(density) { upright.height.toDp() } - height
        val status = with(density) { top.toDp() }
        val comments = playback.comments
        val chat = playback.chat
        if (commentSheet.visible && (comments != null || chat != null)) {
            val open = { id: String, name: String -> visit(Owner(id, name, null)) }
            if (commentSheet.beside) CommentSheet(playback, comments, chat, commentSheet, onSheet, open, 0.dp, side)
            else Box(standing) { CommentSheet(playback, comments, chat, commentSheet, remember { Between(onSheet, dark, commentSheet::full) }, open, edge, low, above, status) }
        }
        if (channelSheet.visible && showsBelow) playback.channel?.let {
            val subscribe = { on: Boolean -> playback.subscribe(it.id, it.name, on) }
            Box(standing) {
                ChannelPage(it, playback.subscribed(it.id), subscribe, channelSheet, remember { Between(onSheet, dark, channelSheet::full) }, edge, low, above, status, playback::open)
                PostCommentSheet(it, channelSheet, false, dark, openChannel, edge, low, above, status)
            }
        }
        if (queueSheet.visible) CompositionLocalProvider(LocalOpenChannel provides visit) {
            if (queueSheet.beside) QueueSheet(playback, queueSheet, onSheet, 0.dp, side)
            else Box(standing) { QueueSheet(playback, queueSheet, remember { Between(onSheet, dark, queueSheet::full) }, edge, low, above, status) }
        }
        if (playback.mini) return@BoxWithConstraints
        val covers = sheets.any(Sheet::visible)
        val over: @Composable BoxScope.(Dp, Modifier) -> Unit = { bottom, modifier ->
            asked?.let { SaveTo(lists, it, onSheet, bottom, covers, modifier) }
            shared.value?.let { ShareSheet(it, onSheet, bottom, covers, modifier) { shared.value = null } }
        }
        if (showsBelow) Box(standing) { over(edge, low) }
        else if (sheets.any { it.visible && it.beside }) over(0.dp, side)
        else if (covers) over(edge, low)
    }
}

/** What the player does with a video. */
class Shown(playback: Playback) {
    var state by mutableIntStateOf(playback.player.playbackState)
    var wanted by mutableStateOf(playback.player.playWhenReady)
}

@Composable
fun shown(playback: Playback): Shown {
    val player = playback.player
    val stage = remember(playback.id) { Shown(playback) }
    DisposableEffect(stage) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                stage.state = player.playbackState
                stage.wanted = player.playWhenReady
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return stage
}

@Composable
fun SmallWindow(playing: Boolean, ratio: Float, bounds: WindowRect) {
    val activity = LocalActivity.current!!
    val leaving = playing && LocalSettings.current[Switch.SmallWindow]
    DisposableEffect(activity, leaving, ratio, bounds) {
        // Android refuses windows that are narrower or wider than this.
        val window = Rational((ratio.coerceIn(0.42f, 2.39f) * 1000).toInt(), 1000)
        val params = PictureInPictureParams.Builder().setAspectRatio(window).setSourceRectHint(bounds)
        activity.setPictureInPictureParams(params.setAutoEnterEnabled(leaving).build())
        onDispose { activity.setPictureInPictureParams(params.setAutoEnterEnabled(false).build()) }
    }
}

/** Whether [waiting] has gone on for so long that the screen says so. */
@Composable
fun lasts(waiting: Boolean): Boolean {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(1_000)
        long = waiting
    }
    return long
}

/** From the start of the title below the video to the buttons under it. */
private val TITLE = 56.dp

private class VideoHead {
    var last = 0f
}

/** How far the video has shrunk, from 0 to 1. [first] is where the first thing below it stands, null once that is gone, [run] the way to the bar. */
fun shrunk(first: Int?, run: Float) = if (first == null) 1f else (-first / run).coerceIn(0f, 1f)

/** From [from] to [to]. A tall video stays wide for longer and loses its top and bottom instead, so little is empty beside it. */
fun shrink(from: Rect, to: Rect, share: Float, ratio: Float): Rect {
    val across = share.pow(maxOf(1f, 1 / ratio))
    return Rect(lerp(from.left, to.left, across), lerp(from.top, to.top, share), lerp(from.right, to.right, across), lerp(from.bottom, to.bottom, share))
}

/** Where the whole video lies when [seen] is the part that shows. */
fun cover(seen: Rect, ratio: Float): Rect {
    val width = maxOf(seen.width, seen.height * ratio)
    val size = Size(width, width / ratio)
    return Rect(seen.center - Offset(size.width / 2, size.height / 2), size)
}

/** Where a Short lies: it fills the window as long as at most a tenth is lost on each side, otherwise it shows whole. */
fun fill(window: Size, ratio: Float): Rect {
    val width = minOf(window.height * ratio, window.width / 0.8f)
    if (width / ratio < 0.9f * window.height) return fit(window, ratio)
    return Rect(Offset((window.width - width) / 2, (window.height - width / ratio) / 2), Size(width, width / ratio))
}
