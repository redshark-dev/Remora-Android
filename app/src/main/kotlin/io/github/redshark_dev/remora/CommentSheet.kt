package io.github.redshark_dev.remora

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Comment
import io.github.redshark_dev.remora.youtube.Passage
import kotlinx.coroutines.flow.first

private val ABOVE_ROW = 12.dp

/** YouTube sends this many replies at once. */
private const val REPLIES = 10

/** Shows the [comments], the [chat] of a past stream, or a switch for both. */
@Composable
fun CommentSheet(
    playback: Playback,
    comments: OpenComments?,
    chat: OpenChat?,
    sheet: Sheet,
    colours: Colours,
    openChannel: (id: String, name: String) -> Unit,
    bottom: Dp,
    modifier: Modifier,
    above: Dp = 0.dp,
    status: Dp = 0.dp,
) {
    val bar = !sheet.beside || chat != null
    val replay = chat?.takeIf { it.chosen }
    val name = stringResource(if (replay == null) R.string.comments else R.string.chat_replay)
    SheetFrame(
        sheet,
        name,
        modifier,
        colours,
        {
            if (bar) Bar(
                colours,
                R.drawable.ic_down,
                R.string.close,
                if (sheet.beside) null else sheet::close,
                Modifier.padding(bottom = bottom),
                start = {
                    if (chat == null) return@Bar
                    if (comments != null) ChatSwitch(chat, colours)
                    Spacer(Modifier.weight(1f))
                    ToTime(chat, playback)
                },
                pill = null,
            )
        },
        above,
        status,
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            BasicText(name, Modifier.semantics { heading() }, titleType.copy(colours.text), maxLines = 1)
            BasicText(if (replay == null) comments?.count.orEmpty() else "", Modifier.weight(1f), metaType.copy(colours.secondary), maxLines = 1)
            if (replay != null) Menu(replay.orders, replay.order, { it.label }, buttonType, colours, Modifier, atEnd = true, choose = replay::show)
            else if (comments != null) Menu(CommentOrder.entries, comments.order, { it.label }, buttonType, colours, Modifier, atEnd = true, choose = comments::show)
        }
        val end = bottom + if (bar) underBar() else 16.dp
        val look = remember(sheet.beside, colours) { Look(sheet.beside, colours) }
        val link = links(playback, colours, openChannel)
        if (replay != null) ChatReplay(playback, replay, look, end, link, openChannel)
        else if (comments != null) CommentList(comments, look, end, link, openChannel)
    }
}

@Composable
private fun CommentList(comments: OpenComments, look: Look, end: Dp, link: (Passage) -> LinkAnnotation?, openChannel: (id: String, name: String) -> Unit) {
    val colours = look.colours
    LaunchedEffect(comments) { comments.show() }
    key(comments.order) {
        val feed = comments.feed
        val list = comments.list
        LoadAhead(feed, list) { comments.rows.size }
        val request = feed.request
        val light = light(request)
        if (request == null && feed.items.isEmpty()) Rest(feed, light, Missing.Comments, colours, Modifier.fillMaxSize().padding(bottom = end))
        else Rows(list, end, Dp.Infinity, 0.dp, 0.dp, 0.dp) {
            entries(light, request != null, list, comments.rows, { it.key }, "comment", { _, row -> CommentShape(light, row, look) }) {
                Box(Modifier.animateItem(placementSpec = null, fadeOutSpec = null)) {
                    when (it) {
                        is CommentRow.Said -> Said(it.comment, look, Modifier.trunk(look, it.unfolded), it.unfolded, link, openChannel) { comments.fold(it.comment) }
                        is CommentRow.Reply -> Said(it.comment, look, Modifier.branch(look, look.picture / 2, it.last), false, link, openChannel, null)
                        is CommentRow.More -> More(it, look)
                    }
                }
            }
            wide("rest") { Rest(feed, light, Missing.Comments, colours, Modifier.fillMaxWidth(), false) }
        }
    }
}

/** Lies over the [page] of the channel, whose own colours are [colours]. */
@Composable
fun BoxScope.PostCommentSheet(
    channel: OpenChannel,
    page: Sheet,
    beside: Boolean,
    colours: Colours,
    openChannel: (id: String, name: String) -> Unit,
    bottom: Dp,
    modifier: Modifier,
    above: Dp,
    status: Dp,
) {
    val comments = channel.comments ?: return
    val scope = rememberCoroutineScope()
    val sheet = remember(comments) { Sheet(scope) }
    LaunchedEffect(sheet, beside) {
        sheet.show(beside = beside)
        snapshotFlow { sheet.visible }.first { !it }
        channel.closeComments()
    }
    BackHandler(sheet.open, sheet::close)
    val covers by remember(page, sheet) { derivedStateOf { !page.beside && (sheet.beside || page.above == 0 || page.full == 1f) } }
    if (covers) Scrim(sheet)
    val look = remember(sheet, beside, colours) { if (colours !== dark) colours else if (beside) onSheet else Between(onSheet, dark, sheet::full) }
    CommentSheet(
        LocalPlayback.current,
        comments,
        null,
        sheet,
        look,
        { id, name -> if (id == channel.id) sheet.close() else openChannel(id, name) },
        bottom,
        modifier,
        above,
        status,
    )
}

/** A comment or message is laid out more tightly [beside] the video, where its text takes the whole width. */
class Look(val beside: Boolean, val colours: Colours) {
    val picture = if (beside) 18.dp else 28.dp
    val gap = if (beside) 8.dp else 12.dp
    val words = if (beside) timeType.copy(colours.text, fontWeight = FontWeight.Normal) else textType.copy(colours.text)
}

/** Starts the line that leads to the replies, clear of the text. */
private fun Modifier.trunk(look: Look, unfolded: Boolean) = if (!unfolded) this else drawWithCache {
    val x = look.picture.toPx() / 2
    val from = if (look.beside) size.height - 8.dp.toPx() else (ABOVE_ROW + look.picture + 4.dp).toPx()
    onDrawBehind { drawLine(look.colours.chosen, Offset(x, from), Offset(x, size.height), line.toPx()) }
}

/** Turns off the line to what has its middle at [middle], and goes on unless it is the [last]. */
private fun Modifier.branch(look: Look, middle: Dp, last: Boolean) = drawWithCache {
    val x = look.picture.toPx() / 2
    val y = (ABOVE_ROW + middle).toPx()
    val bend = 8.dp.toPx()
    val way = Path().apply {
        moveTo(x, 0f)
        lineTo(x, y - bend)
        quadraticTo(x, y, x + bend, y)
        lineTo((look.picture + look.gap - 4.dp).toPx(), y)
    }
    val stroke = Stroke(line.toPx(), cap = StrokeCap.Round)
    onDrawBehind {
        drawPath(way, look.colours.chosen, style = stroke)
        if (!last) drawLine(look.colours.chosen, Offset(x, 0f), Offset(x, size.height), line.toPx())
    }
}.padding(start = look.picture + look.gap)

@Composable
private fun Said(
    comment: Comment,
    look: Look,
    modifier: Modifier,
    unfolded: Boolean,
    link: (Passage) -> LinkAnnotation?,
    openChannel: (id: String, name: String) -> Unit,
    fold: (() -> Unit)?,
) {
    val colours = look.colours
    val visit = comment.channel?.let { id -> Modifier.clickable(role = Role.Button) { openChannel(id, comment.author) } } ?: Modifier
    val picture = @Composable { RoundedImage(comment.picture, look.picture / 2, { colours.chosen }, Modifier.clearAndSetSemantics {}.then(visit).size(look.picture)) }
    val head = @Composable {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                val name = if (comment.creator) buttonType.copy(colours.text) else metaType.copy(colours.secondary)
                BasicText(comment.author, Modifier.weight(1f, fill = false).then(visit), name, overflow = TextOverflow.Ellipsis, maxLines = 1)
                if (comment.pinned) Icon(R.drawable.ic_pin, stringResource(R.string.pinned), colours.secondary)
            }
            BasicText(comment.age.orEmpty(), style = metaType.copy(colours.secondary), maxLines = 1)
        }
    }
    val words = @Composable {
        val context = LocalContext.current
        val text = remember(comment) {
            buildAnnotatedString {
                for (passage in comment.text) link(passage)?.let { withLink(it) { append(passage.text) } } ?: append(passage.text)
            }
        }
        Cut(text, look.words, colours) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text.text))
        }
        if (comment.likes != null || comment.loved || comment.replies != null) Row(
            Modifier.padding(top = 8.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            if (comment.likes != null || comment.loved) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                comment.likes?.let {
                    Icon(R.drawable.ic_like_small, stringResource(R.string.likes), colours.secondary)
                    BasicText(it, style = buttonType.copy(colours.secondary), maxLines = 1)
                }
                if (comment.loved) Icon(R.drawable.ic_heart, stringResource(R.string.loved), colours.secondary)
            }
            if (comment.replies != null && fold != null) Row(
                Modifier.clickable(role = Role.Button, onClick = fold),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                BasicText(if (comment.replies == "1") stringResource(R.string.one_reply) else stringResource(R.string.replies, comment.replies.orEmpty()), style = buttonType.copy(colours.text), maxLines = 1)
                Icon(if (unfolded) R.drawable.ic_up else R.drawable.ic_more, null, colours.text)
            }
        }
    }
    if (look.beside) Column(modifier.padding(vertical = ABOVE_ROW), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(look.gap), verticalAlignment = Alignment.CenterVertically) {
            picture()
            head()
        }
        Column { words() }
    } else Row(modifier.padding(vertical = ABOVE_ROW), Arrangement.spacedBy(look.gap)) {
        picture()
        Column {
            head()
            Spacer(Modifier.height(4.dp))
            words()
        }
    }
}

@Composable
private fun More(row: CommentRow.More, look: Look) {
    val rest = row.replies.rest
    if (rest is Feed.Rest.Failed) {
        val reason = stringResource(rest.reason)
        ShowAtTop(remember(rest) { Message(reason) })
    }
    val press = when (rest) {
        is Feed.Rest.More -> ({ row.replies.more(rest) })
        is Feed.Rest.Failed -> rest.retry
        else -> null
    }
    val left = row.comment.replies?.toIntOrNull()?.minus(row.replies.items.size)?.takeIf { it in 1..REPLIES } ?: REPLIES
    BasicText(
        when (rest) {
            is Feed.Rest.More -> pluralStringResource(R.plurals.more_replies, left, left)
            is Feed.Rest.Failed -> stringResource(R.string.try_again)
            else -> stringResource(R.string.loading)
        },
        Modifier.branch(look, 9.dp, true).then(if (press != null) Modifier.clickable(role = Role.Button, onClick = press) else Modifier).padding(vertical = ABOVE_ROW),
        buttonType.copy(if (press != null) look.colours.text else look.colours.secondary),
        maxLines = 1,
    )
}

@Composable
private fun CommentShape(light: Light, row: Int, look: Look) = Row(Modifier.padding(vertical = ABOVE_ROW), Arrangement.spacedBy(look.gap)) {
    Spacer(Modifier.size(look.picture).shape(light, look.colours, look.picture / 2, row))
    Column {
        Bar(light, metaType, look.colours, Modifier.width(96.dp), row)
        for (width in listOf(0.96f, 0.62f)) Bar(light, look.words, look.colours, Modifier.fillMaxWidth(width), row)
        Bar(light, buttonType, look.colours, Modifier.padding(top = 8.dp).width(64.dp), row)
    }
}
