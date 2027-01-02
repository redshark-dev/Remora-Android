package io.github.redshark_dev.remora

import kotlin.test.Test
import kotlin.test.assertEquals

/** The files have the shape the apps write, with invented names. */
class OtherAppsTest {
    private val a = "UC" + "a".repeat(22)
    private val b = "UC" + "b".repeat(22)

    private fun read(json: String) = jsonIn(json.byteInputStream(), NOW)

    private fun Stock.listed() = lists.associate { list -> list.name to kept.filter { it.list == list.id }.sortedBy(Kept::position).map(Kept::video) }

    @Test
    fun `reads Invidious, which knows IDs only`() {
        val (title, stock) = read(
            """{"subscriptions":["$a","$b","$a"],"watch_history":["video-aaaaa","video-bbbbb","broken"],"preferences":{"locale":"en-US"},
                "playlists":[{"title":"Road","description":"","privacy":"Private","videos":["video-ccccc","video-aaaaa"]},{"title":"Road","description":"","privacy":"Public","videos":["video-aaaaa","video-ddddd"]}]}""",
        )
        assertEquals(R.string.import_from_invidious, title)
        assertEquals(listOf(a to "", b to ""), stock.subscriptions.map { it.channel to it.name })
        assertEquals(listOf("video-bbbbb", "video-aaaaa"), stock.history.sortedByDescending(Opening::opened).map(Opening::video))
        assertEquals(mapOf("Road" to listOf("video-ccccc", "video-aaaaa", "video-ddddd")), stock.listed())
        assertEquals(Stock(), stock.newTo(stock))
    }
}

private const val NOW = 1_790_000_000_000L
