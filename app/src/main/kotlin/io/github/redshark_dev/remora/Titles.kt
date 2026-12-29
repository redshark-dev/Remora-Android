package io.github.redshark_dev.remora

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import io.github.redshark_dev.remora.youtube.Facts
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

val LocalTitles = staticCompositionLocalOf<Titles> { error("No titles") }

/** Loads what a list shows of videos that came as an ID only, and keeps it. */
class Titles(private val app: Remora) {
    private val scope = MainScope()

    /** Null for a video that is gone. */
    private val known = mutableStateMapOf<String, Facts?>()

    @Composable
    fun shown(video: Kept): SearchResult {
        if (video.title.isNotEmpty() || video.video !in known) return video.result()
        val facts = known[video.video] ?: return video.copy(title = stringResource(R.string.video_gone)).result()
        return video.told(facts).result()
    }

    suspend fun load(videos: List<String>) {
        val failed = coroutineScope {
            videos.filter { it !in known }.map { video ->
                async {
                    try {
                        known[video] = request { app.youtube.facts(video) }
                        null
                    } catch (_: IOException) {
                        video
                    } catch (_: IllegalArgumentException) {
                        video
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val facts = videos.mapNotNull { video -> known[video]?.let { video to it } }.toMap()
        if (facts.isNotEmpty()) {
            app.lists.write { tell(facts) }
            app.playback.change(app.playback.queue.told(facts))
        }
        if (failed.isNotEmpty()) app.playback.message.value = Message(app.getString(R.string.loading_failed), { scope.launch { load(failed) } })
    }
}

/** For the rows of [list] on the screen. [untitled] has the videos without a title by the keys of their rows. */
@Composable
fun LoadTitles(list: LazyGridState, untitled: Map<out Any, String>) {
    if (untitled.isEmpty()) return
    val titles = LocalTitles.current
    val now by rememberUpdatedState(untitled)
    LaunchedEffect(list) { snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { now[it.key] } }.collect(titles::load) }
}
