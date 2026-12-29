package io.github.redshark_dev.remora

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.TransferListener
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Video
import java.io.IOException

/** Whoever creates it calls [release] in the end, because [close] can leave an answer open for the next part. */
@OptIn(UnstableApi::class)
class FastestServer(private val streams: DataSource.Factory, private val video: Video) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var spec = DataSpec(Uri.EMPTY)
    private val ahead = Ahead(AHEAD_BYTES) { position, length -> request(spec.buildUpon().setPosition(position).setLength(length).build()) }

    private class Opened(val source: DataSource, override val length: Long) : Answer {
        override fun read(buffer: ByteArray, offset: Int, length: Int) = source.read(buffer, offset, length)
        override fun close() = source.close()
    }

    override fun addTransferListener(listener: TransferListener) {
        listeners += listener
    }

    override fun open(spec: DataSpec): Long {
        this.spec = spec
        return ahead.open(spec.uri.toString(), spec.position, spec.length)
    }

    private fun request(spec: DataSpec) = try {
        video.open(spec.uri.toString(), Opened::close) { url -> ask(spec.withUri(url.toUri())) }
    } catch (e: IOException) {
        throw if (e is Refused || e is HttpDataSourceException) e else HttpDataSourceException.createForIOException(e, spec, HttpDataSourceException.TYPE_OPEN)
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

    override fun read(buffer: ByteArray, offset: Int, length: Int) = ahead.read(buffer, offset, length)

    override fun getUri() = (ahead.answer as Opened?)?.source?.uri

    override fun getResponseHeaders() = (ahead.answer as Opened?)?.source?.responseHeaders.orEmpty()

    override fun close() = ahead.pause()

    fun release() = ahead.close()

    private companion object {
        const val AHEAD_BYTES = 256L * 1024
    }
}
