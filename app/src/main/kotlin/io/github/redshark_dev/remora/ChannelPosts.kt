package io.github.redshark_dev.remora

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.Choice
import io.github.redshark_dev.remora.youtube.Passage
import io.github.redshark_dev.remora.youtube.Post

private const val LINES = 6

@Composable
fun Posts(channel: OpenChannel, colours: Colours, end: Dp, open: (String) -> Unit) {
    LaunchedEffect(channel) { channel.loadPosts() }
    val list = channel.list(Category.Posts)
    val posts = channel.foundPosts
    LoadAhead(channel.posts, list, ahead = 3) { channel.foundPosts.size }
    FeedRows(channel.posts, list, colours, end, Missing.Posts.unless(channel.searched(Category.Posts)), posts.isEmpty()) {
        items(posts, { it.id }, contentType = { "post" }) { Card(it, colours, open) }
    }
}

@Composable
private fun Card(post: Post, colours: Colours, open: (String) -> Unit) = Column(
    Modifier.fillMaxWidth().background(colours.fill, RoundedCornerShape(12.dp)).padding(16.dp, 12.dp),
    Arrangement.spacedBy(8.dp),
) {
    val note = metaType.copy(colours.secondary)
    post.age?.let { BasicText(it, style = note) }
    if (post.text.isNotEmpty()) Words(post.text, colours, open)
    if (post.images.isNotEmpty()) Images(post.images, colours)
    if (post.choices.isNotEmpty()) Choices(post.choices, colours)
    post.votes?.let { BasicText(it, style = note) }
    post.video?.let { CompactVideo(it, colours, open) }
    post.likes?.let { BasicText(it, style = note) }
}

/** A tap on a text that is cut shows all of it, and the next one cuts it again. */
@Composable
private fun Words(passages: List<Passage>, colours: Colours, open: (String) -> Unit) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    val text = remember(passages, colours) {
        val styles = TextLinkStyles(SpanStyle(colours.text, fontWeight = FontWeight.SemiBold))
        buildAnnotatedString {
            for (passage in passages) {
                val address = passage.url ?: passage.channel?.let { "https://www.youtube.com/channel/$it" }
                val link = address?.let { LinkAnnotation.Url(it, styles) }
                    ?: passage.video?.let { LinkAnnotation.Clickable(it, styles) { _ -> open(it) } }
                if (link == null) append(passage.text) else withLink(link) { append(passage.text) }
            }
        }
    }
    BasicText(
        text,
        if (cut || whole) Modifier.clickable(onClickLabel = stringResource(if (whole) R.string.less else R.string.more)) { whole = !whole } else Modifier,
        textType.copy(colours.text),
        onTextLayout = { cut = it.hasVisualOverflow },
        overflow = TextOverflow.Ellipsis,
        maxLines = if (whole) Int.MAX_VALUE else LINES,
    )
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
            for (image in row) AsyncImage(image, null, Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(colours.chosen), contentScale = ContentScale.Crop)
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A tap on a quiz shows which one is right. */
@Composable
private fun Choices(choices: List<Choice>, colours: Colours) {
    var solved by rememberSaveable { mutableStateOf(false) }
    val quiz = choices.any { it.right }
    Column(
        if (quiz) Modifier.clickable(onClickLabel = stringResource(R.string.solve)) { solved = !solved } else Modifier,
        Arrangement.spacedBy(4.dp),
    ) {
        for (choice in choices) Row(
            Modifier.fillMaxWidth().heightIn(40.dp).background(colours.chosen, RoundedCornerShape(8.dp)).padding(12.dp, 8.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            BasicText(choice.text, Modifier.weight(1f), textType.copy(if (solved && !choice.right) colours.secondary else colours.text))
            if (solved && choice.right) Icon(R.drawable.ic_check, stringResource(R.string.right), colours.text)
        }
    }
}
