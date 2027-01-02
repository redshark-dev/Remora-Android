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

    @Test
    fun `reads the playlists of Piped`() {
        val (title, stock) = read(
            """{"format":"Piped","version":1,"playlists":[{"name":"Road","type":"playlist","visibility":"private","videos":["https://youtube.com/watch?v=video-bbbbb","https://youtube.com/watch?v=video-aaaaa"]},
                {"name":"Empty","type":"playlist","visibility":"private","videos":["https://youtube.comundefined"]}]}""",
        )
        assertEquals(R.string.import_from_piped, title)
        assertEquals(mapOf("Road" to listOf("video-bbbbb", "video-aaaaa")), stock.listed())
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads the history of Piped, also without the fields that were left out`() {
        val (_, stock) = read(
            """{"format":"Piped","version":1,"watchHistory":[
                {"videoId":"video-aaaaa","title":"Tea","uploaderName":"Anna","uploaderUrl":"/channel/$a","duration":600,"thumbnail":"https://proxy.example/a","watchedAt":1780000000123,"currentTime":240.5},
                {"videoId":"video-bbbbb","title":"Walk","uploaderName":"Anna","uploaderUrl":"/channel/$a","duration":100,"watchedAt":1780000001000,"currentTime":95},
                {"videoId":"video-ccccc"},{"videoId":"broken"}]}""",
        )
        assertEquals(
            listOf(
                Opening("piped:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), null, 1_780_000_000_123, 240_500),
                Opening("piped:video-bbbbb:1780000001", "video-bbbbb", "Walk", a, "Anna", 100, picture("video-bbbbb"), null, 1_780_000_001_000, 95_000, watched = true),
                Opening("piped:video-ccccc:0", "video-ccccc", "", "", "", 0, picture("video-ccccc"), null, 1),
            ),
            stock.history,
        )
    }
}

private const val NOW = 1_790_000_000_000L
