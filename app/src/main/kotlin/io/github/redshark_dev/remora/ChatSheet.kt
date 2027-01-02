package io.github.redshark_dev.remora

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.ChatMessage
import io.github.redshark_dev.remora.youtube.Passage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop

@Composable
fun ChatList(
    playback: Playback,
    chat: OpenChat,
    look: Look,
    end: Dp,
    link: (Passage) -> LinkAnnotation?,
    openChannel: (id: String, name: String) -> Unit,
) {
    val colours = look.colours
    val list = chat.list
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(chat, (chat as? LiveChat)?.attempt) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            when (chat) {
                is LiveChat -> chat.follow { playback.live }
                is ChatReplay -> while (true) {
                    chat.follow(playback.player.currentPosition)
                    delay(250)
                }
            }
        }
    }
    var pushing by remember { mutableStateOf(false) }
    LaunchedEffect(chat) {
        // The first value is no scroll: what came while the list did not show must not count as one.
        snapshotFlow { list.isScrollInProgress && !pushing }.drop(1).collect { chat.following = !it && !list.canScrollBackward }
    }
    LaunchedEffect(chat) {
        // The list stays at what it shows, so a new message first lies below the edge.
        // Each push ends before the next one starts: in a busy chat they would else never arrive.
        snapshotFlow { if (chat.following) chat.failed ?: chat.rows.firstOrNull()?.id else null }.collect {
            if (it == null) return@collect
            pushing = true
            try {
                list.animateScrollToItem(0)
            } catch (_: CancellationException) {
                // A finger took the list, which must not end the pushes for good.
                ensureActive()
            } finally {
                pushing = false
            }
        }
    }
    if (chat is ChatReplay && !chat.following) LoadAhead(chat.earlier, list) { chat.rows.size }
    val request = chat.request
    val light = light(request)
    val failed = chat.failed
    val whole = Modifier.fillMaxSize().padding(bottom = end)
    if (request == null && chat.rows.isEmpty()) {
        if (failed != null) Box(whole, Alignment.Center) { Failure(failed, colours) } else Empty(chat.icon, R.string.no_messages, colours, whole)
    } else Box(Modifier.shade(colours, 24.dp)) {
        Rows(list, end, Dp.Infinity, 0.dp, 8.dp, 8.dp, reverse = true) {
            if (failed != null) wide("rest") { Box(Modifier.fillMaxWidth(), Alignment.Center) { Failure(failed, colours) } }
            entries(light, request != null, list, chat.rows, { it.id }, "message", { _, row -> MessageShape(light, row, look) }) { Message(it, look, link, openChannel) }
            if (chat is ChatReplay) wide("earlier") { Rest(chat.earlier, light, Missing.Chat, colours, Modifier.fillMaxWidth(), false) }
        }
    }
}

@Composable
private fun Message(message: ChatMessage, look: Look, link: (Passage) -> LinkAnnotation?, openChannel: (id: String, name: String) -> Unit) {
    val colours = look.colours
    val context = LocalContext.current
    val visit = message.channel?.let { id -> { openChannel(id, message.author) } }
    val text = remember(message) {
        buildAnnotatedString {
            val style = if (message.creator) SpanStyle(colours.text, fontWeight = FontWeight.SemiBold) else SpanStyle(colours.secondary)
            if (visit == null) withStyle(style) { append(message.author) }
            else withLink(LinkAnnotation.Clickable("channel", TextLinkStyles(style)) { visit() }) { append(message.author) }
            message.occasion?.let {
                append(GAP)
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(it) }
            }
            if (message.text.isNotEmpty()) append(GAP)
            for (passage in message.text) {
                val emoji = passage.logo
                if (emoji != null) appendInlineContent(emoji, passage.text.ifEmpty { "?" })
                else link(passage)?.let { withLink(it) { append(passage.text) } } ?: append(passage.text)
            }
        }
    }
    val emoji = remember(message) { message.text.mapNotNull { it.logo }.associateWith(::emoji) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(look.gap)) {
        RoundedImage(
            message.picture,
            look.picture / 2,
            { colours.chosen },
            Modifier.clearAndSetSemantics {}.then(if (visit != null) Modifier.clickable(onClick = visit) else Modifier).size(look.picture),
        )
        BasicText(
            text,
            Modifier
                .weight(1f)
                .combinedClickable(null, null, onLongClickLabel = stringResource(R.string.copy), onLongClick = {
                    val words = listOfNotNull(message.occasion, message.text.joinToString("") { it.text }.ifEmpty { null }).joinToString(" ")
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, words))
                }) {}
                .padding(top = if (look.beside) 0.dp else 4.dp),
            look.words,
            inlineContent = emoji,
        )
    }
}

/** Between a name and what it says. */
private const val GAP = "\u2002"

private fun emoji(url: String) = InlineTextContent(Placeholder(1.4.em, 1.4.em, PlaceholderVerticalAlign.TextCenter)) {
    AsyncImage(url, it, Modifier.fillMaxSize())
}

@Composable
private fun MessageShape(light: Light, row: Int, look: Look) = Row(horizontalArrangement = Arrangement.spacedBy(look.gap), verticalAlignment = Alignment.CenterVertically) {
    Spacer(Modifier.size(look.picture).shape(light, look.colours, look.picture / 2, row))
    Bar(light, look.words, look.colours, Modifier.fillMaxWidth(0.8f), row)
}

/** Switches between the comments and the chat. */
@Composable
fun ChatSwitch(chat: OpenChat, colours: Colours) {
    val way = animateFloatAsState(if (chat.chosen) 1f else 0f, spring(stiffness = 500f))
    Row(
        Modifier.floats().ground { colours.fill }.padding(4.dp).selectableGroup().drawBehind {
            val half = Size(size.width / 2, size.height)
            drawRoundRect(colours.chosen, Offset(way.value * half.width, 0f), half, CornerRadius(half.height / 2))
        },
    ) {
        for ((icon, name, chosen) in listOf(Triple(R.drawable.ic_comments, R.string.comments, false), Triple(chat.icon, chat.name, true))) Box(
            Modifier.selectable(chosen == chat.chosen, role = Role.Tab) { chat.chosen = chosen }.size(BAR, BAR - 8.dp),
            Alignment.Center,
        ) { Icon(icon, stringResource(name), colours.text) }
    }
}

/** In a replay that is the time of the video. */
@Composable
fun RowScope.ToNewest(chat: OpenChat, playback: Playback) {
    val time by remember(chat) { derivedStateOf { if (chat is ChatReplay) clock(playback.running(chat.now)) else null } }
    Return(chat.chosen && !chat.following, if (chat is ChatReplay) stringResource(R.string.to_time) else null, { chat.following = true }, Modifier.align(Alignment.CenterVertically)) {
        BasicText(time ?: stringResource(R.string.newest), style = returnStyle, maxLines = 1)
    }
}

val returnStyle = buttonType.copy(dark.background, fontFeatureSettings = DIGITS)

/** Shows while a list does not follow, and leads back to where it would be. */
@Composable
fun Return(shown: Boolean, hint: String?, press: () -> Unit, modifier: Modifier, content: @Composable RowScope.() -> Unit) = AnimatedVisibility(
    shown,
    modifier,
    enter = fadeIn(spring(stiffness = 700f)) + scaleIn(spring(stiffness = 700f), 0.8f),
    exit = fadeOut(spring(stiffness = 700f)) + scaleOut(spring(stiffness = 700f), 0.8f),
) {
    Row(
        Modifier.clickable(onClickLabel = hint, role = Role.Button, onClick = press).height(48.dp).pill { dark.text }.padding(horizontal = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
        content,
    )
}
