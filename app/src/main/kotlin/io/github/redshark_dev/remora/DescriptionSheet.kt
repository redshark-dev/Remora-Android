package io.github.redshark_dev.remora

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.icu.text.CompactDecimalFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.About
import io.github.redshark_dev.remora.youtube.Passage
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.mayLeadToChannel
import java.util.Locale
import kotlinx.coroutines.launch

private val noteStyle = textType.copy(dark.secondary)
private val descriptionStyle = noteStyle.copy(
    dark.text.copy(alpha = 0.85f),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
)

@Composable
fun DescriptionSheet(playback: Playback, video: Video, sheet: Sheet, openChannel: (id: String, name: String) -> Unit, bottom: Dp, modifier: Modifier) =
    SheetFrame(sheet, stringResource(R.string.description), bottom, modifier, { Actions(playback) }) { end ->
        BasicText(video.title, Modifier.padding(16.dp, 12.dp), titleStyle)
        val about = playback.about
        val request = playback.asking
        val light = light(request)
        val link = links(playback, onSheet, openChannel)
        val lines = remember(about) { about?.let { lines(it, link) }.orEmpty() }
        val logos = remember(about) { about?.description.orEmpty().mapNotNull { it.logo }.distinct().associateWith(::logo) }
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, end)) {
            item { Numbers(playback, light) }
            // Below the lines that come over it.
            if (about == null || !light.over) item {
                Box(
                    Modifier.fillMaxWidth().layout { measurable, constraints ->
                        val placed = measurable.measure(constraints)
                        layout(placed.width, if (about == null) placed.height else 0) { placed.place(0, 0) }
                    },
                    Alignment.Center,
                ) {
                    Words(light, textType, onSheet, Modifier)
                    val error = playback.aboutError
                    if (about == null && error != null) {
                        ShowAtTop(error)
                        Retry(bodyType.copy(dark.text), playback::loadAbout)
                    } else if (about == null) Late(light, dark, playback::loadAbout)
                }
            }
            itemsIndexed(lines) { row, it -> Entering(light, row, {}) { Line(it, logos) } }
            if (request == null) item {
                Entering(light, lines.size, {}) {
                    ChannelCard(video, about) { openChannel(video.channel, video.author) }
                }
            }
        }
    }

@Composable
private fun ChannelCard(video: Video, about: About?, open: () -> Unit) = Row(
    Modifier.padding(top = 16.dp).clickable(role = Role.Button, onClick = open).fillMaxWidth().background(raised, RoundedCornerShape(12.dp)).padding(12.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    RoundedImage(about?.avatar, 20.dp, { hairline }, Modifier.size(40.dp))
    Column(Modifier.weight(1f)) {
        BasicText(video.author, style = buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
        about?.subscribers?.let { BasicText(it, style = noteStyle) }
    }
    Icon(R.drawable.ic_forward, null, dark.secondary)
}

fun compact(count: Long): String = CompactDecimalFormat.getInstance(Locale.ENGLISH, CompactDecimalFormat.CompactStyle.SHORT).format(count)

@Composable
private fun Numbers(playback: Playback, light: Light) = Row(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
    val about = playback.about
    val waits = playback.asking != null
    Number(about?.likes, waits, R.string.likes, light)
    Number(playback.dislikes?.ifEmpty { null }, playback.dislikes == null, R.string.dislikes, light)
    Number(about?.views?.substringBefore(' '), waits, if (playback.live) R.string.watching else R.string.views, light)
    Number(about?.age, waits, if (playback.live) R.string.live else R.string.age, light)
}

@Composable
private fun RowScope.Number(number: String?, waits: Boolean, unit: Int, light: Light) =
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Part(!waits, waits, { Bar(light, buttonType, onSheet, Modifier.width(36.dp)) }, Alignment.TopCenter) {
            BasicText(number ?: "–", Modifier.wrapContentWidth(unbounded = true), buttonStyle, maxLines = 1)
        }
        BasicText(stringResource(unit), style = metaType.copy(dark.secondary), maxLines = 1)
    }

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    val self = arrayOf(ComponentName(this, MainActivity::class.java))
    startActivity(Intent.createChooser(send, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, self))
}

@Composable
fun Share(playback: Playback, modifier: Modifier) {
    val shared = LocalShared.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    val label = stringResource(R.string.share)
    Box(
        Modifier.clickable(role = Role.Button) {
            scope.launch { hop.hop() }
            playback.id?.let { shared.value = Shared((playback.short?.title ?: playback.video?.title).orEmpty(), linkOf(it), playback.current?.kept(), playing = playback.video?.stream == null) }
        }.semantics { contentDescription = label }.then(modifier),
        Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_share),
            null,
            Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0.17f, 0.8f)
                translationX = 2.dp.toPx() * hop.value
                scaleX = 1 + 0.2f * hop.value
                rotationZ = -8 * hop.value
            },
        )
    }
}

@Composable
private fun Actions(playback: Playback) = Row {
    Share(playback, Modifier.weight(1f).fillMaxHeight())
    Action(R.string.save, Modifier.saves(playback)) { SaveIcon(playback) }
    val lists = playback.listed?.lists
    val downloads = LocalDownloads.current
    Action(R.string.download, Modifier.semantics { selected = DOWNLOADS in lists.orEmpty() }.clickable(lists != null, role = Role.Button) {
        playback.listed?.let { downloads.change(it.videos()) }
    }) { DownloadIcon(playback.id, DOWNLOADS in lists.orEmpty()) }
}

@Composable
private fun RowScope.Action(name: Int, modifier: Modifier, icon: @Composable () -> Unit) {
    val label = stringResource(name)
    Box(modifier.semantics { contentDescription = label }.weight(1f).fillMaxHeight(), Alignment.Center) { icon() }
}

private const val CHIP = "chip"
private const val SPACE = '\u00A0'

private fun logo(url: String) = InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
    AsyncImage(url, null, Modifier.fillMaxSize())
}

@Composable
private fun Line(text: AnnotatedString, logos: Map<String, InlineTextContent>) {
    val chips = remember(text) { text.getStringAnnotations(CHIP, 0, text.length) }
    if (chips.isEmpty()) return BasicText(text, style = descriptionStyle)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ground = Modifier.drawBehind {
        val shown = layout ?: return@drawBehind
        val gap = 1.dp.toPx()
        for (chip in chips) for (line in shown.getLineForOffset(chip.start)..shown.getLineForOffset(chip.end - 1)) {
            val first = shown.getBoundingBox(maxOf(chip.start, shown.getLineStart(line)))
            val last = shown.getBoundingBox(minOf(chip.end, shown.getLineEnd(line, visibleEnd = true)) - 1)
            val left = minOf(first.left, last.left)
            val top = shown.getLineTop(line) + gap
            drawRoundRect(raised, Offset(left, top), Size(maxOf(first.right, last.right) - left, shown.getLineBottom(line) - gap - top), CornerRadius(8.dp.toPx()))
        }
    }
    BasicText(text, ground, descriptionStyle, onTextLayout = { layout = it }, inlineContent = logos)
}

/** Where a passage leads when it is tapped. */
@Composable
fun links(playback: Playback, colours: Colours, openChannel: (id: String, name: String) -> Unit): (Passage) -> LinkAnnotation? {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    val searchFor = LocalSearchFor.current
    val styles = TextLinkStyles(SpanStyle(colours.text, fontWeight = FontWeight.SemiBold))
    return { passage ->
        val name = passage.text.substringAfterLast('/').trim().removePrefix("@")
        val open = { address: String ->
            scope.launch { playback.channelAt(address)?.let { openChannel(it, name) } ?: browser.openUri(address) }
            Unit
        }
        passage.url?.let { address -> LinkAnnotation.Url(address, styles, if (mayLeadToChannel(address)) { _ -> open(address) } else null) }
            ?: passage.video?.let { LinkAnnotation.Clickable(it, styles) { _ -> playback.open(linked(it)) } }
            ?: passage.channel?.let { LinkAnnotation.Clickable(it, styles) { _ -> openChannel(it, name) } }
            ?: passage.search?.let { LinkAnnotation.Clickable(it, styles) { _ -> searchFor(it) } }
            ?: passage.second?.takeIf { it < (playback.video?.seconds ?: 0) }?.let { LinkAnnotation.Clickable(passage.text, styles) { _ -> playback.player.seekTo(it * 1_000L) } }
    }
}

/** 1 text per line, so a long description only builds what is on the screen. */
private fun lines(about: About, link: (Passage) -> LinkAnnotation?): List<AnnotatedString> {
    val text = buildAnnotatedString {
        for (passage in about.description) {
            val target = link(passage)
            if (target == null) append(passage.text)
            else withLink(target) {
                val logo = passage.logo ?: return@withLink append(passage.text)
                withAnnotation(CHIP, "") {
                    append(SPACE)
                    appendInlineContent(logo, passage.url?.toUri()?.host ?: "youtube.com")
                    append("$SPACE${passage.text}$SPACE")
                }
            }
        }
    }
    if (text.isEmpty()) return emptyList()
    var start = 0
    return text.text.split('\n').map { line -> text.subSequence(start, start + line.length).also { start += line.length + 1 } }
}
