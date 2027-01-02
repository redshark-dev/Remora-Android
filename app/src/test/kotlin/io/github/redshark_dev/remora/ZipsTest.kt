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
}
