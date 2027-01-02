package io.github.redshark_dev.remora.youtube

import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val FORBIDDEN = 403
private const val PARTIAL = 206

/** Also a refused visitor gets the first 60 to 75 s, so shorter videos prove nothing. */
private const val PROOF_S = 120

/** [passing] if it says nothing about the video, so another one would fare no better. */
open class Unplayable(reason: String, val passing: Boolean = false) : Exception(reason)

/** [video] has no streams yet. They come at [start], in milliseconds since 1970, if YouTube tells it. */
class NotStarted(val video: Video, val start: Long?, reason: String) : Unplayable(reason)

/** Reached, but without the answer asked for. */
class Refused(reason: String, val code: Int) : IOException(reason) {
    val throttled get() = code == 429
}

/** What still runs or has just ended. Its places are not those of the video YouTube makes of it. */
class Stream(val live: Boolean, val seekable: Boolean)

class Video internal constructor(
    val title: String,
    val author: String,
    val channel: String,
    val seconds: Long,
    val short: Boolean,
    val thumbnail: String?,
    val storyboard: Storyboard?,
    val captions: List<Track>,
    val language: String?,
    val dash: String,
    /** Bits per second of each stream in [dash]. */
    val rates: Map<String, Int>,
    /** Empty if YouTube names none. */
    val sounds: List<Sound>,
    val hls: String?,
    val overHls: Boolean,
    internal val visitor: String,
    private val servers: List<String>,
    internal val formats: List<Format>,
    internal val youtube: YouTube,
    internal val id: String,
    /** Null once YouTube has files of it. */
    val stream: Stream? = null,
    /** The quality of the files it plays from, null if it streams. */
    val copy: Int? = null,
) {
    private val streams = formats.map { it.url!! }
    private val fastest = AtomicReference<String>()
    private val turn = ReentrantLock()

    /** Its streams take the place of these once YouTube refused them. */
    @Volatile
    private var successor: Video? = null
    private var hopeless: Refused? = null

    /** Finds out in advance whether YouTube serves the end, unless its visitor is known to be good. A copy has no streams to serve. Blocks. */
    fun check() = renewing {
        if (overHls) return@renewing
        val now = successor ?: this
        if (streams.isNotEmpty() && seconds >= PROOF_S && !youtube.trusts(now.visitor) && !youtube.serves(now)) renew(now)
    }

    /**
     * Opens the stream of this [address]. If that is refused with 403, the video goes on with the streams of another
     * answer. [open] releases what it began when it fails or is interrupted. Blocks.
     */
    fun <T> open(address: String, close: (T) -> Unit, open: (String) -> T): T {
        val now = successor ?: this
        return try {
            now.ask(translated(address, now), close, open)
        } catch (e: Refused) {
            if (e.code != FORBIDDEN) throw e
            val next = renewing { successor.takeIf { it !== now && it != null } ?: renew(now) }
            next.ask(translated(address, next), close, open)
        }
    }

    private fun renew(refused: Video): Video {
        hopeless?.let { throw it }
        try {
            return youtube.renewed(id, refused).also { successor = it }
        } catch (e: Refused) {
            hopeless = e
            throw e
        }
    }

    private fun <T> renewing(block: () -> T): T {
        turn.lockInterruptibly()
        try {
            return block()
        } finally {
            turn.unlock()
        }
    }

    private fun translated(address: String, to: Video): String {
        if (to === this) return address
        val stream = to.streams.find { streamOf(it) == streamOf(address) } ?: return address
        return stream.on(to.servers.getOrElse(servers.indexOf(URI(address).host)) { to.servers.first() })
    }

    internal fun <T> askEnd(ask: (String, Long) -> T): T? {
        val stream = streams.first()
        val length = queryOf(stream)["clen"]?.toLong() ?: return null
        return ask(stream, {}) { ask(it, length - 1) }
    }

    private fun <T> ask(address: String, close: (T) -> Unit, open: (String) -> T) = race(URI(address).host, close) { open(address.on(it)) }

    /**
     * Asks all servers at once until one has answered, then only that one. It trades places with the assigned one, so
     * every server stays reachable as a fallback.
     */
    private fun <T> race(host: String, close: (T) -> Unit, open: (String) -> T): T {
        if (host !in servers) return open(host)
        val known = fastest.get()
        if (known != null) {
            return open(
                when (host) {
                    servers.first() -> known
                    known -> servers.first()
                    else -> host
                },
            )
        }
        val first = CompletableFuture<T>()
        val failures = ConcurrentLinkedQueue<Exception>()
        val left = AtomicInteger(servers.size)
        val requests = servers.map { server ->
            thread(isDaemon = true) {
                try {
                    val answer = open(server)
                    fastest.compareAndSet(null, server)
                    if (!first.complete(answer)) close(answer)
                } catch (e: Exception) {
                    failures += e
                    if (left.decrementAndGet() == 0) first.completeExceptionally(failures.find { it is Refused && it.code == FORBIDDEN } ?: failures.first())
                }
            }
        }
        try {
            return first.get()
        } catch (e: ExecutionException) {
            throw e.cause!!
        } catch (_: InterruptedException) {
            if (!first.cancel(false) && !first.isCompletedExceptionally) close(first.get())
            throw InterruptedIOException()
        } finally {
            requests.forEach(Thread::interrupt)
        }
    }
}

/** Outlives the app. */
interface Memory {
    /** One that YouTube served a video to its end. */
    var visitor: String?
}

/** All calls block. */
class YouTube(
    private val limit: Long = LIMIT_MS,
    private val country: () -> String = { "US" },
    private val memory: Memory = object : Memory {
        override var visitor: String? = null
    },
    /** The language that goes before the original, if there is one. */
    internal val dubbed: () -> Locale? = { null },
    /** Whether a search gives the titles in English instead of the ones the channels gave. */
    private val translated: () -> Boolean = { false },
    /** Goes before the title in the answers that YouTube only gives with translated ones. */
    private val original: (String) -> String? = { null },
    private val connect: (URL) -> URLConnection = URL::openConnection,
) {
    private var visitor: String? = null

    /** YouTube refused the direct streams to several visitors in a row, so videos play over HLS until the app restarts. */
    @Volatile
    var refusing = false
        private set

    /** YouTube answers requests without a visitor with a bot check. */
    @Synchronized
    fun visitor() = visitor ?: (memory.visitor ?: visitorIn(post("visitor_id", null))).also { visitor = it }

    /** Leaves an open connection to YouTube for the first video, which asking for a visitor does as well. */
    fun warmUp() {
        if (memory.visitor == null) visitor() else connectTo(listOf("www.youtube.com"))
    }

    @Synchronized
    internal fun trusts(visitor: String) = memory.visitor == visitor

    @Synchronized
    private fun trust(visitor: String) {
        if (visitor == this.visitor) memory.visitor = visitor
    }

    @Synchronized
    private fun forget(visitor: String) {
        if (visitor != this.visitor) return
        this.visitor = null
        memory.visitor = null
    }

    fun video(copy: Copy) = copy.run {
        Video(title, author, channel, seconds, short, thumbnail, storyboard, captions, language, dash, emptyMap(), emptyList(), null, false, "", emptyList(), emptyList(), this@YouTube, id, copy = quality)
    }

    fun video(id: String): Video {
        val visitor = visitor()
        try {
            val answer = post("player", visitor) {
                put("videoId", id)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }
            return videoIn(answer, id, visitor, this, ::connectTo)
        } catch (e: Refused) {
            if (e.code in 400..499) forget(visitor)
            throw e
        } catch (e: Unplayable) {
            if (e.passing) forget(visitor)
            throw e
        }
    }

    /** Asks for the last byte. YouTube refuses it to some visitors, with new addresses too. */
    internal fun serves(video: Video): Boolean {
        try {
            video.askEnd { url, last -> answer(url, PARTIAL) { setRequestProperty("Range", "bytes=$last-$last") } } ?: return true
        } catch (e: Refused) {
            if (e.code == FORBIDDEN) return false
            throw e
        }
        if (video.seconds >= PROOF_S) trust(video.visitor)
        return true
    }

    /** Addresses also grow old or belong to another network, so a good visitor gets new ones before it is given up. */
    internal fun renewed(id: String, refused: Video): Video {
        if (!trusts(refused.visitor)) forget(refused.visitor)
        for (i in 1..RENEWALS) {
            val next = video(id)
            if (next.overHls) break
            if (serves(next)) return next
            forget(next.visitor)
        }
        refusing = true
        throw Refused("YouTube refused $RENEWALS visitors in a row", FORBIDDEN)
    }

    fun about(id: String) = aboutIn(post("next", null, ABOUT_FIELDS, WEB) { put("videoId", id) }).run { copy(related = related.named()) }

    fun facts(id: String) = factsIn(post("player", null, FACTS_FIELDS, WEB) { put("videoId", id) })

    /** The one its channel gave it. Null if the video is gone. Without a player elsewhere only the facts tell it. */
    fun title(id: String) = try {
        json.parseToJsonElement(answer("https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=$id")).text("title")
    } catch (e: Refused) {
        when (e.code) {
            401 -> facts(id)?.title
            400, 403, 404 -> null
            else -> throw e
        }
    }

    /** Those of [about] without the rest of it. */
    fun related(id: String) = relatedIn(json.parseToJsonElement(post("next", null, RELATED_FIELDS, WEB) { put("videoId", id) })).named().items

    fun moreRelated(token: String) = moreRelatedIn(post("next", null, MORE_RELATED_FIELDS, WEB) { put("continuation", token) }).named()

    /** Those of a video, or the replies to one of them. */
    fun comments(token: String) = commentsIn(post("next", null, COMMENTS_FIELDS, WEB) { put("continuation", token) })

    /** About 50 messages before and after [millis], or those that follow a page. */
    fun chat(token: String, millis: Long? = null) = chatIn(
        post("live_chat/get_live_chat_replay", null, CHAT_FIELDS, WEB) {
            put("continuation", token)
            if (millis != null) putJsonObject("currentPlayerState") { put("playerOffsetMs", millis.toString()) }
        },
    )

    /** The newest messages, or those since the last answer. Once the stream has ended YouTube sends an empty answer. */
    fun liveChat(token: String): Chat {
        val response = post("live_chat/get_live_chat", null, CHAT_FIELDS, WEB) { put("continuation", token) }
        return if (response.trim() == "{}") Chat(Batch(emptyList(), null), null, emptySet(), null) else chatIn(response)
    }

    /** YouTube keeps this number to itself, so Return YouTube Dislike estimates it. */
    fun dislikes(id: String) = dislikesIn(answer("https://returnyoutubedislikeapi.com/votes?videoId=$id"))

    /** Of the given categories. SponsorBlock answers 404 if it knows none, and leaves out highlights and chapters unless their types are named. */
    fun parts(id: String, categories: List<String>): List<Part> {
        fun listed(names: List<String>) = URLEncoder.encode(names.joinToString(",", "[", "]") { "\"$it\"" }, "UTF-8")
        return try {
            partsIn(answer("https://sponsor.ajay.app/api/skipSegments/${hashStart(id)}?categories=${listed(categories)}&actionTypes=${listed(listOf("skip", "poi", "chapter"))}"), id)
        } catch (e: Refused) {
            if (e.code == 404) emptyList() else throw e
        }
    }

    /** Of the video [id]. An old address is refused, so its video names a new one. */
    fun lines(id: String, track: Track): List<Line> {
        fun ask(track: Track) = linesIn(answer("${track.address}&fmt=json3"))
        return try {
            ask(track)
        } catch (e: Refused) {
            if (e.throttled) throw e
            ask(video(id).captions.find { it.id == track.id } ?: throw e)
        }
    }

    /** The only English that YouTube translates no title into, and only in a search. */
    private val searched get() = if (translated()) "en" else "en-IN"

    fun search(query: String) = searchPageIn(
        post("search", null, language = searched) {
            put("query", query)
            put("params", VIDEOS_ONLY)
        },
    )

    fun moreResults(token: String) = searchPageIn(post("search", null, language = searched) { put("continuation", token) })

    fun uploads(channel: String) = uploadsIn(answer("https://www.youtube.com/feeds/videos.xml?channel_id=$channel"))

    fun channel(id: String) = channelIn(
        post("browse", null, CHANNEL_FIELDS, WEB) {
            put("browseId", id)
            put("params", VIDEOS_TAB)
        },
    )

    fun channelPage(id: String): ChannelPage {
        val page = channelPageIn(browse(id, VIDEOS_TAB)).run { copy(videos = videos.named()) }
        val first = page.orders.firstOrNull() ?: return page
        return if (first.sort == Sort.Live) page.copy(videos = channelVideos(id, first)) else page
    }

    fun channelVideos(id: String, order: Order) =
        order.token?.let(::moreOfChannel) ?: channelVideosIn(browse(id, if (order.sort == Sort.Live) LIVE_TAB else VIDEOS_TAB)).named()

    /** Some addresses only lead to another one of the same channel. */
    fun channelAt(address: String): String? {
        fun ask(address: String) = json.parseToJsonElement(
            post("navigation/resolve_url", null, "endpoint(browseEndpoint.browseId,urlEndpoint.url)", WEB) { put("url", address) },
        )
        val first = ask(address)
        val forwarded = first.find("urlEndpoint")?.text("url")?.takeIf(::mayLeadToChannel)
        return (forwarded?.let(::ask) ?: first).find("browseEndpoint")?.text("browseId")?.takeIf { it.startsWith("UC") }
    }

    fun channelShorts(id: String) = channelVideosIn(browse(id, SHORTS_TAB)).named()

    fun searchChannel(id: String, query: String) = channelVideosIn(browse(id, SEARCH_TAB, query)).named()

    fun moreOfChannel(token: String) = channelVideosIn(more(token, CHANNEL_PAGE_FIELDS)).named()

    fun channelLists(id: String, kind: Kind) = playlistsIn(browse(id, kind.tab, fields = LISTS_FIELDS))

    fun moreLists(token: String) = playlistsIn(more(token, LISTS_FIELDS))

    fun playlist(id: String) = playlistPageIn(post("browse", null, PLAYLIST_FIELDS, WEB) { put("browseId", "VL$id") }).run { copy(videos = videos.named()) }

    fun moreOfPlaylist(token: String) = playlistVideosIn(more(token, PLAYLIST_FIELDS)).named()

    fun channelPosts(id: String) = postsIn(browse(id, POSTS_TAB, fields = POSTS_FIELDS)).run { Batch(items.map { it.named() }, next) }

    fun morePosts(token: String) = postsIn(more(token, POSTS_FIELDS)).run { Batch(items.map { it.named() }, next) }

    fun post(id: String): PostPage? {
        val page = json.parseToJsonElement(post("navigation/resolve_url", null, "endpoint.browseEndpoint.params", WEB) { put("url", "https://www.youtube.com/post/$id") })
            .find("browseEndpoint")?.text("params") ?: return null
        return postPageIn(browse("FEpost_detail", page, fields = POST_FIELDS), page)?.run { PostPage(owner, post.named()) }
    }

    /** Those of a post, or the replies to one of them. */
    fun postComments(token: String) = commentsIn(more(token, COMMENTS_FIELDS))

    fun topOfPost(page: String) = json.parseToJsonElement(browse("FEpost_detail", page, fields = POST_COMMENTS_FIELDS)).next
        ?: throw SerializationException("The post holds no comments")

    /** Only the page of its [top] comments leads there. */
    fun newestOfPost(top: String) = ordersIn(json.parseToJsonElement(more(top, POST_ORDERS_FIELDS))).getOrNull(1)
        ?: throw SerializationException("The comments have no order")

    fun channelInfo(token: String) = channelInfoIn(more(token, CHANNEL_INFO_FIELDS))

    private fun SearchResult.named() = original(id)?.let { copy(title = it) } ?: this

    private fun Batch<SearchResult>.named() = Batch(items.map { it.named() }, next)

    private fun Post.named() = copy(video = video?.named())

    private fun browse(id: String, tab: String, query: String? = null, fields: String = CHANNEL_PAGE_FIELDS) = post("browse", null, fields, WEB) {
        put("browseId", id)
        put("params", tab)
        query?.let { put("query", it) }
    }

    private fun more(token: String, fields: String) = post("browse", null, fields, WEB) { put("continuation", token) }

    fun suggestions(text: String): List<String> {
        val query = URLEncoder.encode(text, Charsets.UTF_8)
        return suggestionsIn(answer("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=en&gl=${country()}&oe=utf-8&q=$query"))
    }

    /** Only opens the connections, so the first request finds them ready. */
    private fun connectTo(servers: List<String>) = servers.forEach { server ->
        thread(isDaemon = true) {
            try {
                val connection = connect(URI("https://$server/generate_204").toURL()) as HttpURLConnection
                connection.connectTimeout = SERVER_TIMEOUT_MS
                connection.readTimeout = SERVER_TIMEOUT_MS
                connection.responseCode
                connection.disconnect()
            } catch (_: IOException) {
            }
        }
    }

    private fun post(
        endpoint: String,
        visitor: String?,
        fields: String? = null,
        client: Client = VISION,
        language: String = "en",
        body: JsonObjectBuilder.() -> Unit = {},
    ): String {
        val request = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", client.name)
                    put("clientVersion", client.version)
                    put("hl", language)
                    put("gl", country())
                    client.device.forEach { (key, value) -> put(key, value) }
                    visitor?.let { put("visitorData", it) }
                }
            }
            body()
        }
        return answer("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false") {
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-YouTube-Client-Name", client.number)
            setRequestProperty("X-YouTube-Client-Version", client.version)
            visitor?.let { setRequestProperty("X-Goog-Visitor-Id", it) }
            fields?.let { setRequestProperty("X-Goog-FieldMask", it) }
            outputStream.use { it.write(request.toString().toByteArray()) }
        }
    }

    /** A connection waits for the start of an answer as long as it takes, so the limit stands outside of it. */
    private fun answer(url: String, expected: Int = 200, send: HttpURLConnection.() -> Unit = {}): String {
        val connection = connect(URI(url).toURL()) as HttpURLConnection
        val answer = FutureTask {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.send()
            if (connection.responseCode != expected) throw Refused("${connection.url.path} answered ${connection.responseCode}", connection.responseCode)
            connection.inputStream.use { it.readBytes().decodeToString() }
        }
        thread(isDaemon = true, block = answer::run)
        try {
            return answer.get(limit, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw e.cause!!
        } catch (_: TimeoutException) {
            throw IOException("${connection.url.path} did not answer in time")
        } finally {
            connection.disconnect()
        }
    }

    private class Client(val number: String, val name: String, val version: String, val device: Map<String, String> = emptyMap())

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

        private const val TIMEOUT_MS = 10_000
        private const val LIMIT_MS = 30_000L
        private const val SERVER_TIMEOUT_MS = 3_000
        private const val RENEWALS = 3

        // The search filter "Type: Video", a protobuf in Base64.
        private const val VIDEOS_ONLY = "EgIQAQ=="

        // The tabs of a channel, each a protobuf in Base64.
        private const val VIDEOS_TAB = "EgZ2aWRlb3PyBgQKAjoA"
        private const val SHORTS_TAB = "EgZzaG9ydHPyBgUKA5oBAA=="
        private const val LIVE_TAB = "EgdzdHJlYW1z8gYECgJ6AA=="
        private const val POSTS_TAB = "EgVwb3N0c_IGBAoCSgA="
        private const val SEARCH_TAB = "EgZzZWFyY2jyBgQKAloA"

        // The one client whose stream URLs need neither a token nor a signature. Values from Flow's
        // YouTubeClient.kt at e3c0725; other versions get fewer formats.
        private val VISION = Client(
            "101",
            "VISIONOS",
            "1.02",
            mapOf("osName" to "visionOS", "osVersion" to "26.5.23O471", "deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1"),
        )
        private val WEB = Client("1", "WEB", "2.20261220.01.00", mapOf("utcOffsetMinutes" to "0"))
    }
}
