package io.github.redshark_dev.remora

import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkRequest
import io.github.redshark_dev.remora.youtube.thumbnail
import java.net.HttpURLConnection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalCoilApi::class)
class ImageClientTest {
    private val asked = mutableListOf<String>()

    private fun answer(address: String, vararg there: String) = runBlocking {
        asked.clear()
        val client = ImageClient { url ->
            asked += "$url"
            object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if ("$url" in there) 200 else 404
                override fun getInputStream() = byteArrayOf(1).inputStream()
            }
        }
        client.executeRequest(NetworkRequest(address)) { it.code }
    }

    @Test
    fun `a video without the sharp picture shows the one every video has`() {
        val sharp = thumbnail("a")
        val old = "https://i.ytimg.com/vi/a/hqdefault.jpg"
        assertEquals(200, answer(sharp, old))
        assertEquals(listOf(sharp, old), asked)
        assertEquals(200, answer(sharp, sharp, old))
        assertEquals(listOf(sharp), asked)
        assertEquals(404, answer("https://yt3.ggpht.com/a"))
        assertEquals(1, asked.size)
    }
}
