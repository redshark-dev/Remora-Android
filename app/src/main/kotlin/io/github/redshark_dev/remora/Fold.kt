package io.github.redshark_dev.remora

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.util.lerp
import kotlin.math.floor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Folds the banner and then the line away before the rows scroll, and out again once they are back at the start. Every list has its own state. */
class Fold(private val channel: OpenChannel, private val sheet: Sheet, private val list: Sheet, private val info: Sheet, private val text: ScrollState) : NestedScrollConnection {
    var banner = 0f
    var line by mutableFloatStateOf(0f)
    private val most get() = banner * sheet.full + line

    private var turn by mutableStateOf<Turn?>(null)

    private class Turn(val from: Float, val to: Int) {
        var share by mutableFloatStateOf(0f)
    }

    /** What a finger scrolls. */
    val front: ScrollableState
        get() = (if (info.open) text else if (list.open) channel.openList?.state else null) ?: page(channel.pager.currentPage)

    /** How far the rows have run past the head, as long as the first of them can be seen. */
    val passed: Float
        get() = when (val list = front) {
            is LazyGridState -> if (list.firstVisibleItemIndex > 0) list.layoutInfo.viewportSize.height else list.firstVisibleItemScrollOffset
            is ScrollState -> list.value
            else -> 0
        }.toFloat()

    /** Goes over from one list to the next as they slide. */
    val folded: Float
        get() {
            val place = channel.pager.currentPage + channel.pager.currentPageOffsetFraction
            val page = floor(place)
            val pages = turn?.run { lerp(from, at(page(to)) ?: 0f, share) }
                ?: lerp(at(page(page.toInt())) ?: 0f, at(page(page.toInt() + 1)) ?: 0f, place - page)
            val lists = lerp(channel.openList?.let { at(it.state) } ?: pages, pages, list.hidden.coerceAtLeast(0f))
            return lerp(at(text) ?: lists, lists, info.hidden.coerceAtLeast(0f))
        }

    val lineShown get() = (most - folded).coerceIn(0f, line)

    private fun page(page: Int) = channel.list(channel.category(page))

    private fun at(list: ScrollableState) = channel.folded(list)?.coerceAtMost(most)

    suspend fun open() {
        val list = front
        animate(folded, 0f) { it, _ -> channel.fold(list, it) }
    }

    /** Goes straight over to a chosen page while [slide] brings it in: the pager leaves out pages in between, and they may be folded otherwise. */
    suspend fun turn(page: Int, slide: suspend () -> Unit) {
        val mine = Turn(folded, page)
        turn = mine
        try {
            coroutineScope {
                launch { animate(0f, 1f, animationSpec = spring(stiffness = 500f)) { it, _ -> mine.share = it } }
                slide()
            }
        } finally {
            if (turn === mine) turn = null
        }
    }

    private fun move(by: Float): Offset {
        val before = folded
        val after = (before - by).coerceIn(0f, most)
        // Folded for good: a sheet pulled up to the full page has more to fold than before.
        channel.fold(front, if (by < 0 && after == most) Float.POSITIVE_INFINITY else after)
        return Offset(0f, before - after)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0) move(available.y) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0) move(available.y) else Offset.Zero
}
