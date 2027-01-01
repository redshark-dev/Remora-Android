package io.github.redshark_dev.remora

import androidx.compose.runtime.snapshots.Snapshot
import io.github.redshark_dev.remora.youtube.Batch
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking

class ReelTest {
    private val asked = mutableListOf<String>()
    private var offline = false

    private fun video(id: String, length: String? = "0:30", short: Boolean = false) =
        SearchResult(id, "title", "channel", null, null, length, null, short = short)

    private fun look(reel: Reel, id: String) {
        val applied = Snapshot.registerGlobalWriteObserver { Snapshot.sendApplyNotifications() }
        runBlocking {
            reel.look(id) {
                if (offline) throw IOException()
                asked += it
                it.startsWith("short")
            }
        }
        applied.dispose()
    }

    @Test
    fun `long videos are passed over without asking, and both ends stop`() {
        val reel = Reel("b", listOf(video("a", short = true), video("long", "12:00"), video("live", null), video("b", short = true), video("long2", "3:01"), video("c", short = true)))
        assertEquals("a", reel.before("b")?.id)
        assertEquals("c", reel.after("b")?.id)
        assertNull(reel.before("a"))
        assertNull(reel.after("c"))
        assertNull(reel.after("gone"))
    }

    @Test
    fun `a list that does not mark Shorts is asked only as far as 3 ahead and 1 back`() {
        val reel = Reel("short3", listOf("short1", "short2", "wide1", "short3", "wide2", "short4", "short5", "short6", "short7").map(::video))
        assertNull(reel.after("short3"))
        look(reel, "short3")
        assertEquals("short4", reel.after("short3")?.id)
        assertEquals(true, reel.after("short3")?.short)
        assertEquals("short2", reel.before("short3")?.id)
        assertEquals(setOf("wide2", "short4", "wide1", "short2", "short5", "short6"), asked.toSet())
        look(reel, "short3")
        assertEquals(6, asked.size)
    }

    @Test
    fun `it loads the list on, but not without end`() {
        val pages = mutableListOf<String>()
        val feed = Feed<SearchResult>(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), R.string.loading_failed, {
            pages += it
            Batch(if (it == "2") listOf(video("shortB")) else listOf(video("long$it", "9:00")), "${it.toInt() + 1}")
        })
        feed.show(emptyList(), "1")
        val reel = Reel("shortA", listOf(video("shortA")), feed)
        look(reel, "shortA")
        assertEquals("shortB", reel.after("shortA")?.id)
        assertEquals(listOf("1", "2", "3", "4", "5"), pages)
    }

    @Test
    fun `a failed question can be asked again`() {
        val reel = Reel("short1", listOf(video("short1"), video("short2")))
        offline = true
        look(reel, "short1")
        assertEquals(true, reel.failed)
        offline = false
        look(reel, "short1")
        assertEquals(false, reel.failed)
        assertEquals("short2", reel.after("short1")?.id)
    }
}
