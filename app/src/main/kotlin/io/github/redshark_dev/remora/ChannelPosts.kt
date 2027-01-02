package io.github.redshark_dev.remora

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.Passage
import io.github.redshark_dev.remora.youtube.Post
import io.github.redshark_dev.remora.youtube.PostComments
import io.github.redshark_dev.remora.youtube.SearchResult

private const val LINES = 4

@Composable
fun Posts(channel: OpenChannel, selection: Selection<Kept>, colours: Colours, end: Dp, open: (SearchResult) -> Unit) {
    LaunchedEffect(channel) { channel.loadPosts() }
    val list = channel.list(Category.Posts)
    val posts = channel.foundPosts
    LoadAhead(channel.posts, list, ahead = 3) { channel.foundPosts.size }
    val request = channel.posts.request
    val light = light(request)
    val focus = LocalFocusManager.current
    val comment = { post: PostComments ->
        focus.clearFocus()
        channel.open(post)
    }.takeIf { LocalSettings.current[Switch.ShowComments] }
    // Read only once, or the page would compose again for each frame of a pull.
    val card = remember(colours) { Snapshot.withoutReadObservation { Colours(colours.fill, colours.inset, colours.chosen, colours.text, colours.secondary, colours.chosen) } }
    FeedRows(channel.posts, light, list, colours, end, Missing.Posts.unless(channel.searched(Category.Posts)), posts.isEmpty()) {
        entries(light, request != null, list, posts, { it.id }, "post", { _, row -> CardShape(light, row, colours, card) }) { Card(it, channel.name, channel.tapped[it.id] ?: PostTap(it.id), selection, colours, channel::tap, comment, open) }
    }
}

@Composable
private fun Card(post: Post, author: String, tapped: PostTap, selection: Selection<Kept>, colours: Colours, tap: (PostTap) -> Unit, comment: ((PostComments) -> Unit)?, open: (SearchResult) -> Unit) = Card(colours) {
    if (post.text.isNotEmpty()) Words(post.text, colours, open)
    if (post.images.isNotEmpty()) Images(post.images, colours)
    post.video?.let {
        LocalTitles.current.Ask(it.id)
        SmallVideo(it, author, selection, colours) { open(it.copy(channel = it.channel ?: author)) }
    }
    if (post.choices.isNotEmpty()) Choices(post, tapped.choice, colours, open) { tap(tapped.copy(choice = it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumbs(setOfNotNull(tapped.thumb), post.likes, null, colours, { colours.inset }) { tap(tapped.copy(thumb = it.takeIf { it != tapped.thumb })) }
        if (comment != null) post.comments?.let {
            Row(
                Modifier.clickable(role = Role.Button) { comment(it) }.pill { colours.inset }.height(48.dp).padding(horizontal = 12.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Icon(R.drawable.ic_comments, stringResource(R.string.comments), colours.text)
                if (it.count.isNotEmpty()) BasicText(it.count, style = buttonType.copy(colours.text), maxLines = 1)
            }
        }
        BasicText(post.age.orEmpty(), Modifier.weight(1f), metaType.copy(colours.secondary, textAlign = TextAlign.End), maxLines = 1)
    }
}

@Composable
private inline fun Card(colours: Colours, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().ground(RoundedCornerShape(12.dp)) { colours.fill }.padding(16.dp, 12.dp, 16.dp, 8.dp),
    Arrangement.spacedBy(8.dp),
    content = content,
)

@Composable
private fun CardShape(light: Light, row: Int, colours: Colours, card: Colours) = Card(colours) {
    Column { for (width in listOf(0.96f, 0.88f, 0.4f)) Bar(light, textType, card, Modifier.fillMaxWidth(width), row) }
    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(128.dp, 36.dp).shape(light, card, 18.dp, row))
        Spacer(Modifier.weight(1f))
        Bar(light, metaType, card, Modifier.width(64.dp), row)
    }
}

@Composable
private fun Words(passages: List<Passage>, colours: Colours, open: (SearchResult) -> Unit) {
    val text = remember(passages, colours) {
        val styles = TextLinkStyles(SpanStyle(colours.text, fontWeight = FontWeight.SemiBold))
        buildAnnotatedString {
            for (passage in passages) {
                val address = passage.url ?: passage.channel?.let { "https://www.youtube.com/channel/$it" }
                val link = address?.let { LinkAnnotation.Url(it, styles) }
                    ?: passage.video?.let { LinkAnnotation.Clickable(it, styles) { _ -> open(linked(it)) } }
                if (link == null) append(passage.text) else withLink(link) { append(passage.text) }
            }
        }
    }
    Cut(text, textType.copy(colours.text), colours)
}

/** A tap on a text that is cut shows all of it, and the next one cuts it again. Holding it runs [copy]. */
@Composable
fun Cut(text: AnnotatedString, style: TextStyle, colours: Colours, copy: (() -> Unit)? = null) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    val turn = { if (cut || whole) whole = !whole }
    Layout(
        {
            BasicText(
                text,
                style = style,
                onTextLayout = { cut = it.hasVisualOverflow },
                overflow = TextOverflow.Ellipsis,
                maxLines = if (whole) Int.MAX_VALUE else LINES,
            )
            BasicText(stringResource(if (whole) R.string.less else R.string.more), Modifier.padding(top = 8.dp), buttonType.copy(colours.text))
        },
        if (copy != null) Modifier.combinedClickable(onLongClickLabel = stringResource(R.string.copy), onLongClick = copy, onClick = turn)
        else if (cut || whole) Modifier.clickable(onClick = turn) else Modifier,
    ) { (words, more), constraints ->
        val shown = words.measure(constraints)
        // Only now it is known whether the text is cut. Found out a frame later, the list would jump.
        val button = if (cut || whole) more.measure(constraints) else null
        layout(constraints.maxWidth, shown.height + (button?.height ?: 0)) {
            shown.place(0, 0)
            button?.place(0, shown.height)
        }
    }
}

/** Several lie next to each other until a tap makes them large. */
@Composable
private fun Images(images: List<String>, colours: Colours) {
    var large by rememberSaveable { mutableStateOf(images.size == 1) }
    val columns = when {
        large -> 1
        images.size == 2 || images.size == 4 -> 2
        else -> 3
    }
    Column(
        if (images.size == 1) Modifier else Modifier.clickable(onClickLabel = stringResource(if (large) R.string.smaller else R.string.larger)) { large = !large },
        Arrangement.spacedBy(4.dp),
    ) {
        for (row in images.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (image in row) RoundedImage(image, 8.dp, { colours.chosen }, Modifier.weight(1f).aspectRatio(1f))
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A quiz tells what is right after 1 answer. A tap on the own choice takes it back. */
@Composable
private fun Choices(post: Post, chosen: Int?, colours: Colours, open: (SearchResult) -> Unit, choose: (Int?) -> Unit) {
    val solved = chosen != null && post.choices.any { it.right }
    val haptics = LocalHapticFeedback.current
    Column(Modifier.ground(RoundedCornerShape(12.dp)) { colours.inset }.padding(horizontal = 12.dp)) {
        post.choices.forEachIndexed { index, choice ->
            val own = index == chosen
            val strong = if (solved) choice.right else own
            if (index > 0) Spacer(Modifier.fillMaxWidth().height(1.dp).ground { colours.chosen })
            Row(
                Modifier.selectable(own, enabled = !solved || own, role = Role.RadioButton) {
                    haptics.performHapticFeedback(if (own) HapticFeedbackType.ContextClick else HapticFeedbackType.Confirm)
                    choose(index.takeIf { !own })
                }.fillMaxWidth().heightIn(48.dp).padding(vertical = 8.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                val words = if (strong || own || chosen == null) colours.text else colours.secondary
                Box(Modifier.size(28.dp).ground(RoundedCornerShape(8.dp)) { if (strong) colours.text else colours.chosen }, Alignment.Center) {
                    BasicText("${index + 1}", style = buttonType, color = { if (strong) colours.background else words })
                }
                BasicText(choice.text, Modifier.weight(1f), textType.copy(words))
                // Always there, so an answer moves nothing.
                Box(Modifier.size(24.dp), Alignment.Center) {
                    if (strong) Icon(R.drawable.ic_check, if (solved) stringResource(R.string.right) else null, colours.text)
                    else if (own) Icon(R.drawable.ic_close, stringResource(R.string.wrong), colours.text)
                }
            }
        }
    }
    var why by rememberSaveable { mutableStateOf(false) }
    val explained = solved && post.explanation.isNotEmpty()
    Row(
        (if (explained) Modifier.clickable { why = !why } else Modifier).fillMaxWidth().height(24.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Icon(R.drawable.ic_people, null, colours.secondary)
        BasicText(post.votes.orEmpty(), Modifier.weight(1f), metaType.copy(colours.secondary), maxLines = 1)
        if (explained) BasicText(stringResource(if (why) R.string.less else R.string.why), style = buttonType.copy(colours.text))
    }
    if (explained && why) Words(post.explanation, colours, open)
}
