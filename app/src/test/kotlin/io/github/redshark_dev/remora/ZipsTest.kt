package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val NOW = 1_790_000_000_000L

/** The zips have the shape the apps write, with invented names. */
class ZipsTest {
    private val a = "UC" + "a".repeat(22)
    private val b = "UC" + "b".repeat(22)

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
    }.toByteArray()

    private fun <T> temporary(use: (File) -> T): T {
        val file = File.createTempFile("import", ".db")
        return try {
            use(file)
        } finally {
            file.delete()
        }
    }

    private fun database(vararg statements: String) = temporary { file ->
        BundledSQLiteDriver().open(file.path).use { statements.forEach(it::execSQL) }
        file.readBytes()
    }

    private fun opened(database: InputStream, read: (SQLiteConnection) -> Stock) = temporary { file ->
        file.writeBytes(database.readBytes())
        BundledSQLiteDriver().open(file.path).use(read)
    }

    private fun read(vararg files: Pair<String, ByteArray>) = zipIn(zip(*files).inputStream(), NOW, ::opened)

    private fun Stock.on(list: String) = kept.filter { it.list == list }.sortedBy(Kept::position).map(Kept::video)

    @Test
    fun `leaves a Takeout and a foreign zip to others`() {
        assertNull(read("Takeout/YouTube/app_data.json" to """{"viewHistory":[{"videoId":"video-aaaaa"}]}""".toByteArray()))
        assertNull(read("notes.txt" to "Tea".toByteArray(), "data.json" to "broken".toByteArray()))
    }

    @Test
    fun `reads the database of NewPipe`() {
        val subscriptions = database(
            "CREATE TABLE subscriptions (service_id INTEGER, url TEXT, name TEXT)", "INSERT INTO subscriptions VALUES (0, 'https://www.youtube.com/channel/$a', 'Anna')",
            "CREATE TABLE streams (uid INTEGER, service_id INTEGER, url TEXT)", "CREATE TABLE stream_history (stream_id INTEGER)", "CREATE TABLE stream_state (stream_id INTEGER)",
            "CREATE TABLE playlists (uid INTEGER, name TEXT)", "CREATE TABLE playlist_stream_join (playlist_id INTEGER, stream_id INTEGER, join_index INTEGER)", "CREATE TABLE remote_playlists (service_id INTEGER)",
        )
        val (title, stock) = read("preferences.json" to "{}".toByteArray(), "newpipe.db" to subscriptions)!!
        assertEquals(R.string.import_from_newpipe, title)
        assertEquals(listOf(a to "Anna"), stock.subscriptions.map { it.channel to it.name })
    }

    @Test
    fun `reads all profiles of Flow as 1`() {
        fun profile(video: String) = """{"version":1,"viewHistory":[{"videoId":"video-aaaaa","timestamp":1000},{"videoId":"$video","timestamp":2000}],"subscriptions":[{"channelId":"$a","channelName":"Anna"}]}""".toByteArray()
        val (title, stock) = read("manifest.json" to """{"version":1}""".toByteArray(), "app_data.json" to profile("video-bbbbb"), "engine_brain.json" to "{}".toByteArray(), "profiles/2/app_data.json" to profile("video-ccccc"))!!
        assertEquals(R.string.import_from_flow, title)
        assertEquals(listOf("video-aaaaa", "video-bbbbb", "video-ccccc"), stock.history.map(Opening::video))
        assertEquals(listOf(a), stock.subscriptions.map(Subscription::channel))
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads what Grayjay keeps of YouTube`() {
        val (title, stock) = read(
            "exportInfo" to """{"version":"1"}""".toByteArray(),
            "settings" to "{}".toByteArray(),
            "stores/" to ByteArray(0),
            "stores/subscriptions" to """["https://www.youtube.com/channel/$a","https://www.youtube.com/@ben","https://odysee.com/@carl"]""".toByteArray(),
            "stores/playlists" to """["Road:::1-2\nhttps://www.youtube.com/watch?v=video-bbbbb\nhttps://odysee.com/@carl/song\nhttps://www.youtube.com/watch?v=video-aaaaa"]""".toByteArray(),
            "stores/watch_later" to """["https://www.youtube.com/watch?v=video-ccccc"]""".toByteArray(),
            "stores/history" to """["https://www.youtube.com/watch?v=video-aaaaa|||1780000000|||240|||Old","https://www.youtube.com/watch?v=video-bbbbb|||1780000100|||5|||Walk ||| run"]""".toByteArray(),
            "plugins" to "{}".toByteArray(),
            "cache_videos" to """[{"id":{"value":"video-aaaaa"},"name":"Tea","author":{"id":{"value":"$a"},"name":"Anna","url":"https://www.youtube.com/channel/$a"},"datetime":5,"url":"https://www.youtube.com/watch?v=video-aaaaa","duration":600}]""".toByteArray(),
            "cache_channels" to """[{"id":{"value":"$a"},"name":"Anna","thumbnail":"https://picture/a","url":"https://www.youtube.com/channel/$a"},{"id":{"value":"$b"},"name":"Ben","thumbnail":null,"url":"https://www.youtube.com/@ben"}]""".toByteArray(),
        )!!
        assertEquals(R.string.import_from_grayjay, title)
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a"), Triple(b, "Ben", null)), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(
            listOf(
                Opening("grayjay:video-aaaaa:1780000000", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), 5000, 1_780_000_000_000, 240_000),
                Opening("grayjay:video-bbbbb:1780000100", "video-bbbbb", "Walk ||| run", "", "", 0, picture("video-bbbbb"), null, 1_780_000_100_000, 5000),
            ),
            stock.history,
        )
        assertEquals(listOf("Road"), stock.lists.map(OwnList::name))
        assertEquals(listOf("video-bbbbb", "video-aaaaa"), stock.on(stock.lists[0].id))
        assertEquals(listOf("video-ccccc"), stock.on(Shelf.Saved.name))
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads SkyTube, also the 3 databases of old versions`() {
        val bookmarks = arrayOf(
            "CREATE TABLE Bookmarks (YouTube_Video_Id TEXT PRIMARY KEY NOT NULL, YouTube_Video BLOB, Order_Index INTEGER)",
            """INSERT INTO Bookmarks VALUES ('video-aaaaa', CAST('{"id":"video-aaaaa","title":"Tea","channel":{"id":"$a","title":"Anna"},"durationInSeconds":600,"publishTimestamp":5000}' AS BLOB), 1),
                ('video-bbbbb', CAST('{"id":"video-bbbbb","title":"Walk","channelId":"$b","channelName":"Ben","durationInSeconds":-1}' AS BLOB), 2)""",
        )
        val history = arrayOf("CREATE TABLE PlaybackHistory (YouTube_Video_Id TEXT PRIMARY KEY NOT NULL, YouTube_Video_Position INT, YouTube_Video_Watched INT)", "INSERT INTO PlaybackHistory VALUES ('video-ccccc', 90000, 0), ('video-aaaaa', 0, 1)")
        val new = read(
            "subs.db" to database(
                "CREATE TABLE Subs (_id INTEGER PRIMARY KEY, Channel_Id TEXT UNIQUE NOT NULL)", "INSERT INTO Subs VALUES (1, '$a')",
                "CREATE TABLE Channel (_id INTEGER PRIMARY KEY, Channel_Id TEXT, Title TEXT, Thumbnail_Normal_Url TEXT)", "INSERT INTO Channel VALUES (1, '$b', 'Ben', NULL), (2, '$a', 'Anna', 'https://picture/a')",
                *bookmarks, *history,
            ),
            "preferences.json" to "{}".toByteArray(),
        )!!
        val old = read(
            "subs.db" to database("CREATE TABLE Subs (_id INTEGER PRIMARY KEY, Channel_Id TEXT UNIQUE NOT NULL, Title TEXT, Thumbnail_Normal_Url TEXT)", "INSERT INTO Subs VALUES (1, '$a', 'Anna', 'https://picture/a')"),
            "bookmarks.db" to database(*bookmarks),
            "playbackhistory.db" to database(*history),
        )!!
        for ((title, stock) in listOf(new, old)) {
            assertEquals(R.string.import_from_skytube, title)
            assertEquals(listOf(Triple(a, "Anna", "https://picture/a")), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
            assertEquals(listOf(listOf("video-bbbbb", "Walk", b, "Ben"), listOf("video-aaaaa", "Tea", a, "Anna")), stock.kept.map { listOf(it.video, it.title, it.channelId, it.channel) })
            assertEquals(listOf(Triple("video-ccccc", 90_000L, false), Triple("video-aaaaa", 0L, true)), stock.history.map { Triple(it.video, it.place, it.watched) })
            assertEquals(Stock(), stock.newTo(stock))
        }
    }

    @Test
    fun `reads the history and the subscriptions of SmartTube`() {
        val tea = "0&vi;0&vi;Tea&vi;video-aaaaa&vi;null&vi;null&vi;$a&vi;null&vi;null&vi;null&vi;null&vi;null&vi;null&vi;null&vi;Anna • 7 views • 1 day ago"
        val files = "data/app.smarttube/Backup/files"
        val (title, stock) = read(
            "$files/app_prefs/anna_state_updater_data" to "$tea&sf;240000&sf;600000&sf;1.0&si;video-bbbbb&sf;95000&sf;100000&sf;1.0%OB%null".toByteArray(),
            "$files/app_prefs/anna_player_data" to "$tea&sf;1&sf;2".toByteArray(),
            "$files/yt_service_prefs/channel_group_data" to
                "1000&sgi;Subscriptions&sgi;null&sgi;Anna&ci;https://picture/a&ci;$a&ci;null&sga;null&ci;null&ci;$b&ci;null&sgi;null%AR%7&sgi;Music&sgi;null&sgi;Carl&ci;null&ci;UC${"c".repeat(22)}&ci;null&sgi;null%OB%null".toByteArray(),
        )!!
        assertEquals(R.string.import_from_smarttube, title)
        assertEquals(
            listOf(
                Opening("smarttube:video-aaaaa:0", "video-aaaaa", "Tea", a, "Anna", 600, picture("video-aaaaa"), null, 1, 240_000),
                Opening("smarttube:video-bbbbb:0", "video-bbbbb", "", "", "", 100, picture("video-bbbbb"), null, 2, 95_000, watched = true),
            ),
            stock.history,
        )
        assertEquals(listOf(Triple(a, "Anna", "https://picture/a"), Triple(b, "", null)), stock.subscriptions.map { Triple(it.channel, it.name, it.picture) })
        assertEquals(Stock(), stock.newTo(stock))
    }

    @Test
    fun `reads the zips in a backup of Namida`() {
        val (title, stock) = read(
            "LOCAL_FILES.zip" to zip("yt_subs.json" to "broken".toByteArray()),
            "YOUTUBE_FILES.zip" to zip("Youtube/yt_subs.json" to """{"$a":{"title":"Anna","channelID":"$a","subscribed":true},"$b":{"title":"Ben","channelID":"$b","subscribed":false}}""".toByteArray()),
            "YOUTUBE_TEMPDIR_Youtube History.zip" to zip(
                "20601.json" to """[{"id":"video-bbbbb","watch":{"date":1780000100000,"isYTMusic":false}},{"id":"video-ccccc","watch":{"date":1780000050000,"isYTMusic":true}}]""".toByteArray(),
                "20600.json" to """[{"id":"video-aaaaa","watch":{"date":1779999000000,"isYTMusic":false}}]""".toByteArray(),
            ),
        )!!
        assertEquals(R.string.import_from_namida, title)
        assertEquals(listOf(a to "Anna"), stock.subscriptions.map { it.channel to it.name })
        assertEquals(listOf("video-bbbbb" to 1_780_000_100_000, "video-aaaaa" to 1_779_999_000_000), stock.history.map { it.video to it.opened })
        assertEquals(Stock(), stock.newTo(stock))
    }
}
