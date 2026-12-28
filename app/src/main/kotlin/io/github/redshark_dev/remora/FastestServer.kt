package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.TransferListener
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Video
import java.io.IOException

@OptIn(UnstableApi::class)
class FastestServer(private val streams: DataSource.Factory, private val video: Video) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var opened: Opened? = null

    private class Opened(val source: DataSource, val length: Long)

    override fun addTransferListener(listener: TransferListener) {
        listeners += listener
    }

    override fun open(spec: DataSpec): Long {
        val answer = try {
            video.open(spec.uri.toString(), { it.source.close() }) { url -> ask(spec.withUri(url.toUri())) }
        } catch (e: IOException) {
            throw if (e is Refused || e is HttpDataSourceException) e else HttpDataSourceException.createForIOException(e, spec, HttpDataSourceException.TYPE_OPEN)
        }
        opened = answer
        return answer.length
    }

    private fun ask(spec: DataSpec): Opened {
        val source = streams.createDataSource()
        listeners.forEach(source::addTransferListener)
        try {
            return Opened(source, source.open(spec))
        } catch (e: Exception) {
            source.close()
            throw if (e is InvalidResponseCodeException && e.responseCode == 403) Refused("A stream answered 403", 403) else e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = opened?.source?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri() = opened?.source?.uri

    override fun getResponseHeaders() = opened?.source?.responseHeaders.orEmpty()

    override fun close() {
        opened?.source?.close()
        opened = null
    }
}
