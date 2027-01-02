package io.github.redshark_dev.remora

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Its link can start where the player is if it is [playing]. Only a [video] teaches the start page something. */
class Shared(val title: String, val link: String, val video: Kept? = null, val playing: Boolean = false)

/** What the sheet "Share" is open for. */
val LocalShared = staticCompositionLocalOf<MutableState<Shared?>> { error("Nothing to share") }

fun linkOf(video: String) = "https://youtu.be/$video"

/** Of a single playlist from YouTube, for an own list has no link. */
@Composable
fun List<VideoList>.sharing(): List<SwipeAction> {
    val shared = LocalShared.current
    val list = singleOrNull() as? KeptPlaylist ?: return emptyList()
    return listOf(SwipeAction(R.string.share, { R.drawable.ic_share }) { shared.value = Shared(list.title, "https://www.youtube.com/playlist?list=${list.id}") })
}

@Composable
fun BoxScope.ShareSheet(shared: Shared, colours: Colours, bottom: Dp, scrim: Boolean, modifier: Modifier, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = remember(shared) { Sheet(scope) }
    LaunchedEffect(sheet) {
        sheet.show()
        snapshotFlow { sheet.visible }.first { !it }
        done()
    }
    BackHandler(sheet.open, sheet::close)
    val context = LocalContext.current
    val home = LocalHome.current
    fun done() {
        shared.video?.let(home::shared)
        sheet.close()
    }
    val player = LocalPlayback.current.player
    var timed by remember(shared) { mutableStateOf(false) }
    var second by remember(shared) { mutableLongStateOf(player.currentPosition / 1_000) }
    LaunchedEffect(shared, timed) {
        while (shared.playing && !timed) {
            second = player.currentPosition / 1_000
            delay(250)
        }
    }
    val link = if (timed) "${shared.link}?t=$second" else shared.link
    if (scrim) Scrim(sheet)
    SheetFrame(sheet, stringResource(R.string.share), modifier, colours, {
        Bar(colours, R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(bottom = bottom)) {
            Row {
                Box(Modifier.weight(1f)) {
                    PillButton(R.drawable.ic_copy, R.string.copy, colours) {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, link))
                        done()
                    }
                }
                Box(Modifier.weight(1f)) {
                    PillButton(R.drawable.ic_share, R.string.share, colours) {
                        context.shareText(link)
                        done()
                    }
                }
            }
        }
    }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, bottom + underBar()),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterHorizontally,
        ) {
            BasicText(stringResource(R.string.share), Modifier.fillMaxWidth().padding(top = 12.dp), titleType.copy(colours.text))
            GreyCard(colours) {
                Column(Modifier.padding(16.dp, 12.dp)) {
                    BasicText(shared.title, style = buttonType.copy(colours.text), overflow = TextOverflow.Ellipsis, maxLines = 2)
                    BasicText(link.removePrefix("https://"), style = bodyType.copy(colours.secondary))
                }
            }
            if (shared.playing) GreyCard(colours) {
                Line(stringResource(R.string.from_time, clock(second * 1_000)), colours, Modifier.toggleable(timed, role = Role.Switch) { timed = it }) { Knob(timed, colours) }
            }
            QrCode(link)
        }
    }
}

/** Always dark on white, for not every camera reads it the other way round. */
@Composable
private fun QrCode(link: String) {
    val rows = remember(link) { qrCode(link) }
    val label = stringResource(R.string.qr_code)
    Spacer(
        Modifier.size(200.dp).semantics { contentDescription = label }.drawBehind {
            drawRoundRect(Color.White, cornerRadius = CornerRadius(12.dp.toPx()))
            // Between modules that end within a pixel, thin lines would show.
            val module = (size.width / (QR_SIDE + 8)).toInt().toFloat()
            val start = ((size.width - QR_SIDE * module) / 2).toInt()
            rows.forEachIndexed { y, row ->
                row.forEachIndexed { x, dark -> if (dark) drawRect(Color.Black, Offset(start + x * module, start + y * module), Size(module, module)) }
            }
        },
    )
}
