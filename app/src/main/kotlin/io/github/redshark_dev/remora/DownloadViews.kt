package io.github.redshark_dev.remora

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.redshark_dev.remora.youtube.SearchResult
import kotlinx.coroutines.launch

fun Downloads.loading(videos: () -> List<Kept>) = SwipeAction(R.string.download, {
    if (wanted.collectAsState().value.has(videos())) R.drawable.ic_check else R.drawable.ic_download
}) { change(videos()) }

/** In bytes. */
fun List<Kept>.size(rows: Map<String, Download>) = sumOf { rows[it.video]?.size ?: 0 }

/** With its size, and why it does not go on. */
fun Downloads.shown(video: SearchResult, row: Download, waits: String?): SearchResult {
    val size = bytes(row.size).takeIf { row.size > 0 }
    val reason = row.reason ?: waits.takeIf { row.stage == Stage.Waiting }
    val done = row.stage == Stage.Done
    return video.copy(
        channel = if (reason == null) video.channel else size ?: reason,
        views = if (reason == null) size else reason.takeIf { size != null },
        age = null,
        length = video.length.takeIf { done },
        thumbnail = if (done) Uri.fromFile(copies.file(row.video, Copies.THUMBNAIL)).toString() else video.thumbnail,
    )
}

private fun Downloads.share(row: Download) = if (row.size > 0) (loaded[row.video] ?: 0).toFloat() / row.size else 0f

/** On the picture of a video. A tap pauses it or goes on. */
@Composable
fun Progress(downloads: Downloads, row: Download, enabled: Boolean) = Box(
    Modifier.fillMaxSize().drawBehind { drawRoundRect(Color(0x99000000), cornerRadius = CornerRadius(12.dp.toPx())) },
    Alignment.Center,
) {
    val label = stringResource(
        when (row.stage) {
            Stage.Failed -> R.string.try_again
            Stage.Paused -> R.string.resume
            else -> R.string.pause
        },
    )
    Box(Modifier.clickable(enabled, role = Role.Button) { downloads.toggle(row.video) }.semantics { contentDescription = label }.size(48.dp), Alignment.Center) {
        Spacer(Modifier.size(36.dp).drawBehind { ring(downloads.share(row), dark) })
        when (row.stage) {
            Stage.Failed -> Icon(R.drawable.ic_retry_small, null, dark.text)
            Stage.Paused -> Icon(R.drawable.ic_pause_small, null, dark.text)
            else -> Unit
        }
    }
}

/** An arrow, a ring while the video loads and a check once it is there. */
@Composable
fun DownloadIcon(id: String?, on: Boolean) {
    val downloads = LocalDownloads.current
    val row = downloads.rows.collectAsState().value[id]
    if (!on) Icon(R.drawable.ic_download, null, dark.text)
    else if (row?.stage != Stage.Done) Spacer(Modifier.size(20.dp).drawBehind { ring(row?.let(downloads::share) ?: 0f, dark) })
    else {
        val hop = remember { Animatable(0f) }
        Added(true, hop, dark)
    }
}

/** An arrow out of the app, a ring while the run lasts and a check after it. Without a folder it asks for one first. */
@Composable
fun exporting(videos: () -> List<String>): SwipeAction {
    val exports = LocalExports.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) {
        if (it != null) scope.launch {
            exports.choose(it)
            exports.start(videos())
        }
    }
    if (exports.running) return SwipeAction(R.string.cancel_export, { R.drawable.ic_close }, { exports.share ?: 1f }, exports::cancel)
    return SwipeAction(if (exports.done) R.string.exported else R.string.export, { if (exports.done) R.drawable.ic_check else R.drawable.ic_export }) {
        scope.launch { if (exports.ready()) exports.start(videos()) else picker.launch(null) }
    }
}
