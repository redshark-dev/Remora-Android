package io.github.redshark_dev.remora

import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val shade = Color(0xB3000000)
private val shortNameStyle = onVideoStyle.copy(fontSize = smallTitleType.fontSize, lineHeight = smallTitleType.lineHeight)
private val shortChannelStyle = videoNoteStyle.copy(fontSize = metaType.fontSize, lineHeight = metaType.lineHeight, fontWeight = metaType.fontWeight)
private val shortTimeStyle = onVideoStyle.copy(fontFeatureSettings = DIGITS)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShortScreen(playback: Playback, inPictureInPicture: Boolean) = BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
    val player = playback.player
    val stage = shown(playback)
    val playing = playback.playing
    val stopped = playback.stopped
    val running = stage.wanted && stage.state != Player.STATE_ENDED
    val ratio = stage.ratio ?: (9f / 16)
    val density = LocalDensity.current
    val window = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    val whole = fit(window, ratio)
    // Without room for the title next to the video, it lies on it.
    val beside = !inPictureInPicture && window.width > window.height && whole.left > with(density) { 120.dp.toPx() }
    val video = if (beside || inPictureInPicture) whole else fill(window, ratio)
    SmallWindow(running && !stopped, ratio, remember(video) { video.toAndroidRectF().toRect() })

    val scope = rememberCoroutineScope()
    val sheet = remember(playback.id) { Sheet(scope) }
    val channelSheet = remember(playback.id) { Sheet(scope) }
    val commentSheet = remember(playback.id) { Sheet(scope) }
    val sheets = listOf(sheet, commentSheet, channelSheet)
    val lists = LocalMyLists.current
    val shared = LocalShared.current
    val openChannel = { id: String, name: String ->
        playback.openChannel(id, name)
        channelSheet.show(beside = beside)
    }
    BackHandler(onBack = playback::close)
    BackHandler(sheet.open, sheet::close)
    BackHandler(commentSheet.open, commentSheet::close)
    BackHandler(channelSheet.open, channelSheet::close)
    val activity = LocalActivity.current!!
    DisposableEffect(beside) {
        if (beside) activity.hideBars()
        onDispose { if (beside) activity.showBars() }
    }
    DisposableEffect(beside, sheet) {
        onDispose {
            sheets.forEach(Sheet::close)
            shared.value = null
        }
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }

    val panel = with(density) { minOf((if (channelSheet.visible || commentSheet.visible) 360.dp else if (sheet.page == Page.Video) 280.dp else 300.dp).toPx(), window.width * 0.45f) } + WindowInsets.displayCutout.getRight(density, LocalLayoutDirection.current)
    val asking by animateFloatAsState(if (beside && (lists.asked != null || shared.value != null)) 1f else 0f, spring(stiffness = 400f))
    val opened = { maxOf(asking, sheets.maxOf { if (it.beside) 1 - it.hidden else 0f }) }
    // A panel pushes the video only as far as it would cover it.
    val pushed = { (video.right - window.width + panel * opened()).coerceAtLeast(0f) }
    val turn = remember(playback, window, density) { Turn(playback, window.height, density.density) }
    AndroidView(
        { SurfaceView(it).also(player::setVideoSurfaceView) },
        Modifier.layout { measurable, constraints ->
            val placed = measurable.measure(Constraints.fixed(video.width.roundToInt(), video.height.roundToInt()))
            layout(constraints.maxWidth, constraints.maxHeight) { placed.place((video.left - pushed()).roundToInt(), (video.top + turn.offset).roundToInt()) }
        },
        onRelease = player::clearVideoSurfaceView,
    ) { it.keepScreenOn = running && !stopped }
    Pictures(playback, turn, window.height, { !playback.framed || playback.soundOnly }) { room, ratio -> (if (beside || inPictureInPicture) fit(room, ratio) else fill(room, ratio)).size }
    if (inPictureInPicture) return@BoxWithConstraints

    var scrubbing by remember(playback.id) { mutableStateOf(false) }
    val rest by animateFloatAsState(if (scrubbing) 0f else 1f, blink)
    val settings = LocalSettings.current
    val haptics = LocalHapticFeedback.current
    val tap = { if (playback.stopped) playback.retry() else playback.toggle() }
    val action = stringResource(if (running) R.string.pause else R.string.play)
    val asked = lists.asked
    val calm = sheets.none(Sheet::visible) && asked == null && shared.value == null
    val safe = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    val top = with(density) { safe.getTop(this).toDp() }
    val before = playback.before?.let { stringResource(R.string.previous_video) }
    val after = playback.after?.let { stringResource(R.string.next_video) }
    val shown = remember(playback.id) { Animatable(0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, blink) }
    Box(
        Modifier.draggable(turn.drag, Orientation.Vertical, calm, onDragStopped = { turn.release(it) }).fillMaxSize().graphicsLayer {
            alpha = (1 - abs(turn.offset) / (size.height / 10)).coerceIn(0f, shown.value)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    ) {
        Box(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = action
                    onClick { tap(); true }
                    customActions = listOfNotNull(
                        after?.let { CustomAccessibilityAction(it) { playback.next(); true } },
                        before?.let { CustomAccessibilityAction(it) { playback.previous(); true } },
                    )
                }
                .pointerInput(playback) { tapsAndHolds(playback, settings, haptics, {}) { tap() } },
        )

        // Nothing of the Short before fades out over this one.
        key(playback.id) {
            AnimatedVisibility(!running && !stopped && !scrubbing, Modifier.align(Alignment.Center), fadeIn(blink), fadeOut(blink)) {
                val play = painterResource(R.drawable.ic_play_filled)
                Box(
                    Modifier.size(128.dp).drawBehind {
                        drawCircle(Brush.radialGradient(listOf(Color(0x66000000), Color.Transparent)))
                        val edge = 40.dp.toPx()
                        translate((size.width - edge) / 2, (size.height - edge) / 2) { with(play) { draw(Size(edge, edge)) } }
                    },
                )
            }
            val waiting = playback.video == null || stage.wanted && stage.state == Player.STATE_BUFFERING && !scrubbing
            AnimatedVisibility(lasts(waiting) && !stopped, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) { Spinner(64.dp, Color.White, shadow = 0.15f) }
            Stopped(playback)
        }
        Faster(playback.held != null, top)

        val caption = @Composable { if (!stopped && !scrubbing) playback.caption?.let { Caption(it, smallTitleType) } }
        val overlay = Modifier.graphicsLayer { alpha = rest }
        if (!beside) Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.verticalGradient(0f to Color(0x66000000), 0.15f to Color.Transparent, 0.65f to Color.Transparent, 1f to shade))
            },
        )
        Row(overlay.windowInsetsPadding(safe).fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween) {
            Corner(R.drawable.ic_more, R.string.close, playback::close)
            Corner(R.drawable.ic_settings, R.string.video_settings) {
                if (sheet.open && sheet.page == Page.Video) sheet.close() else sheet.show(Page.Video, beside)
            }
        }
        val describe = { sheet.show(Page.Description, beside) }
        val visit = { playback.video?.let { openChannel(it.channel, it.author) } ?: Unit }
        val comment = { commentSheet.show(beside = beside) }
        if (beside) with(density) {
            Column(
                overlay.width(video.left.toDp()).fillMaxHeight().windowInsetsPadding(safe).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                Arrangement.spacedBy(8.dp, Alignment.Bottom),
            ) {
                Parts(playback)
                Owner(playback, visit)
                Title(playback, Modifier.fillMaxWidth(), describe)
            }
            Icons(playback, comment, Modifier.graphicsLayer { alpha = rest * (1 - opened()) }.offset(video.right.toDp() + 8.dp).align(Alignment.BottomStart).padding(bottom = 16.dp))
            val lane = Modifier.offset { IntOffset((video.left - pushed()).roundToInt(), 0) }.width(video.width.toDp()).align(Alignment.BottomStart)
            Box(lane.padding(bottom = 48.dp), Alignment.Center) { caption() }
            Line(playback, playing, lane, 0.dp, { 1 - rest }) { scrubbing = it }
        } else {
            Row(
                overlay.align(Alignment.BottomCenter).windowInsetsPadding(safe).fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 48.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(), Alignment.Center) { caption() }
                    Parts(playback)
                    Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Owner(playback, visit)
                        Title(playback, Modifier.weight(1f), describe)
                    }
                }
                Icons(playback, comment, Modifier)
            }
            Line(playback, playing, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(safe).padding(horizontal = 16.dp).fillMaxWidth(), 12.dp, { 1 - rest }) { scrubbing = it }
        }
    }

    if (calm) return@BoxWithConstraints
    val height = maxHeight * 0.6f
    val low = Modifier.align(Alignment.BottomCenter)
    val side = with(density) { Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panel.toDp()).behindCard() }
    val part = if (beside) side else low.height(height)
    val bottom = if (beside) 0.dp else with(density) { safe.getBottom(this).toDp() }
    if (sheet.visible) {
        if (sheet.page == Page.Video) VideoSheet(playback, sheet, bottom, if (beside) side else low.heightIn(max = height))
        else playback.video?.let { DescriptionSheet(playback, it, sheet, openChannel, bottom, part) }
    }
    val above = if (beside) 0.dp else maxHeight - height
    if (commentSheet.visible) playback.comments?.let {
        val colours = if (beside) onSheet else remember { Between(onSheet, dark, commentSheet::full) }
        CommentSheet(playback, it, null, commentSheet, colours, openChannel, bottom, part, above, top)
    }
    if (channelSheet.visible) playback.channel?.let {
        val colours = if (beside) onSheet else remember { Between(onSheet, dark, channelSheet::full) }
        ChannelPage(it, playback.subscribed(it.id), { on -> playback.subscribe(it.id, it.name, on) }, channelSheet, colours, bottom, part, above, top, playback::open)
        PostCommentSheet(it, channelSheet, beside, dark, openChannel, bottom, part, above, top)
    }
    val covers = sheets.any(Sheet::visible)
    if (asked != null) SaveTo(lists, asked, onSheet, bottom, covers, part)
    shared.value?.let { ShareSheet(it, onSheet, bottom, covers, part) { shared.value = null } }
}

@Composable
private fun Owner(playback: Playback, visit: () -> Unit) = key(playback.id) {
    val channel = stringResource(R.string.channel)
    RoundedImage(
        playback.picture ?: playback.about?.avatar, 20.dp, { hairline },
        Modifier.clickable(playback.video != null, stringResource(R.string.channel), Role.Button, onClick = visit).semantics { contentDescription = channel }.size(40.dp),
    )
}

@Composable
private fun Title(playback: Playback, modifier: Modifier, describe: () -> Unit) = Column(
    modifier.clickable(playback.video != null, stringResource(R.string.description), Role.Button, onClick = describe),
) {
    val short = playback.short
    BasicText(short?.title.orEmpty(), style = shortNameStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
    BasicText(short?.channel.orEmpty(), style = shortChannelStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
}

@Composable
private fun ColumnScope.Parts(playback: Playback) = AnimatedContent(
    (playback.skip ?: playback.skippable).takeIf { !playback.stopped },
    Modifier.align(Alignment.End),
    { fadeIn(blink) togetherWith fadeOut(blink) using null },
    Alignment.BottomEnd,
) {
    when (it) {
        is Playback.Skip -> Skipped(it, playback)
        is Segment -> Skippable(it, playback)
    }
}

@Composable
private fun Icons(playback: Playback, comment: () -> Unit, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    key(playback.id) {
        Thumb(Shelf.Liked, playback.shelves, playback::tap, playback.about?.likes, playback.asking != null, dark)
        Thumb(Shelf.Disliked, playback.shelves, playback::tap, playback.dislikes?.ifEmpty { null }, playback.dislikes == null, dark)
        playback.comments?.let {
            Column(
                Modifier.clickable(role = Role.Button, onClick = comment).size(48.dp, 56.dp),
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(R.drawable.ic_comments, stringResource(R.string.comments), dark.text)
                BasicText(it.count, style = labelType.copy(dark.text, fontWeight = FontWeight.SemiBold), maxLines = 1)
            }
        }
        val save = stringResource(R.string.save)
        Box(Modifier.saves(playback).semantics { contentDescription = save }.size(48.dp), Alignment.Center) { SaveIcon(playback) }
        Share(playback, Modifier.size(48.dp))
    }
}

/** Everything that moves with the playback or the finger is read while drawing. */
@Composable
private fun Line(playback: Playback, playing: Boolean, modifier: Modifier, above: Dp, preview: () -> Float, onScrub: (Boolean) -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val player = playback.player
    var position by remember(playback.id) { mutableLongStateOf(player.currentPosition) }
    var length by remember(playback.id) { mutableLongStateOf(0) }
    val duration by remember(playback.id) { derivedStateOf { if (length > 0) length else (playback.video?.seconds ?: 0) * 1000 } }
    var dragged by remember(playback.id) { mutableFloatStateOf(-1f) }
    var width by remember { mutableIntStateOf(1) }
    // TalkBack speaks every change, so this one does not follow the playback.
    var announced by remember(playback.id, playing) { mutableLongStateOf(player.currentPosition) }
    LaunchedEffect(playback.id, playing) {
        while (true) {
            withFrameMillis {}
            position = player.currentPosition
            if (player.duration > 0) length = player.duration
            if (!playing) break
            // As often as the line grows by a pixel.
            delay((length / width).coerceIn(8, 250))
        }
    }
    val time by remember(playback.id) {
        derivedStateOf { clock(playback.running(if (dragged < 0) position else (dragged * duration).toLong())) }
    }
    val pulled by remember(playback.id) { derivedStateOf { dragged >= 0 } }
    AnimatedVisibility(pulled, enter = fadeIn(blink), exit = fadeOut(blink)) {
        BasicText(stringResource(R.string.time, time, clock(playback.running(duration))), Modifier.padding(bottom = 4.dp), shortTimeStyle)
    }
    fun seek(to: Long) {
        player.seekTo(to)
        position = to
        announced = to
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .spoken(playback, announced, duration, ::seek)
            .onSizeChanged { width = it.width }
            .pointerInput(playback.id) {
                seeks(player, { duration > 0 }, {
                    dragged = (it.x / size.width).coerceIn(0f, 1f)
                    (dragged * duration).toLong()
                }, ::seek) {
                    onScrub(it)
                    if (!it) dragged = -1f
                }
            }
            .drawBehind {
                val thick = lerp(2f, 5f, preview()).dp.toPx()
                val at = Offset(0f, size.height - above.toPx() - thick)
                val played = if (dragged >= 0) dragged else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                drawRoundRect(Color.White, at, Size(size.width, thick), CornerRadius(thick / 2), alpha = 0.3f)
                drawRoundRect(Color.White, at, Size(size.width * played, thick), CornerRadius(thick / 2))
            },
    )
}
