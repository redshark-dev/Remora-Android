package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.videoId
import java.io.InputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream

/** With the title of the import page. */
@OptIn(ExperimentalSerializationApi::class)
fun jsonIn(file: InputStream, now: Long): Pair<Int, Stock> {
    val json = Json.decodeFromStream<JsonObject>(file)
    return when {
        "watch_history" in json -> R.string.import_from_invidious to invidiousIn(json, now)
        json["format"].text == "Piped" -> R.string.import_from_piped to pipedIn(json, now)
        else -> R.string.import_from_newpipe to subscriptionsIn(json, now)
    }
}

/** IDs only. The history starts with the oldest and tells no times, so its rows count up from 1970. */
private fun invidiousIn(json: JsonObject, now: Long) = listed("invidious", json["playlists"].objects.map { it["title"].text.orEmpty() to it["videos"].texts.filter(VIDEO::matches) }, now).copy(
    subscriptions = json["subscriptions"].texts.filter(CHANNEL::matches).distinct().map { Subscription(it, "", now) },
    history = json["watch_history"].texts.filter(VIDEO::matches).distinct().mapIndexed { index, it -> Opening("invidious:$it", it, "", "", "", 0, picture(it), null, index + 1L) },
)

private fun pipedIn(json: JsonObject, now: Long) = listed("piped", json["playlists"].objects.map { it["name"].text.orEmpty() to it["videos"].texts.mapNotNull(::videoId) }, now).copy(
    history = json["watchHistory"].objects.mapNotNull(::opening).distinctBy(Opening::id),
)

/** Whoever exports chooses the fields, and only the ID is always there. */
private fun opening(row: JsonObject): Opening? {
    val video = row["videoId"].text?.takeIf(VIDEO::matches) ?: return null
    val seconds = maxOf(row["duration"].text?.toLongOrNull() ?: 0, 0)
    val opened = row["watchedAt"].text?.toLongOrNull() ?: 1
    val place = ((row["currentTime"].text?.toDoubleOrNull() ?: 0.0) * 1_000).toLong()
    return Opening(
        "piped:$video:${opened / 1_000}", video, row["title"].text.orEmpty(), channel(row["uploaderUrl"].text.orEmpty()).orEmpty(), row["uploaderName"].text.orEmpty(),
        seconds, picture(video), null, opened, place, watched = watched(place, seconds),
    )
}

/** The [playlists] of a [source] that knows their names and the IDs of their videos. Those of the same name become 1, and empty ones are left out. */
private fun listed(source: String, playlists: List<Pair<String, List<String>>>, now: Long): Stock {
    val lists = playlists.filter { it.second.isNotEmpty() }.groupBy({ (name) -> OwnList("$source:$name", name, now) }) { it.second }
    return Stock(
        lists = lists.keys.toList(),
        kept = lists.flatMap { (list, videos) ->
            videos.flatten().distinct().mapIndexed { index, it -> Kept(it, list.id, "", "", 0, picture(it), now, position = index.toLong()) }
        },
    )
}

private val JsonElement?.objects get() = (this as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private val JsonElement?.texts get() = (this as? JsonArray).orEmpty().mapNotNull { it.text }
