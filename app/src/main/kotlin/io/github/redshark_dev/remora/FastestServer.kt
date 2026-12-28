package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import io.github.redshark_dev.remora.youtube.Video

@OptIn(UnstableApi::class)
class FastestServer(private val streams: DataSource.Factory, private val video: Video) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var opened: Opened? = null

    private class Opened(val source: DataSource, val length: Long)

    override fun addTransferListener(listener: TransferListener) {
        listeners += listener
    }

    override fun open(spec: DataSpec): Long {
        val answer = video.open(spec.uri.host!!, { it.source.close() }) { server ->
            val source = streams.createDataSource()
            listeners.forEach(source::addTransferListener)
            try {
                Opened(source, source.open(spec.withUri(spec.uri.buildUpon().authority(server).build())))
            } catch (e: Exception) {
                source.close()
                throw e
            }
        }
        opened = answer
        return answer.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = opened?.source?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri() = opened?.source?.uri

    override fun getResponseHeaders() = opened?.source?.responseHeaders.orEmpty()

    override fun close() {
        opened?.source?.close()
        opened = null
    }
}
