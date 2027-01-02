package io.github.redshark_dev.remora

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
        else -> R.string.import_from_newpipe to subscriptionsIn(json, now)
    }
}

/** IDs only. The history starts with the oldest and tells no times, so its rows count up from 1970. */
private fun invidiousIn(json: JsonObject, now: Long) = listed("invidious", json["playlists"].objects.map { it["title"].text.orEmpty() to it["videos"].texts.filter(VIDEO::matches) }, now).copy(
    subscriptions = json["subscriptions"].texts.filter(CHANNEL::matches).distinct().map { Subscription(it, "", now) },
    history = json["watch_history"].texts.filter(VIDEO::matches).distinct().mapIndexed { index, it -> Opening("invidious:$it", it, "", "", "", 0, picture(it), null, index + 1L) },
)

/** The [playlists] of a [source] that knows their names and the IDs of their videos. Those of the same name become 1. */
private fun listed(source: String, playlists: List<Pair<String, List<String>>>, now: Long): Stock {
    val lists = playlists.groupBy({ (name) -> OwnList("$source:$name", name, now) }) { it.second }
    return Stock(
        lists = lists.keys.toList(),
        kept = lists.flatMap { (list, videos) ->
            videos.flatten().distinct().mapIndexed { index, it -> Kept(it, list.id, "", "", 0, picture(it), now, position = index.toLong()) }
        },
    )
}

private val JsonElement?.objects get() = (this as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private val JsonElement?.texts get() = (this as? JsonArray).orEmpty().mapNotNull { it.text }
