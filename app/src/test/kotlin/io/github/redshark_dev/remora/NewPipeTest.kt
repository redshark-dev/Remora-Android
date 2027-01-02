package io.github.redshark_dev.remora

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The tables are those of NewPipe 0.28, which Tubular and BravePipe share, with invented names. */
class NewPipeTest {
    private val a = "UC" + "a".repeat(22)
    private val b = "UC" + "b".repeat(22)

    private val tables = listOf(
        "subscriptions (uid INTEGER PRIMARY KEY, service_id INTEGER NOT NULL, url TEXT, name TEXT, avatar_url TEXT, subscriber_count INTEGER, description TEXT, notification_mode INTEGER NOT NULL)",
        "streams (uid INTEGER PRIMARY KEY, service_id INTEGER NOT NULL, url TEXT NOT NULL, title TEXT NOT NULL, stream_type TEXT NOT NULL, duration INTEGER NOT NULL, uploader TEXT NOT NULL, uploader_url TEXT, thumbnail_url TEXT, view_count INTEGER, textual_upload_date TEXT, upload_date INTEGER, is_upload_date_approximation INTEGER)",
        "stream_history (stream_id INTEGER NOT NULL, access_date INTEGER NOT NULL, repeat_count INTEGER NOT NULL)",
        "stream_state (stream_id INTEGER NOT NULL, progress_time INTEGER NOT NULL)",
        "playlists (uid INTEGER PRIMARY KEY, name TEXT, is_thumbnail_permanent INTEGER NOT NULL, thumbnail_stream_id INTEGER NOT NULL, display_index INTEGER NOT NULL)",
        "playlist_stream_join (playlist_id INTEGER NOT NULL, stream_id INTEGER NOT NULL, join_index INTEGER NOT NULL)",
        "remote_playlists (uid INTEGER PRIMARY KEY, service_id INTEGER NOT NULL, name TEXT, url TEXT, thumbnail_url TEXT, uploader TEXT, display_index INTEGER NOT NULL, stream_count INTEGER)",
    )

    private fun read(tables: List<String>, vararg rows: String) = BundledSQLiteDriver().open(":memory:").use { database ->
        tables.forEach { database.execSQL("CREATE TABLE $it") }
        rows.forEach { database.execSQL("INSERT INTO $it") }
        newPipeIn(database, NOW)
    }

    private fun stream(uid: Int, video: String, title: String, seconds: Int) =
        "streams VALUES ($uid, 0, 'https://www.youtube.com/watch?v=$video', '$title', 'VIDEO_STREAM', $seconds, 'Anna', 'https://www.youtube.com/channel/$a', NULL, 7, NULL, 5000, 1)"

    @Test
    fun `finds everything from YouTube and nothing from other services`() {
        val rows = arrayOf(
            "subscriptions VALUES (1, 0, 'https://www.youtube.com/channel/$a', 'Anna', 'https://picture/a', 5, '', 0), (2, 1, 'https://soundcloud.com/$b', 'Ben', NULL, 5, '', 0)",
            stream(1, "video-aaaaa", "Tea", 600),
            stream(2, "video-bbbbb", "Walk", 100),
            stream(3, "video-ccccc", "Live", -1),
            "streams VALUES (4, 1, 'https://soundcloud.com/song', 'Song', 'AUDIO_STREAM', 60, 'Ben', NULL, NULL, NULL, NULL, NULL, NULL)",
            "stream_history VALUES (1, 1000123, 2), (2, 2000000, 1), (3, 3000000, 1), (4, 4000000, 1)",
            "stream_state VALUES (1, 240000), (2, 95000)",
            "playlists VALUES (1, 'Road', 0, 1, 0), (2, 'Songs', 0, 4, 1)",
            "playlist_stream_join VALUES (1, 1, 2), (1, 2, 0), (1, 4, 1), (1, 2, 3), (2, 4, 0)",
            "remote_playlists VALUES (1, 0, 'Course', 'https://www.youtube.com/playlist?list=PLcourse', NULL, 'Anna', 0, 15), (2, 1, 'Set', 'https://soundcloud.com/set', NULL, 'Ben', 1, 3), (3, 0, 'Endless', 'https://www.youtube.com/playlist?list=PLendless', NULL, NULL, 2, -2)",
        )
        val stock = read(tables, *rows)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a")), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(
            listOf(
                Opening("newpipe:video-aaaaa:1000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), 5000, 1_000_123, 240_000),
                Opening("newpipe:video-bbbbb:2000", "video-bbbbb", "Walk", a, "Anna", 100, picture("video-bbbbb"), 5000, 2_000_000, 95_000, watched = true),
                Opening("newpipe:video-ccccc:3000", "video-ccccc", "Live", a, "Anna", 0, picture("video-ccccc"), 5000, 3_000_000),
            ),
            stock.history.sortedBy(Opening::opened),
        )
        assertEquals(listOf(OwnList("newpipe:1:Road", "Road", NOW)), stock.lists)
        assertEquals(
            listOf(listOf("video-bbbbb", "newpipe:1:Road", "Walk", a, 0L), listOf("video-aaaaa", "newpipe:1:Road", "Tea", a, 1L)),
            stock.kept.map { listOf(it.video, it.list, it.title, it.channelId, it.position) },
        )
        assertEquals(listOf(Triple("PLcourse", "Anna", "15 videos"), Triple("PLendless", null, null)), stock.playlists.map { Triple(it.id, it.channel, it.count) })
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads an old version that lacks columns`() {
        val old = tables.map { table -> listOf(", uploader_url TEXT", ", upload_date INTEGER", ", display_index INTEGER NOT NULL").fold(table) { it, column -> it.replace(column, "") } }
        val stock = read(old, "streams VALUES (1, 0, 'https://www.youtube.com/watch?v=video-aaaaa', 'Tea', 'VIDEO_STREAM', 600, 'Anna', NULL, 7, NULL, NULL)", "stream_history VALUES (1, 1000000, 1)")
        assertEquals(listOf(Triple("Tea", "", null)), stock.history.map { Triple(it.title, it.channel, it.published) })
    }

    @Test
    fun `reads PipePipe, which has columns and services of its own`() {
        val own = tables.map { table ->
            listOf("is_thumbnail_permanent INTEGER NOT NULL, thumbnail_stream_id INTEGER NOT NULL" to "thumbnail_url TEXT", "is_upload_date_approximation INTEGER" to "is_upload_date_approximation INTEGER, is_paid INTEGER NOT NULL DEFAULT 0")
                .fold(table) { it, (column, other) -> it.replace(column, other) }
        }
        val stock = read(
            own,
            "streams VALUES (1, 0, 'https://www.youtube.com/watch?v=video-aaaaa', 'Tea', 'VIDEO_STREAM', 600, 'Anna', 'https://www.youtube.com/channel/$a', NULL, 7, NULL, 5000, 1, 0)",
            "streams VALUES (2, 5, 'https://www.bilibili.com/video/BV1aaaaaaaaa', 'Song', 'VIDEO_STREAM', 60, 'Ben', NULL, NULL, 7, NULL, 5000, 1, 0)",
            "stream_history VALUES (1, 1000123, 2), (2, 2000000, 1)",
            "stream_state VALUES (1, 240000)",
            "playlists VALUES (1, 'Road', 'https://picture/road', 0)",
            "playlist_stream_join VALUES (1, 2, 0), (1, 1, 1)",
        )
        assertEquals(listOf(Triple("Tea", a, 240_000L)), stock.history.map { Triple(it.title, it.channel, it.place) })
        assertEquals(listOf("Road" to "newpipe:1:Road"), stock.lists.map { it.name to it.id })
        assertEquals(listOf("newpipe:1:Road" to "video-aaaaa"), stock.kept.map { it.list to it.video })
    }

    @Test
    fun `reads the subscriptions of YouTube from the JSON file`() {
        fun read(json: String) = subscriptionsIn(json.byteInputStream(), NOW).subscriptions.map { it.channel to it.name }
        assertEquals(
            listOf(a to "Anna"),
            read("""{"app_version":"0.28.0","app_version_int":1005,"subscriptions":[{"service_id":0,"url":"https://www.youtube.com/channel/$a","name":"Anna"},{"service_id":1,"url":"https://soundcloud.com/ben","name":"Ben"}]}"""),
        )
        for (other in listOf("""{"subscriptions":["$a"]}""", """{"name":"Anna"}""")) assertEquals(emptyList(), read(other), other)
        assertFailsWith<IllegalArgumentException> { read("{") }
    }
}

private const val NOW = 1_790_000_000_000L
