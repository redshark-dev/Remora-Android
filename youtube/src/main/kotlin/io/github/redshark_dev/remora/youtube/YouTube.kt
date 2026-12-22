package io.github.redshark_dev.remora.youtube

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class Unplayable(reason: String) : Exception(reason)

class Video(val title: String, val author: String, val thumbnail: String?, val dash: String)

/** All calls block. */
class YouTube(private val connect: (URL) -> URLConnection = URL::openConnection) {
    private var visitor: String? = null

    /** YouTube answers requests without a visitor with a bot check. */
    @Synchronized
    fun visitor() = visitor ?: visitorIn(post("visitor_id", null)).also { visitor = it }

    /** YouTube may refuse a visitor's streams partway through a video; a new visitor is served again. */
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
        ::firstToAnswer,
    )

    private fun firstToAnswer(servers: List<String>): String {
        val first = CompletableFuture<String>()
        servers.forEach { server ->
            thread(isDaemon = true) {
                try {
                    val connection = connect(URI("https://$server/generate_204").toURL()) as HttpURLConnection
                    connection.connectTimeout = SERVER_TIMEOUT_MS
                    connection.readTimeout = SERVER_TIMEOUT_MS
                    connection.responseCode
                    connection.disconnect()
                    first.complete(server)
                } catch (_: IOException) {
                }
            }
        }
        return first.completeOnTimeout(servers.first(), SERVER_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS).get()
    }

    private fun post(
        endpoint: String,
        visitor: String?,
        body: JsonObjectBuilder.() -> Unit = {},
    ): String {
        val request = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    CLIENT.forEach { (key, value) -> put(key, value) }
                    visitor?.let { put("visitorData", it) }
                }
            }
            body()
        }
        val connection = connect(URI("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false").toURL()) as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("X-YouTube-Client-Name", "101")
            connection.setRequestProperty("X-YouTube-Client-Version", "1.02")
            visitor?.let { connection.setRequestProperty("X-Goog-Visitor-Id", it) }
            connection.outputStream.use { it.write(request.toString().toByteArray()) }
            if (connection.responseCode != 200) throw IOException("$endpoint answered ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

        private const val TIMEOUT_MS = 10_000
        private const val SERVER_TIMEOUT_MS = 3_000

        // The one client whose stream URLs need neither a token nor a signature. Values from Flow's
        // YouTubeClient.kt at e3c0725; other versions get fewer formats.
        private val CLIENT = mapOf(
            "clientName" to "VISIONOS",
            "clientVersion" to "1.02",
            "osName" to "visionOS",
            "osVersion" to "26.5.23O471",
            "deviceMake" to "Apple",
            "deviceModel" to "RealityDevice17,1",
            "hl" to "en",
            "gl" to "US",
        )
    }
}
