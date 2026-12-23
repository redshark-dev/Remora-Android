package io.github.redshark_dev.remora

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntSize
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Size as CoilSize
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.Storyboard
import kotlinx.coroutines.delay

private val numberStyle = TextStyle(dark.secondary, 14.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")

@Composable
fun ChapterSheet(playback: Playback, sheet: Sheet, bottom: Dp, modifier: Modifier) {
    val name = stringResource(R.string.chapters)
    val player = playback.player
    val chapters = playback.chapters
    fun now() = chapters.at(player.currentPosition)
    val current by produceState(now(), chapters) {
        while (true) {
            value = now()
            delay(250)
        }
    }
    SheetFrame(sheet, name, name, modifier) {
        LazyColumn(
            state = rememberLazyListState((current - 1).coerceAtLeast(0)),
            contentPadding = PaddingValues(8.dp, 0.dp, 8.dp, 8.dp + bottom),
        ) {
            itemsIndexed(chapters) { index, chapter ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(index == current, role = Role.Button) { player.seekTo(chapter.second * 1000L) }
                        .background(if (index == current) raised else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(8.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    playback.video?.let { video -> video.storyboard?.let { Still(it, chapter.second * 1000L, video.seconds * 1000, if (sheet.beside) 80.dp else 96.dp) } }
                    BasicText(chapter.title, Modifier.weight(1f), buttonStyle, overflow = TextOverflow.Ellipsis, maxLines = 2)
                    BasicText(clock(chapter.second * 1000L), Modifier.padding(end = 8.dp), numberStyle)
                }
            }
        }
    }
}

@Composable
private fun Still(storyboard: Storyboard, position: Long, duration: Long, width: Dp) {
    val context = LocalContext.current
    val tile = storyboard.tile(position, duration)
    val sheet by produceState<ImageBitmap?>(null, storyboard, tile) { value = context.sheet(storyboard, tile.sheet) }
    Spacer(
        Modifier.size(width, width * 9 / 16).clip(RoundedCornerShape(4.dp)).background(Color.Black).drawBehind {
            val scale = minOf(size.width / storyboard.width, size.height / storyboard.height)
            val shown = Size(storyboard.width * scale, storyboard.height * scale)
            sheet?.let { drawTile(it, storyboard, tile, Offset(center.x - shown.width / 2, center.y - shown.height / 2), shown) }
        },
    )
}

suspend fun Context.sheet(storyboard: Storyboard, number: Int): ImageBitmap? {
    val request = ImageRequest.Builder(this).data(storyboard.sheet(number) ?: return null).size(CoilSize.ORIGINAL).build()
    return SingletonImageLoader.get(this).execute(request).image?.toBitmap()?.asImageBitmap()
}

fun DrawScope.drawTile(sheet: ImageBitmap, storyboard: Storyboard, tile: Storyboard.Tile, at: Offset = Offset.Zero, size: Size = this.size) =
    drawImage(sheet, IntOffset(tile.x, tile.y), IntSize(storyboard.width, storyboard.height), at.round(), size.roundToIntSize())
