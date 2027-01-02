package io.github.redshark_dev.remora

import android.graphics.Matrix
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter.State
import coil3.decode.DataSource
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.SearchResult
import io.github.redshark_dev.remora.youtube.UPCOMING

/** Between large videos and between small ones. */
val LARGE_GAP = 16.dp
val SMALL_GAP = 14.dp

private val small @Composable get() = LocalSettings.current[videosInLists] == VideoSize.Small

/** A list of [FeedVideo]s. Another size keeps the first video, whose [LazyGridState.firstVisibleItemScrollOffset] would reach over several small ones. */
@Composable
fun FeedVideos(list: LazyGridState, colours: Colours, edges: PaddingValues, head: Dp = 8.dp, content: LazyGridScope.() -> Unit) {
    val between = if (small) SMALL_GAP else LARGE_GAP
    val gap = with(LocalDensity.current) { between.roundToPx() }
    DisposableEffect(list, gap) {
        val before = list.layoutInfo
        val first = before.visibleItemsInfo.find { it.index == list.firstVisibleItemIndex }
        if (before.mainAxisItemSpacing != gap && first?.contentType == "video") list.requestScrollToItem(first.index)
        onDispose {}
    }
    Videos(list, colours, edges, head, between = between, content = content)
}

/** As large as the settings say. */
@Composable
fun FeedVideo(video: SearchResult, selection: Selection<Kept>, colours: Colours, open: (SearchResult) -> Unit) = SwipeableVideo(
    video.id,
    selection,
    colours,
    { open(video) },
    video = { video.kept(null) },
) { picture ->
    if (small) SmallRow(video.copy(thumbnail = smallThumbnail(video.id)), colours, false, picture)
    else Large(
        { Thumbnail(video, 8.dp, colours, picture) },
        { BasicText(video.title, it, titleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1) },
    ) {
        video.picture?.let { RoundedImage(it, 12.dp, { colours.fill }, Modifier.channelPicture()) }
        BasicText(video.channel.orEmpty(), Modifier.weight(1f), metaType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 1)
        Facts(listOfNotNull(video.views, video.age), colours, Modifier.padding(start = 12.dp))
    }
}

@Composable
fun FeedShape(light: Light, index: Int, row: Int, colours: Colours) = if (small) SmallShape(light, index, row, colours, channel = true) else Large(
    { Spacer(Modifier.fillMaxWidth().aspectRatio(PICTURE).shape(light, colours, 12.dp)) },
    { Bar(light, titleType, colours, it.fillMaxWidth(widths[index % widths.size]), row) },
) {
    Spacer(Modifier.channelPicture().shape(light, colours, 12.dp, row))
    Box(Modifier.weight(1f)) { Bar(light, metaType, colours, Modifier.width(if (index % 2 == 0) 88.dp else 120.dp), row) }
    Bar(light, metaType, colours, Modifier.width(92.dp), row)
}

private const val PICTURE = 16f / 9
private val SMALL = 148.dp
private val widths = listOf(0.92f, 0.7f, 0.84f, 0.6f)

private fun Modifier.channelPicture() = padding(end = 8.dp).size(24.dp)

@Composable
private inline fun Large(picture: @Composable () -> Unit, title: @Composable (Modifier) -> Unit, below: @Composable RowScope.() -> Unit) = Column {
    picture()
    title(Modifier.padding(top = 10.dp))
    Row(Modifier.padding(top = 6.dp).heightIn(24.dp), verticalAlignment = Alignment.CenterVertically) { below() }
}

/** Of a title that holds the place of 2 lines. */
@Composable
fun TitleShape(light: Light, style: TextStyle, index: Int, row: Int, colours: Colours) = Column {
    Bar(light, style, colours, Modifier.fillMaxWidth(widths[index % widths.size]), row)
    Bar(light, style, colours, Modifier.fillMaxWidth(0.5f), row)
}

@Composable
fun SmallVideo(
    video: SearchResult,
    author: String,
    selection: Selection<Kept>,
    colours: Colours,
    swipes: Swipes? = null,
    gone: Boolean = false,
    over: @Composable () -> Unit = {},
    open: () -> Unit,
) = SwipeableVideo(video.id, selection, colours, open, swipes, video = { video.kept(author) }) {
    SmallRow(video, colours, gone, if (gone) Modifier else it, over = over)
}

/** The picture loses [cut] of its width and keeps its height, so that what stands before it moves nothing. */
@Composable
@Suppress("ModifierParameter")
fun SmallRow(video: SearchResult, colours: Colours, gone: Boolean, picture: Modifier, cut: Dp = 0.dp, share: () -> Float = LocalWatched.current.shareOf(video.id), over: @Composable () -> Unit = {}, handle: @Composable () -> Unit = {}) =
    Small(
        Modifier.graphicsLayer { alpha = if (gone) FADED else 1f },
        { Thumbnail(video, 4.dp, colours, picture.width(SMALL - cut), PICTURE * ((SMALL - cut) / SMALL), share, over) },
        { BasicText(video.title, style = smallTitleType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2) },
        { below ->
            video.channel?.let { BasicText(it, below, metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1) }
            Facts(listOfNotNull(video.views, video.age), colours, if (video.channel == null) below else Modifier)
        },
        handle,
    )

@Composable
fun SmallShape(light: Light, index: Int, row: Int, colours: Colours, channel: Boolean = false) = Small(
    Modifier,
    { Spacer(Modifier.width(SMALL).aspectRatio(PICTURE).shape(light, colours, 12.dp)) },
    { Bar(light, smallTitleType, colours, Modifier.fillMaxWidth(widths[index % widths.size]), row) },
    { below ->
        if (channel) Bar(light, metaType, colours, below.width(88.dp), row)
        Bar(light, metaType, colours, (if (channel) Modifier else below).width(112.dp), row)
    },
)

@Composable
private inline fun Small(modifier: Modifier, picture: @Composable () -> Unit, title: @Composable () -> Unit, below: @Composable (Modifier) -> Unit, handle: @Composable () -> Unit = {}) =
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        picture()
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            title()
            below(Modifier.padding(top = 3.dp))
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
fun Thumbnail(video: SearchResult, edge: Dp, colours: Colours, modifier: Modifier, shape: Float = PICTURE, share: () -> Float = LocalWatched.current.shareOf(video.id), over: @Composable () -> Unit = {}) =
    Box(modifier.aspectRatio(shape).reached(share)) {
        RoundedImage(video.thumbnail, 12.dp, { colours.fill }, Modifier.fillMaxSize())
        video.length?.let { Badge(if (it == UPCOMING) announced(video.start)?.short ?: it else it, edge) }
        over()
    }

/** Comes in by itself once it is loaded, but stands at once if it was stored. Another [link] takes over once it is there. */
@Composable
fun RoundedImage(link: String?, corner: Dp, fill: () -> Color, modifier: Modifier) {
    var coming by remember(link) { mutableStateOf<Animatable<Float, AnimationVector1D>?>(null) }
    var shown by remember { mutableStateOf<Brush?>(null) }
    coming?.let { LaunchedEffect(it) { it.animateTo(1f, comes) } }
    AsyncImage(
        link,
        null,
        modifier,
        transform = {
            when (it) {
                is State.Success -> {
                    if (it.result.dataSource == DataSource.NETWORK) coming = Animatable(0f)
                    val before = shown
                    val picture = Cropped(it.result.image.toBitmap().asImageBitmap())
                    shown = picture
                    it.copy(Rounded(fill, corner, picture, coming, before))
                }
                is State.Loading -> it.copy(Rounded(fill, corner, shown))
                is State.Error -> it.copy(Rounded(fill, corner, shown))
                State.Empty -> it
            }
        },
        contentScale = ContentScale.Crop,
    )
}

/** Clipping a picture instead costs the GPU more than drawing it. */
private class Rounded(private val fill: () -> Color, private val corner: Dp, private val picture: Brush? = null, private val coming: Animatable<Float, AnimationVector1D>? = null, private val before: Brush? = null) : Painter() {
    override val intrinsicSize = Size.Unspecified

    override fun DrawScope.onDraw() {
        val radius = CornerRadius(corner.toPx())
        val came = if (picture == null) 0f else coming?.value ?: 1f
        if (came < 1) if (before == null) drawRoundRect(fill(), cornerRadius = radius) else drawRoundRect(before, cornerRadius = radius)
        if (picture != null) drawRoundRect(picture, cornerRadius = radius, alpha = came)
    }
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
