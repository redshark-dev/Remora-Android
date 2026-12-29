package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import java.io.InputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream

/** What the database of NewPipe and its forks holds of YouTube. A column that an old version lacks counts as null. */
fun newPipeIn(database: SQLiteConnection, now: Long): Stock {
    val listed = database.rows(
        "SELECT streams.*, playlist_id, name FROM playlist_stream_join JOIN streams ON streams.uid = stream_id JOIN playlists ON playlists.uid = playlist_id WHERE service_id = 0 ORDER BY playlist_id, join_index",
    ).groupBy { row ->
        // Each installation counts its playlists from 1.
        OwnList("newpipe:${row["playlist_id"]}:${row["name"]}", row["name"].orEmpty(), now)
    }
    return Stock(
        subscriptions = database.rows("SELECT * FROM subscriptions WHERE service_id = 0").mapNotNull { subscription(it["url"], it["name"], it["avatar_url"], now) }.distinctBy(Subscription::channel),
        history = database.rows("SELECT * FROM stream_history JOIN streams ON uid = stream_history.stream_id LEFT JOIN stream_state ON uid = stream_state.stream_id WHERE service_id = 0")
            .mapNotNull(::opening).distinctBy(Opening::id),
        kept = listed.flatMap { (list, rows) ->
            rows.mapNotNull(::opening).distinctBy(Opening::video).mapIndexed { index, it -> it.kept().copy(list = list.id, since = now, position = index.toLong()) }
        },
        lists = listed.keys.toList(),
        playlists = database.rows("SELECT * FROM remote_playlists WHERE service_id = 0").mapNotNull { row ->
            val id = PLAYLIST.matchEntire(row["url"].orEmpty())?.groupValues?.get(1) ?: return@mapNotNull null
            val count = row["stream_count"]?.toLong()?.takeIf { it > 0 }?.let { if (it == 1L) "1 video" else "$it videos" }
            KeptPlaylist(id, row["name"].orEmpty(), row["uploader"], count, row["thumbnail_url"], now)
        }.distinctBy(KeptPlaylist::id),
    )
}

/** The file with subscriptions alone, which other apps write too. */
@OptIn(ExperimentalSerializationApi::class)
fun subscriptionsIn(file: InputStream, now: Long) = Stock(
    (Json.decodeFromStream<JsonObject>(file)["subscriptions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it["service_id"].text == "0" }
        .mapNotNull { subscription(it["url"].text, it["name"].text, null, now) }.distinctBy(Subscription::channel),
)

private fun subscription(url: String?, name: String?, picture: String?, now: Long) = channel(url.orEmpty())?.let { Subscription(it, name.orEmpty(), now, picture = picture) }

private fun opening(row: Map<String, String?>): Opening? {
    val video = watched(row["url"].orEmpty()) ?: return null
    val seconds = maxOf(row["duration"]?.toLong() ?: 0, 0)
    val opened = row["access_date"]?.toLong() ?: 0
    val place = row["progress_time"]?.toLong() ?: 0
    return Opening(
        "newpipe:$video:${opened / 1_000}", video, row["title"].orEmpty(), channel(row["uploader_url"].orEmpty()).orEmpty(), row["uploader"].orEmpty(),
        seconds, picture(video), row["upload_date"]?.toLong(), opened, place, watched = watched(place, seconds),
    )
}

private fun SQLiteConnection.rows(query: String) = prepare(query).use { row ->
    val columns = row.getColumnNames()
    buildList { while (row.step()) add(columns.withIndex().associate { (index, name) -> name to if (row.isNull(index)) null else row.getText(index) }) }
}

private val PLAYLIST = Regex("""https://www\.youtube\.com/playlist\?list=([\w-]+)""")
