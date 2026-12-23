package io.github.redshark_dev.remora

import android.content.ComponentName
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.redshark_dev.remora.youtube.About
import io.github.redshark_dev.remora.youtube.Video
import kotlinx.coroutines.launch

private val noteStyle = TextStyle(dark.secondary, 14.sp, lineHeight = 20.sp)
private val descriptionStyle = noteStyle.copy(
    dark.text.copy(alpha = 0.85f),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
)
private val linkStyles = TextLinkStyles(SpanStyle(dark.text, fontWeight = FontWeight.SemiBold))

@Composable
fun DescriptionSheet(playback: Playback, video: Video, sheet: Sheet, bottom: Dp, modifier: Modifier) =
    SheetFrame(sheet, stringResource(R.string.description), video.title, modifier) {
        val about = playback.about
        val lines = remember(about) { about?.let { lines(playback, video, it) }.orEmpty() }
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 16.dp + bottom)) {
            item {
                Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Numbers(about, playback.dislikes, Modifier.weight(1f))
                    // The touch areas reach over the edge, so the shapes end at it.
                    Row(Modifier.offset(x = 6.dp)) {
                        Share(playback)
                        Save(playback)
                    }
                }
            }
            if (about == null && playback.aboutFailed) item {
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    Retry(stringResource(R.string.loading_failed), TextStyle(dark.text, 16.sp, lineHeight = 22.sp), playback::loadAbout)
                }
            }
            items(lines) { BasicText(it, style = descriptionStyle) }
            item {
                Row(
                    Modifier.padding(top = 16.dp).fillMaxWidth().background(raised, RoundedCornerShape(12.dp)).padding(12.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    AsyncImage(about?.avatar, null, Modifier.size(40.dp).clip(CircleShape).background(hairline))
                    Column {
                        BasicText(video.author, style = buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 1)
                        about?.subscribers?.let { BasicText(it, style = noteStyle) }
                    }
                }
            }
        }
    }

@Composable
private fun Numbers(about: About?, dislikes: String?, modifier: Modifier) = FlowRow(modifier, Arrangement.spacedBy(16.dp), Arrangement.spacedBy(8.dp)) {
    val likes = stringResource(R.string.likes)
    val disliked = stringResource(R.string.dislikes)
    val numbers = listOfNotNull(
        about?.likes?.let { it to likes },
        dislikes?.let { it to disliked },
        about?.views?.let { it.substringBefore(' ') to it.substringAfter(' ') },
        about?.age?.let { it.substringBeforeLast(' ') to it.substringAfterLast(' ') },
    )
    for ((number, unit) in numbers) Column(Modifier.semantics(mergeDescendants = true) {}) {
        BasicText(number, style = buttonStyle)
        BasicText(unit, style = noteStyle)
    }
}

@Composable
private fun Share(playback: Playback) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    RoundButton(R.string.share, Modifier.clickable(role = Role.Button) {
        scope.launch { hop.hop() }
        val link = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${playback.id}")
        val self = arrayOf(ComponentName(context, MainActivity::class.java))
        context.startActivity(Intent.createChooser(link, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, self))
    }) {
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

/** 1 text per line, so a long description only builds what is on the screen. */
private fun lines(playback: Playback, video: Video, about: About): List<AnnotatedString> {
    val text = buildAnnotatedString {
        for (passage in about.description) {
            val link = passage.url?.let { LinkAnnotation.Url(it, linkStyles) }
                ?: passage.video?.let { LinkAnnotation.Clickable(it, linkStyles) { _ -> playback.open(it) } }
                ?: passage.second?.takeIf { it < video.seconds }?.let { LinkAnnotation.Clickable(passage.text, linkStyles) { _ -> playback.player.seekTo(it * 1_000L) } }
            if (link == null) append(passage.text) else withLink(link) { append(passage.text) }
        }
    }
    if (text.isEmpty()) return emptyList()
    var start = 0
    return text.text.split('\n').map { line -> text.subSequence(start, start + line.length).also { start += line.length + 1 } }
}
