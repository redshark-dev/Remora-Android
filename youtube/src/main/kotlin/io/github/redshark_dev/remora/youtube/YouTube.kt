package io.github.redshark_dev.remora.youtube

import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.net.URLEncoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** [passing] if it says nothing about the video, so another one would fare no better. */
class Unplayable(reason: String, val passing: Boolean = false) : Exception(reason)

/** Reached, but without the answer asked for. */
class Refused(reason: String) : IOException(reason)

class Video(
    val title: String,
    val author: String,
    val channel: String,
    val seconds: Long,
    val short: Boolean,
    val thumbnail: String?,
    val storyboard: Storyboard?,
    val dash: String,
    private val servers: List<String>,
) {
    private val fastest = AtomicReference<String>()

    /**
     * Asks all servers at once until one has answered, then only that one. It trades places with the assigned one, so
     * every server stays reachable as a fallback. [open] releases what it began when it fails or is interrupted. Blocks.
     */
    fun <T> open(host: String, close: (T) -> Unit, open: (String) -> T): T {
        val known = fastest.get()
        if (known != null || host !in servers) {
            return open(
                when (host) {
                    servers.first() -> known ?: host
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
                    if (left.decrementAndGet() == 0) first.completeExceptionally(failures.first())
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

/** All calls block. */
class YouTube(private val limit: Long = LIMIT_MS, private val country: () -> String = { "US" }, private val connect: (URL) -> URLConnection = URL::openConnection) {
    private var visitor: String? = null

    /** YouTube answers requests without a visitor with a bot check. */
    @Synchronized
    fun visitor() = visitor ?: visitorIn(post("visitor_id", null)).also { visitor = it }

    /** YouTube refuses some visitors every stream past its beginning. Asking again does not help them, only another visitor does. */
    @Synchronized
    fun forgetVisitor() {
        visitor = null
    }

    fun video(id: String) = videoIn(
        post("player", visitor()) {
            put("videoId", id)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        },
        ::connectTo,
    )

    fun about(id: String) = aboutIn(post("next", null, ABOUT_FIELDS, WEB) { put("videoId", id) })

    /** Those of [about] without the rest of it. */
    fun related(id: String) = relatedIn(json.parseToJsonElement(post("next", null, RELATED_FIELDS, WEB) { put("videoId", id) })).items

    fun moreRelated(token: String) = moreRelatedIn(post("next", null, MORE_RELATED_FIELDS, WEB) { put("continuation", token) })

    /** YouTube keeps this number to itself, so Return YouTube Dislike estimates it. */
    fun dislikes(id: String) = dislikesIn(answer("https://returnyoutubedislikeapi.com/votes?videoId=$id"))

    fun search(query: String) = searchPageIn(
        post("search", null) {
            put("query", query)
            put("params", VIDEOS_ONLY)
        },
    )

    fun moreResults(token: String) = searchPageIn(post("search", null) { put("continuation", token) })

    fun uploads(channel: String) = uploadsIn(answer("https://www.youtube.com/feeds/videos.xml?channel_id=$channel"))

    fun channel(id: String) = channelIn(
        post("browse", null, CHANNEL_FIELDS, WEB) {
            put("browseId", id)
            put("params", VIDEOS_TAB)
        },
    )

    fun channelPage(id: String): ChannelPage {
        val page = channelPageIn(browse(id, VIDEOS_TAB))
        val first = page.orders.firstOrNull() ?: return page
        return if (first.sort == Sort.Live) page.copy(videos = channelVideos(id, first)) else page
    }

    fun channelVideos(id: String, order: Order) =
        order.token?.let(::moreOfChannel) ?: channelVideosIn(browse(id, if (order.sort == Sort.Live) LIVE_TAB else VIDEOS_TAB))

    fun channelAt(address: String) = json.parseToJsonElement(
        post("navigation/resolve_url", null, "endpoint.browseEndpoint.browseId", WEB) { put("url", address) },
    ).find("browseEndpoint")?.text("browseId")?.takeIf { it.startsWith("UC") }

    fun channelShorts(id: String) = channelVideosIn(browse(id, SHORTS_TAB))

    fun searchChannel(id: String, query: String) = channelVideosIn(browse(id, SEARCH_TAB, query))

    fun moreOfChannel(token: String) = channelVideosIn(more(token, CHANNEL_PAGE_FIELDS))

    fun channelLists(id: String, kind: Kind) = playlistsIn(browse(id, kind.tab, fields = LISTS_FIELDS))

    fun moreLists(token: String) = playlistsIn(more(token, LISTS_FIELDS))

    fun playlist(id: String) = playlistPageIn(post("browse", null, PLAYLIST_FIELDS, WEB) { put("browseId", "VL$id") })

    fun moreOfPlaylist(token: String) = playlistVideosIn(more(token, PLAYLIST_FIELDS))

    fun channelPosts(id: String) = postsIn(browse(id, POSTS_TAB, fields = POSTS_FIELDS))

    fun morePosts(token: String) = postsIn(more(token, POSTS_FIELDS))

    fun channelInfo(token: String) = channelInfoIn(more(token, CHANNEL_INFO_FIELDS))

    private fun browse(channel: String, tab: String, query: String? = null, fields: String = CHANNEL_PAGE_FIELDS) = post("browse", null, fields, WEB) {
        put("browseId", channel)
        put("params", tab)
        query?.let { put("query", it) }
    }

    private fun more(token: String, fields: String) = post("browse", null, fields, WEB) { put("continuation", token) }

    fun suggestions(text: String): List<String> {
        val query = URLEncoder.encode(text, Charsets.UTF_8)
        return suggestionsIn(answer("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=en&gl=${country()}&oe=utf-8&q=$query"))
    }

    /** Only opens the connections, so the player's first request finds them ready. */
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
        body: JsonObjectBuilder.() -> Unit = {},
    ): String {
        val request = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", client.name)
                    put("clientVersion", client.version)
                    put("hl", "en")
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
    private fun answer(url: String, send: HttpURLConnection.() -> Unit = {}): String {
        val connection = connect(URI(url).toURL()) as HttpURLConnection
        val answer = FutureTask {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.send()
            if (connection.responseCode != 200) throw Refused("${connection.url.path} answered ${connection.responseCode}")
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
        private val WEB = Client("1", "WEB", "2.20261220.01.00")
    }
}
