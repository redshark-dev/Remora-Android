package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.YouTube
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection

/** [answer] gets the address and the body of each request. */
fun youtube(answer: (String) -> String) = YouTube { url ->
    object : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getOutputStream() = body
        override fun getResponseCode() = 200
        override fun getInputStream() = answer("$url $body").byteInputStream()
    }
}
