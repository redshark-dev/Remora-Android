@file:OptIn(ExperimentalSerializationApi::class)

package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import io.github.redshark_dev.remora.youtube.videoId
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream

/** With the title of the import page, or null if it is no zip of these apps. A Takeout is not read, since it may hold GBs of videos. [database] opens one that lies in the zip. */
fun zipIn(zip: InputStream, now: Long, database: (InputStream, (SQLiteConnection) -> Stock) -> Stock): Pair<Int, Stock>? {
    val files = ZipInputStream(zip)
    val found = generateSequence(files::getNextEntry).takeWhile { !it.name.startsWith("Takeout/") }.mapNotNull {
        val name = it.name.substringAfterLast('/')
        when {
            name == "newpipe.db" -> R.string.import_from_newpipe to database(files) { newPipeIn(it, now) }
            name == "app_data.json" -> jsonIn(files, now)
            // It comes first, and the rest belongs together.
            name == "exportInfo" -> R.string.import_from_grayjay to grayjayIn(files, now)
            name in SKYTUBE -> R.string.import_from_skytube to database(files) { skyTubeIn(it, now) }
            name.endsWith("state_updater_data") -> R.string.import_from_smarttube to smartTubeHistoryIn(files.reader().readText())
            name.endsWith("channel_group_data") -> R.string.import_from_smarttube to smartTubeChannelsIn(files.reader().readText(), now)
            name.startsWith("YOUTUBE_") && name.endsWith(".zip") -> zipIn(files, now, database)
            name == "yt_subs.json" -> R.string.import_from_namida to Stock(
                Json.decodeFromStream<JsonObject>(files).values.mapNotNull { it as? JsonObject }.filter { it["subscribed"].yes }.mapNotNull { subscription(it["channelID"].text, it["title"].text, null, now) },
            )
            // 1 file per day.
            NAMIDA.matches(name) -> R.string.import_from_namida to Stock(
                history = Json.decodeFromStream<JsonArray>(files).objects.mapNotNull { row ->
                    (row["watch"] as? JsonObject)?.takeIf { !it["isYTMusic"].yes }?.let { opening("namida", row["id"].text, opened = it["date"].number) }
                },
            )
            else -> null
        }
    }.filter { (_, stock) -> stock != Stock() }.toList()
    val stocks = found.map { it.second }
    return found.firstOrNull()?.first?.to(
        Stock(
            subscriptions = stocks.flatMap(Stock::subscriptions).distinctBy(Subscription::channel),
            history = stocks.flatMap(Stock::history).distinctBy(Opening::id),
            lists = stocks.flatMap(Stock::lists).distinctBy(OwnList::id),
            kept = stocks.flatMap(Stock::kept).distinctBy { it.video to it.list },
            playlists = stocks.flatMap(Stock::playlists).distinctBy(KeptPlaylist::id),
        ),
    )
}

/** Its stores hold links, and a cache tells what it knows of them. They are of many sites, and only those to YouTube count. Its times are seconds. */
private fun grayjayIn(files: ZipInputStream, now: Long): Stock {
    val rows = generateSequence(files::getNextEntry).filter { it.name in GRAYJAY }.associate { it.name to Json.decodeFromStream<JsonArray>(files) }
    val videos = rows["cache_videos"].objects.associateBy { it["url"].text }
    val channels = rows["cache_channels"].objects.associateBy { it["url"].text }
    fun video(link: String, title: String? = null, opened: Long? = null, place: Long? = null): Opening? {
        val about = videos[link]
        val author = about?.get("author") as? JsonObject
        return opening("grayjay", videoId(link), about?.get("name").text ?: title, author?.get("url").text, author?.get("name").text, about?.get("duration").number, about?.get("datetime").number?.times(1_000), opened, place, short = about?.get("isShort").yes)
    }
    val lists = rows["stores/playlists"].texts.map(String::lines).map { it[0].substringBefore(":::") to it.drop(1).mapNotNull(::video) }
    return listed("grayjay", lists, now, mapOf(Shelf.Saved to rows["stores/watch_later"].texts.mapNotNull(::video))).copy(
        subscriptions = rows["stores/subscriptions"].texts.mapNotNull { link ->
            val about = channels[link]
            val id = (about?.get("id") as? JsonObject)?.get("value").text
            subscription(link, about?.get("name").text, about?.get("thumbnail").text, now) ?: subscription(id, about?.get("name").text, about?.get("thumbnail").text, now)
        }.distinctBy(Subscription::channel),
        history = rows["stores/history"].texts.map { it.split("|||", limit = 4) }.mapNotNull {
            video(it[0], it.getOrNull(3), it.getOrNull(1)?.toLongOrNull()?.times(1_000), it.getOrNull(2)?.toLongOrNull()?.times(1_000))
        }.distinctBy(Opening::id),
    )
}

private val GRAYJAY = setOf("stores/subscriptions", "stores/playlists", "stores/watch_later", "stores/history", "cache_videos", "cache_channels")

/** 1 database, or 3 of old versions, where the subscriptions hold the names too. What was watched has no times. */
private fun skyTubeIn(database: SQLiteConnection, now: Long): Stock {
    val tables = database.rows("SELECT name FROM sqlite_master").mapNotNull { it["name"] }
    fun rows(table: String, query: String) = if (table in tables) database.rows(query) else emptyList()
    val channels = rows("Channel", "SELECT * FROM Channel").associateBy { it["Channel_Id"] }
    val saved = rows("Bookmarks", "SELECT CAST(YouTube_Video AS TEXT) AS video FROM Bookmarks ORDER BY Order_Index DESC").mapNotNull { row ->
        val video = row["video"]?.let { Json.parseToJsonElement(it) as? JsonObject } ?: return@mapNotNull null
        val channel = video["channel"] as? JsonObject
        opening("skytube", video["id"].text, video["title"].text, channel?.get("id").text ?: video["channelId"].text, channel?.get("title").text ?: video["channelName"].text, video["durationInSeconds"].number, video["publishTimestamp"].number)
    }
    return Stock(
        subscriptions = rows("Subs", "SELECT * FROM Subs").mapNotNull {
            val about = channels[it["Channel_Id"]] ?: it
            subscription(it["Channel_Id"], about["Title"], about["Thumbnail_Normal_Url"], now)
        },
        history = rows("PlaybackHistory", "SELECT * FROM PlaybackHistory")
            .mapNotNull { opening("skytube", it["YouTube_Video_Id"], place = it["YouTube_Video_Position"]?.toLong(), done = it["YouTube_Video_Watched"] == "1") }.undated(),
        kept = saved.on(Shelf.Saved.name, now),
    )
}

private val SKYTUBE = setOf("subs.db", "bookmarks.db", "playbackhistory.db")

/** 1 file per profile. It starts with the oldest and tells no times. */
private fun smartTubeHistoryIn(states: String) = Stock(
    history = states.substringBefore("%OB%").split("&si;").mapNotNull { state ->
        val fields = state.split("&sf;")
        val video = fields[0].split("&vi;")
        // Name, views and age with bullets between them, or with the kind of the video before the name.
        val about = video.getOrNull(14)?.split("\u2022").orEmpty()
        opening(
            "smarttube", video.getOrNull(3) ?: video[0], video.getOrNull(2)?.takeIf { it != "null" }, video.getOrNull(6), about.getOrNull(if (about.size < 4) 0 else 1)?.trim()?.takeIf { it != "null" },
            fields.getOrNull(2)?.toLongOrNull()?.div(1_000), place = fields.getOrNull(1)?.toLongOrNull(),
        )
    }.undated(),
)

/** Subscriptions are the group 1000. */
private fun smartTubeChannelsIn(groups: String, now: Long) = Stock(
    groups.substringBefore("%OB%").split("%AR%").map { it.split("&sgi;") }.filter { it[0] == "1000" && it.size > 3 }.flatMap { it[3].split("&sga;") }.map { it.split("&ci;") }
        .mapNotNull { subscription(it.getOrNull(2), it[0].takeIf { it != "null" }, it.getOrNull(1)?.takeIf { it != "null" }, now) }.distinctBy(Subscription::channel),
)

private val NAMIDA = Regex("""\d+\.json""")
