package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import kotlinx.serialization.json.JsonObject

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
        kept = listed.flatMap { (list, rows) -> rows.mapNotNull(::opening).on(list.id, now) },
        lists = listed.keys.toList(),
        playlists = database.rows("SELECT * FROM remote_playlists WHERE service_id = 0").mapNotNull {
            playlist(it["url"], it["name"], it["uploader"], it["stream_count"]?.toLong(), it["thumbnail_url"], now)
        }.distinctBy(KeptPlaylist::id),
    )
}

/** The file with subscriptions alone, which other apps write too. */
fun subscriptionsIn(json: JsonObject, now: Long) = Stock(
    json["subscriptions"].objects.filter { it["service_id"].text == "0" }
        .mapNotNull { subscription(it["url"].text, it["name"].text, null, now) }.distinctBy(Subscription::channel),
)

private fun opening(row: Map<String, String?>) = opening(
    "newpipe", watched(row["url"].orEmpty()), row["title"], row["uploader_url"], row["uploader"], row["duration"]?.toLong(),
    row["upload_date"]?.toLong(), row["access_date"]?.toLong(), row["progress_time"]?.toLong(),
)

fun SQLiteConnection.rows(query: String) = prepare(query).use { row ->
    val columns = row.getColumnNames()
    buildList { while (row.step()) add(columns.withIndex().associate { (index, name) -> name to if (row.isNull(index)) null else row.getText(index) }) }
}
