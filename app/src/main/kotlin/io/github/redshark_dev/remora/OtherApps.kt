package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.videoId
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeToSequence
import org.w3c.dom.Element

/** With the title of the import page. Most apps write 1 object, others 1 per line or an array of them. */
@OptIn(ExperimentalSerializationApi::class)
fun jsonIn(file: InputStream, now: Long): Pair<Int, Stock> {
    val rows = Json.decodeToSequence<JsonObject>(file).toList()
    val json = rows.firstOrNull() ?: return R.string.unknown_file to Stock()
    return when {
        "watch_history" in json -> R.string.import_from_invidious to invidiousIn(json, now)
        json["format"].text == "Piped" -> R.string.import_from_piped to pipedIn(json, now)
        FREETUBE.any(json::containsKey) -> R.string.import_from_freetube to freeTubeIn(rows, now)
        "viewHistory" in json -> R.string.import_from_flow to flowIn(json, now)
        json["format"].text == "flow-playlist" -> R.string.import_from_flow to flowPlaylistIn(json, now)
        "channelID" in json -> R.string.import_from_yattee to Stock(rows.mapNotNull { subscription(it["channelID"].text, it["name"].text, it["avatarURLString"].text, now) }.distinctBy(Subscription::channel))
        "streamtube_backup" in json -> R.string.import_from_streamtube to streamTubeIn(json, now)
        json["format"].text == "tubehaus-backup" -> R.string.import_from_tubehaus to tubeHausIn(json, now)
        LIBRETUBE.any(json::containsKey) || json["subscriptions"].objects.any { "channelId" in it } -> R.string.import_from_libretube to libreTubeIn(json, now)
        else -> R.string.import_from_newpipe to subscriptionsIn(json, now)
    }
}

/** OPML with the feeds of channels, or links to videos as yt-dlp takes them, which become a list with the [name] of the file. */
fun textIn(file: InputStream, name: String, now: Long): Pair<Int, Stock> {
    // No text holds a NUL, so a large file of another kind is not read to its end.
    val lines = file.bufferedReader().lineSequence().takeWhile { '\u0000' !in it }.map { it.trim(' ', '\t', '\uFEFF') }.filter(String::isNotEmpty).toList()
    if (lines.firstOrNull()?.startsWith('<') == true) return R.string.import_from_opml to Stock(channelsIn(lines.joinToString("\n"), now))
    return R.string.import_from_links to listed("links", listOf(name to lines.filter { it[0] !in "#;]" }.mapNotNull { opening("links", videoId(it)) }), now)
}

private fun channelsIn(opml: String, now: Long): List<Subscription> {
    val outlines = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(opml.byteInputStream()).getElementsByTagName("outline")
    return List(outlines.length) { outlines.item(it) as Element }.mapNotNull { outline ->
        val channel = FEED.find(outline.getAttribute("xmlUrl"))?.groupValues?.get(1) ?: return@mapNotNull null
        Subscription(channel, outline.getAttribute("title").ifEmpty { outline.getAttribute("text") }, now)
    }.distinctBy(Subscription::channel)
}

private fun invidiousIn(json: JsonObject, now: Long): Stock {
    fun videos(ids: JsonElement?) = ids.texts.mapNotNull { opening("invidious", it) }
    return listed("invidious", json["playlists"].objects.map { it["title"].text.orEmpty() to videos(it["videos"]) }, now).copy(
        subscriptions = json["subscriptions"].texts.mapNotNull { subscription(it, null, null, now) }.distinctBy(Subscription::channel),
        history = videos(json["watch_history"]).undated(),
    )
}

/** Whoever exports chooses the fields of the history, and only the ID is always there. */
private fun pipedIn(json: JsonObject, now: Long) = listed("piped", linked("piped", json), now).copy(
    history = json["watchHistory"].objects.mapNotNull {
        val place = it["currentTime"].text?.toDoubleOrNull()?.times(1_000)?.toLong()
        opening("piped", it["videoId"].text, it["title"].text, it["uploaderUrl"].text, it["uploaderName"].text, it["duration"].number, opened = it["watchedAt"].number, place = place)
    }.distinctBy(Opening::id),
)

/** The playlists of Piped, which hold links. */
private fun linked(source: String, json: JsonObject) = json["playlists"].objects.map { list -> list["name"].text.orEmpty() to list["videos"].texts.mapNotNull { opening(source, videoId(it)) } }

/** Values that match a default are left out. */
private fun libreTubeIn(json: JsonObject, now: Long): Stock {
    val places = json["watchPositions"].objects.associate { it["videoId"].text to it["position"].number }
    fun video(row: JsonObject) = opening(
        "libretube", row["videoId"].text, row["title"].text, row["uploaderUrl"].text, row["uploader"].text, row["duration"].number,
        instant("${row["uploadDate"].text}T00:00:00Z"), place = places[row["videoId"].text], short = row["isShort"].yes,
    )
    val lists = json["localPlaylists"].objects.map { (it["playlist"] as? JsonObject)?.get("name").text.orEmpty() to it["videos"].objects.mapNotNull(::video) }
    return listed("libretube", lists.ifEmpty { linked("libretube", json) }, now).copy(
        subscriptions = (json["subscriptions"] ?: json["localSubscriptions"]).objects.mapNotNull { subscription(it["channelId"].text, it["name"].text, it["avatar"].text, now) }.distinctBy(Subscription::channel),
        history = json["watchHistory"].objects.mapNotNull(::video).undated(),
        playlists = json["playlistBookmarks"].objects.mapNotNull { playlist(it["playlistId"].text, it["playlistName"].text, it["uploader"].text, it["videos"].number, it["thumbnailUrl"].text, now) }.distinctBy(KeptPlaylist::id),
    )
}

/** Profiles, history and playlists are 3 files, each with 1 object per profile, video or playlist. */
private fun freeTubeIn(rows: List<JsonObject>, now: Long): Stock {
    fun video(row: JsonObject) = opening(
        "freetube", row["videoId"].text, row["title"].text, row["authorId"].text, row["author"].text, row["lengthSeconds"].number, row["published"].number,
        row["timeWatched"].number ?: row["timeAdded"].number, row["watchProgress"].number?.times(1_000),
    )
    val (later, own) = rows.filter { "playlistName" in it }.partition { it["_id"].text == "watchLater" }
    return listed("freetube", own.map { it["playlistName"].text.orEmpty() to it["videos"].objects.mapNotNull(::video) }, now, mapOf(Shelf.Saved to later.flatMap { it["videos"].objects }.mapNotNull(::video))).copy(
        subscriptions = rows.flatMap { it["subscriptions"].objects }.mapNotNull { subscription(it["id"].text, it["name"].text, it["thumbnail"].text, now) }.distinctBy(Subscription::channel),
        history = rows.mapNotNull(::video).distinctBy(Opening::id),
    )
}

private fun flowIn(json: JsonObject, now: Long): Stock {
    val videos = json["videos"].objects.associateBy { it["id"].text }
    val rows = json["playlistVideos"].objects.sortedBy { it["position"].number }.groupBy({ it["playlistId"].text }) { row ->
        val video = videos[row["videoId"].text]
        opening("flow", row["videoId"].text, video?.get("title").text, video?.get("channelId").text, video?.get("channelName").text, video?.get("duration").number, opened = row["addedAt"].number)
    }.mapValues { it.value.filterNotNull() }
    val (own, others) = json["playlists"].objects.filter { !it["isMusic"].yes && it["id"].text != "watch_later" }.partition { it["isUserCreated"].yes }
    val liked = json["likedVideos"].objects.filter { !it["isMusic"].yes }
        .mapNotNull { opening("flow", it["videoId"].text, it["title"].text, it["channelId"].text, it["channelName"].text, it["durationSeconds"].number, opened = it["likedAt"].number) }
    return listed("flow", own.map { it["name"].text.orEmpty() to rows[it["id"].text].orEmpty() }, now, mapOf(Shelf.Saved to rows["watch_later"].orEmpty(), Shelf.Liked to liked)).copy(
        subscriptions = json["subscriptions"].objects.filter { !it["isMusic"].yes }.mapNotNull { subscription(it["channelId"].text, it["channelName"].text, it["channelThumbnail"].text, now) }.distinctBy(Subscription::channel),
        history = json["viewHistory"].objects.filter { !it["isMusic"].yes && !it["isLocal"].yes }.mapNotNull {
            opening("flow", it["videoId"].text, it["title"].text, it["channelId"].text, it["channelName"].text, it["duration"].number?.div(1_000), opened = it["timestamp"].number, place = it["position"].number, short = it["isShort"].yes)
        }.distinctBy(Opening::id),
        playlists = others.mapNotNull { playlist(it["id"].text, it["name"].text, null, rows[it["id"].text]?.size?.toLong(), it["thumbnailUrl"].text, now) },
    )
}

private fun flowPlaylistIn(json: JsonObject, now: Long): Stock {
    val about = json["playlist"] as? JsonObject
    if (about?.get("isMusic").yes) return Stock()
    val videos = json["videos"].objects.mapNotNull {
        opening("flow", it["id"].text, it["title"].text, it["channelId"].text, it["channelName"].text, it["durationSeconds"].number, it["publishedAt"].number, it["addedAt"].number)
    }
    return when (about?.get("kind").text) {
        "liked_music" -> Stock()
        "watch_later" -> listed("flow", emptyList(), now, mapOf(Shelf.Saved to videos))
        "liked" -> listed("flow", emptyList(), now, mapOf(Shelf.Liked to videos))
        else -> listed("flow", listOf(about?.get("name").text.orEmpty() to videos), now)
    }
}

private fun streamTubeIn(json: JsonObject, now: Long): Stock {
    fun video(row: JsonElement?, about: JsonObject? = null) = (row as? JsonObject)?.let {
        opening("streamtube", it["id"].text, it["title"].text, it["channelUrl"].text, it["channelName"].text, it["durationSec"].number, opened = about?.get("watchedAt").number, place = about?.get("positionMs").number, short = about?.get("isShort").yes)
    }
    val lists = json["playlists"].objects.groupBy({ it["system"].number ?: 0 }) { it["name"].text.orEmpty() to it["videos"].objects.mapNotNull(::video) }
    return listed("streamtube", lists[0].orEmpty(), now, mapOf(Shelf.Liked to lists[1].orEmpty().flatMap { it.second }, Shelf.Saved to lists[2].orEmpty().flatMap { it.second })).copy(
        subscriptions = json["subscriptions"].objects.mapNotNull { subscription(it["id"].text, it["name"].text, it["avatar"].text, now) }.distinctBy(Subscription::channel),
        history = json["history"].objects.mapNotNull { video(it["video"], it) }.distinctBy(Opening::id),
        playlists = json["saved"].objects.mapNotNull { playlist(it["url"].text, it["name"].text, it["uploader"].text, it["count"].number, it["thumbnail"].text, now) }.distinctBy(KeptPlaylist::id),
    )
}

/** All its times are seconds. */
private fun tubeHausIn(json: JsonObject, now: Long): Stock {
    val places = json["pos"] as? JsonObject
    fun videos(rows: JsonElement?) = rows.objects.mapNotNull {
        val place = (places?.get(it["id"].text) as? JsonArray)?.firstOrNull().number
        opening("tubehaus", it["id"].text, it["title"].text, it["authorId"].text, it["author"].text, it["len"].number, it["published"].number?.times(1_000), it["at"].number?.times(1_000), place?.times(1_000))
    }
    val lists = (json["playlists"] as? JsonObject)?.values.orEmpty().mapNotNull { it as? JsonObject }.filter { !it["music"].yes }
    val shelves = mapOf(Shelf.Saved to videos(json["wl"]), Shelf.Liked to videos(json["likes"]), Shelf.Disliked to json["dislikes"].texts.mapNotNull { opening("tubehaus", it) })
    return listed("tubehaus", lists.map { it["title"].text.orEmpty() to videos(it["items"]) }, now, shelves).copy(
        subscriptions = (json["subs"] as? JsonObject).orEmpty().mapNotNull { (id, about) -> (about as? JsonObject)?.let { subscription(id, it["name"].text, it["thumb"].text, now) } },
        history = videos(json["hist"]).distinctBy(Opening::id),
    )
}

fun subscription(link: String?, name: String?, picture: String?, now: Long) = channel(link.orEmpty())?.let { Subscription(it, name.orEmpty(), now, picture = picture) }

fun playlist(link: String?, name: String?, channel: String?, count: Long?, picture: String?, now: Long) = PLAYLIST.matchEntire(link.orEmpty())?.let {
    KeptPlaylist(it.groupValues[1], name.orEmpty(), channel, count?.takeIf { it > 0 }?.let { if (it == 1L) "1 video" else "$it videos" }, picture, now)
}

/** Null without the ID of a [video]. All else may be missing. [seconds] is its length, all other numbers are milliseconds. */
fun opening(
    source: String, video: String?, title: String? = null, channelLink: String? = null, name: String? = null, seconds: Long? = null,
    published: Long? = null, opened: Long? = null, place: Long? = null, done: Boolean = false, short: Boolean = false,
): Opening? {
    if (video == null || !VIDEO.matches(video)) return null
    val length = maxOf(seconds ?: 0, 0)
    val left = maxOf(place ?: 0, 0)
    return Opening(
        "$source:$video:${(opened ?: 0) / 1_000}", video, title.orEmpty(), channel(channelLink.orEmpty()).orEmpty(), name.orEmpty(), length, picture(video),
        published?.takeIf { it > 0 }, maxOf(opened ?: 0, UNDATED), left, watched = done || watched(left, length), short = short,
    )
}

/** For a history that starts with the oldest and tells no times: its rows count up from 1970. */
fun List<Opening>.undated() = distinctBy(Opening::video).mapIndexed { index, it -> it.copy(opened = UNDATED + index) }

/** As the rows of a [list], since they were opened or else [now]. */
fun List<Opening>.on(list: String, now: Long) = distinctBy(Opening::video).mapIndexed { index, it ->
    it.kept().copy(list = list, since = if (it.opened > UNDATED) it.opened else now, position = index.toLong())
}

/** The [playlists] of a [source] that knows their names. Those of the same name become 1, and empty ones are left out. [shelves] are lists that Remora has too. */
fun listed(source: String, playlists: List<Pair<String, List<Opening>>>, now: Long, shelves: Map<Shelf, List<Opening>> = emptyMap()): Stock {
    val lists = playlists.filter { it.second.isNotEmpty() }.groupBy({ (name) -> OwnList("$source:$name", name, now) }) { it.second }
    return Stock(lists = lists.keys.toList(), kept = lists.flatMap { (list, videos) -> videos.flatten().on(list.id, now) } + shelves.flatMap { (shelf, videos) -> videos.on(shelf.name, now) })
}

val JsonElement?.objects get() = (this as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
val JsonElement?.texts get() = (this as? JsonArray).orEmpty().mapNotNull { it.text }
val JsonElement?.yes get() = text == "true"
val JsonElement?.number get() = text?.toDoubleOrNull()?.toLong()

/** When a video was opened, if nothing tells it. */
private const val UNDATED = 1L
private val FREETUBE = listOf("_id", "playlistName", "videoId")
private val LIBRETUBE = listOf("localPlaylists", "localSubscriptions", "playlistBookmarks", "playlists", "watchHistory", "watchPositions")
private val PLAYLIST = Regex("""(?:https://www\.youtube\.com/playlist\?list=)?([\w-]+)""")
private val FEED = Regex("""youtube\.com/feeds/videos\.xml\?channel_id=(UC[\w-]{22})""")
