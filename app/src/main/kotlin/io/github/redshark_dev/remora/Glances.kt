package io.github.redshark_dev.remora

import android.os.SystemClock
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val LOOK_MS = 200L

class Placed(val video: String, val top: Int, val height: Int)

/** Those at least half of which lies above the [bottom] of the page, the nearest to its middle first. */
fun List<Placed>.inView(bottom: Int) = filter { (minOf(it.top + it.height, bottom) - it.top.coerceAtLeast(0)) * 2 >= it.height }
    .sortedBy { abs(it.top + it.height / 2 - bottom / 2) }.map { it.video }

/** What somebody looks at, by what is in view from time to time. */
class Glance {
    private var since = emptyMap<String, Long>()
    private var nearest: String? = null
    private var rested = 0L

    /** Those that are in view for 1 s. */
    fun look(inView: List<String>, now: Long): Set<String> {
        nearest = inView.firstOrNull()
        since = inView.associateWith { since[it] ?: now }
        return since.filterValues { now - it >= 1_000 }.keys
    }

    fun rest(now: Long) {
        rested = now
    }

    /** The one that somebody lingered at. Whoever rests longer has put the phone down. */
    fun scroll(now: Long) = nearest.takeIf { now - rested in 4_000..20_000 }
}

/** Notices what is shown on the start page and how long. */
@Composable
fun Glances(home: Home, list: LazyGridState) {
    val seen = LocalSeen.current
    val lists = LocalMyLists.current
    val shared = LocalShared.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(home, list, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { seen() && lists.asked == null && shared.value == null }.collectLatest { open ->
                if (!open) return@collectLatest
                val glance = Glance()
                val shown = mutableSetOf<String>()
                fun look() {
                    shown += glance.look(list.pictures().inView(list.layoutInfo.run { viewportEndOffset - afterContentPadding }), SystemClock.uptimeMillis())
                }
                // A new feed is a new rest.
                snapshotFlow { if (list.isScrollInProgress) null else home.feed.items.firstOrNull()?.id.orEmpty() }.collectLatest { rests ->
                    val now = SystemClock.uptimeMillis()
                    if (rests == null) {
                        glance.scroll(now)?.let(home::lingered)
                        while (true) {
                            look()
                            delay(LOOK_MS)
                        }
                    }
                    glance.rest(now)
                    // The first look may come before the layout.
                    repeat(7) {
                        look()
                        home.noticed(shown)
                        delay(LOOK_MS)
                    }
                }
            }
        }
    }
}

private fun LazyGridState.pictures() = layoutInfo.visibleItemsInfo.filter { it.contentType == "video" }
    .map { Placed("${it.key}", it.offset.y, minOf(it.size.height, it.size.width * 9 / 16)) }
