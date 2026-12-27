package io.github.redshark_dev.remora

import android.graphics.Matrix
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter.State
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.SearchResult

/** Between large videos and between small ones. */
val LARGE_GAP = 16.dp
val SMALL_GAP = 14.dp

@Composable
fun LargeVideo(video: SearchResult, selection: Selection<Kept>, colours: Colours, open: (SearchResult) -> Unit) = SwipeableVideo(
    video.id,
    selection,
    colours,
    { open(video) },
    video = { video.kept(null) },
) { picture ->
    Column {
        Thumbnail(video, 8.dp, colours, picture)
        BasicText(video.title, Modifier.padding(top = 10.dp), titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
        val facts = listOfNotNull(video.views, video.age)
        if (video.channel != null || facts.isNotEmpty()) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            video.picture?.let { RoundedImage(it, 12.dp, colours, Modifier.padding(end = 8.dp).size(24.dp)) }
            BasicText(video.channel.orEmpty(), Modifier.weight(1f), metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
            Facts(facts, colours, Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
fun SmallVideo(
    video: SearchResult,
    author: String,
    selection: Selection<Kept>,
    colours: Colours,
    actions: List<SwipeAction>? = null,
    gone: Boolean = false,
    open: () -> Unit,
) = SwipeableVideo(video.id, selection, colours, open, left = actions, video = { video.kept(author) }) {
    SmallRow(video, colours, gone, if (gone) Modifier else it)
}

@Composable
@Suppress("ModifierParameter")
fun SmallRow(video: SearchResult, colours: Colours, gone: Boolean, picture: Modifier, handle: @Composable () -> Unit = {}) =
    Row(Modifier.graphicsLayer { alpha = if (gone) FADED else 1f }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Thumbnail(video, 4.dp, colours, picture.width(148.dp))
        Column(Modifier.weight(1f)) {
            BasicText(video.title, style = smallTitleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
            val below = Modifier.padding(top = 3.dp)
            video.channel?.let { BasicText(it, below, metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1) }
            Facts(listOfNotNull(video.views, video.age), colours, if (video.channel == null) below else Modifier)
        }
        handle()
    }

@Composable
fun Facts(facts: List<String>, colours: Colours, modifier: Modifier) {
    if (facts.isNotEmpty()) Row(modifier, Arrangement.spacedBy(12.dp)) {
        for (fact in facts) BasicText(fact, style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
}

@Composable
fun Thumbnail(video: SearchResult, edge: Dp, colours: Colours, modifier: Modifier, shape: Float = 16f / 9) =
    Box(modifier.aspectRatio(shape)) {
        RoundedImage(video.thumbnail, 12.dp, colours, Modifier.fillMaxSize())
        video.length?.let { Badge(it, edge) }
    }

@Composable
private fun RoundedImage(link: String?, corner: Dp, colours: Colours, modifier: Modifier) = AsyncImage(
    link,
    null,
    modifier,
    transform = {
        when (it) {
            is State.Success -> it.copy(Rounded(Cropped(it.result.image.toBitmap().asImageBitmap()), corner))
            is State.Loading -> it.copy(Rounded(SolidColor(colours.fill), corner))
            is State.Error -> it.copy(Rounded(SolidColor(colours.fill), corner))
            State.Empty -> it
        }
    },
    contentScale = ContentScale.Crop,
)

/** Clipping a picture instead costs the GPU more than drawing it. */
private class Rounded(private val brush: Brush, private val corner: Dp) : Painter() {
    override val intrinsicSize = Size.Unspecified
    override fun DrawScope.onDraw() = drawRoundRect(brush, cornerRadius = CornerRadius(corner.toPx()))
}

private class Cropped(private val image: ImageBitmap) : ShaderBrush() {
    override fun createShader(size: Size) = ImageShader(image).apply {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((size.width - image.width * scale) / 2, (size.height - image.height * scale) / 2)
            },
        )
    }
}

@Composable
fun BoxScope.Badge(text: String, edge: Dp) = BasicText(
    text,
    Modifier.align(Alignment.BottomEnd).padding(edge).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
    timeType.copy(Color.White),
)
