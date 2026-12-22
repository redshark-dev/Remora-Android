package io.github.redshark_dev.remora

import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okio.Buffer

@OptIn(ExperimentalCoilApi::class)
class ImageClient(private val connect: (URL) -> URLConnection) : NetworkClient {
    // Its own threads: images that hang must not take the ones a search needs.
    private val threads = Dispatchers.IO.limitedParallelism(16)

    override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (NetworkResponse) -> T): T {
        val response = runInterruptible(threads) {
            val connection = connect(URI(request.url).toURL()) as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                val body = Buffer()
                if (connection.responseCode == 200) connection.inputStream.use(body::readFrom)
                NetworkResponse(connection.responseCode, body = NetworkResponseBody(body))
            } finally {
                connection.disconnect()
            }
        }
        return block(response)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000
    }
}
