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
@OptIn(ExperimentalSerializationApi::class)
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
