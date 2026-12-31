package io.github.redshark_dev.remora

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Says how many [comments] there are and how many videos wait. A [chat] shows only without comments. Pulling a half up brings its sheet along. */
@Composable
fun SheetButton(comments: OpenComments?, chat: Boolean, commentSheet: Sheet, waiting: Int, queueSheet: Sheet, modifier: Modifier) =
    Row(modifier.height(BAR).floats().ground { dark.fill }.animateContentSize(), verticalAlignment = Alignment.CenterVertically) {
        if (comments != null) Half(R.drawable.ic_comments, R.string.comments, commentSheet, Modifier.weight(1f, fill = false)) {
            BasicText(comments.count, style = bodyType.copy(dark.secondary), maxLines = 1)
        }
        else if (chat) Half(R.drawable.ic_chat_replay, R.string.chat_replay, commentSheet, Modifier.weight(1f, fill = false)) {}
        if (comments != null || chat) Divider { hairline }
        Half(R.drawable.ic_lists, R.string.queue, queueSheet, Modifier) {
            if (waiting > 0) Box(
                Modifier.height(20.dp).widthIn(min = 20.dp).background(dark.text, CircleShape).padding(horizontal = 4.dp),
                Alignment.Center,
            ) { BasicText("%,d".format(waiting), style = labelType.copy(dark.background), maxLines = 1) }
        }
    }

@Composable
private fun Half(@DrawableRes icon: Int, @StringRes label: Int, sheet: Sheet, modifier: Modifier, count: @Composable () -> Unit) = Row(
    modifier
        .clickable(role = Role.Button) { sheet.show() }
        .draggable(rememberDraggableState { sheet.drag(it) }, Orientation.Vertical, onDragStarted = { sheet.grab() }, onDragStopped = { sheet.release(it) })
        .fillMaxHeight()
        .padding(horizontal = 16.dp),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    Icon(icon, null, dark.text)
    BasicText(stringResource(label), Modifier.weight(1f, fill = false), bodyType.copy(dark.text, fontWeight = titleType.fontWeight), overflow = TextOverflow.Ellipsis, maxLines = 1)
    count()
}

@Composable
fun QueueSheet(playback: Playback, sheet: Sheet, colours: Colours, bottom: Dp, modifier: Modifier, above: Dp = 0.dp, status: Dp = 0.dp) {
    val queue = playback.queue
    val coming = queue.coming
    val (earlier, waiting) = with(queue) { earlier.shown() to waiting.shown() }
    val mine = LocalMyLists.current
    val watched = LocalWatched.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val list = rememberLazyGridState()
    LoadTitles(list, remember(queue) { (queue.earlier + queue.waiting).filter { it.title.isEmpty() }.associate { it.key to it.video } })
    val selection = remember { Selection(Queued::key, Queued::length) { playback.queue.coming } }
    var unfolded by remember { mutableStateOf(false) }
    // What had been removed when everything was cleared.
    var before by remember { mutableStateOf<Set<Long>?>(null) }
    val undo = before?.takeIf { coming.isEmpty() }
    val carry = remember {
        Carry(
            list,
            scope,
            { key -> playback.queue.waiting.any { it.key == key } },
            { key, to -> playback.change(playback.queue.move(key as Long, to as Long)) },
            { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) },
        )
    }
    DisposableEffect(playback) { onDispose { playback.change(playback.queue.tidy()) } }
    BackHandler(selection.active, selection::end)
    fun act(label: Int, icon: Int, change: Queue.(Set<Long>) -> Queue) =
        SwipeAction(label, { icon }) { playback.change(playback.queue.change(selection.chosen.map(Queued::key).toSet())) }
    SheetFrame(
        sheet,
        stringResource(R.string.queue),
        modifier,
        colours,
        {
            val active = selection.active
            if (active || !sheet.beside) Bar(
                colours,
                if (active) R.drawable.ic_close else R.drawable.ic_down,
                R.string.close,
                if (active) selection::end else sheet::close,
                Modifier.padding(bottom = bottom),
                start = {
                    if (active) return@Bar
                    val repeat = queue.repeat
                    Round(colours, Modifier.width(BAR), { playback.change(queue.copy(repeat = repeat.next())) }) {
                        val label = when (repeat) {
                            Repeat.Off -> R.string.repeat_off
                            Repeat.All -> R.string.repeat_all
                            Repeat.One -> R.string.repeat_one
                        }
                        Icon(if (repeat == Repeat.One) R.drawable.ic_repeat_one else R.drawable.ic_repeat, stringResource(label), if (repeat == Repeat.Off) colours.secondary else colours.text)
                    }
                    Spacer(Modifier.weight(1f))
                    if (coming.isNotEmpty() || undo != null) Round(colours, Modifier.width(104.dp), {
                        before = if (undo == null) queue.gone else null
                        playback.change(if (undo == null) queue.mark(coming.map(Queued::key), true) else queue.mark(queue.gone - undo, false))
                    }) {
                        if (undo == null) BasicText(stringResource(R.string.clear), style = bodyType.copy(colours.text, fontWeight = titleType.fontWeight))
                        else Icon(R.drawable.ic_undo, stringResource(R.string.bring_back), colours.text)
                    }
                },
                pill = if (!active) null else {
                    {
                        val actions = listOf(
                            act(R.string.next, R.drawable.ic_first, Queue::raise),
                            act(R.string.last, R.drawable.ic_last, Queue::lower),
                            SwipeAction(R.string.list, { R.drawable.ic_folder }) {
                                val videos = selection.chosen.map(Queued::kept).distinctBy(Kept::video)
                                mine.ask(videos.map(Kept::video)) { videos }
                            },
                            watched.marking { selection.chosen.map(Queued::kept).distinctBy(Kept::video) },
                            SwipeAction(R.string.remove, { R.drawable.ic_trash }) {
                                playback.change(playback.queue.mark(selection.chosen.map(Queued::key), true))
                                selection.end()
                            },
                        )
                        Selecting(selection, actions, colours) {}
                    }
                },
            )
        },
        above,
        status,
    ) {
        if (selection.active) SelectedHead(selection, colours)
        else Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val style = metaType.copy(colours.secondary)
            BasicText(stringResource(R.string.queue), Modifier.semantics { heading() }, titleType.copy(colours.text), maxLines = 1)
            if (!sheet.beside && coming.isNotEmpty()) BasicText(pluralStringResource(R.plurals.count, coming.size, coming.size), style = style, maxLines = 1)
            if (playback.filling == null) duration(coming.length(Queued::length))?.let { BasicText(it, style = style, maxLines = 1) }
            Spacer(Modifier.weight(1f))
            if (earlier.isNotEmpty()) Row(
                Modifier.toggleable(unfolded, role = Role.Button) {
                    unfolded = it
                    list.requestScrollToItem(if (it) (earlier.size - 3).coerceAtLeast(0) else 0)
                }.height(48.dp),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                BasicText(stringResource(R.string.earlier, earlier.size), style = buttonType.copy(colours.secondary), maxLines = 1)
                Icon(if (unfolded) R.drawable.ic_up else R.drawable.ic_more, null, colours.secondary)
            }
        }
        val end = bottom + if (sheet.beside && !selection.active) 16.dp else underBar()
        if (waiting.isEmpty() && !unfolded && playback.filling == null)
            Empty(R.drawable.ic_lists, R.string.queue_empty, colours, Modifier.fillMaxSize().padding(bottom = end))
        else Rows(list, end, between = SMALL_GAP, top = 8.dp) {
            if (unfolded) items(earlier, Queued::key, contentType = { "earlier" }) {
                Box(Modifier.animateItem(fadeOutSpec = null)) {
                    val swipes = swipesOf(it.video, video = it::kept)
                    Swipeable(swipes.left, colours, { playback.jump(it.key) }, swipes.right, alone = true) { picture ->
                        Box(Modifier.graphicsLayer { alpha = if (it.key == queue.current?.key) 1f else 0.6f }) {
                            SmallRow(LocalTitles.current.shown(it.kept()), colours, false, picture)
                        }
                    }
                }
            }
            items(waiting, Queued::key, contentType = { "waiting" }) { queued ->
                val key = queued.key
                val step = { by: Int ->
                    coming.getOrNull(coming.indexOf(queued) + by)?.takeIf { queued in coming }?.let { to -> { playback.change(playback.queue.move(key, to.key)) } }
                }
                MovableVideo(
                    key,
                    LocalTitles.current.shown(queued.kept()),
                    key in queue.gone,
                    carry,
                    colours,
                    step,
                    if (selection.active) key in selection else null,
                    { selection.tap(key) },
                    { playback.jump(key) },
                    swipesOf(queued.video, video = queued::kept).left,
                    alone = true,
                ) { gone -> playback.change(playback.queue.mark(listOf(key), gone)) }
            }
        }
    }
}

@Composable
private fun Round(colours: Colours, modifier: Modifier, press: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clickable(role = Role.Button, onClick = press).height(BAR).floats().ground { colours.fill }, Alignment.Center, content = content)
