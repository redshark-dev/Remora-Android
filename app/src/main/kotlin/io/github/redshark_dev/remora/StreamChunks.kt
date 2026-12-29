package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.dash.BaseUrlExclusionList
import androidx.media3.exoplayer.dash.DashChunkSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.PlayerEmsgHandler.PlayerTrackEmsgHandler
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.source.chunk.BundledChunkExtractor
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.CmcdConfiguration
import androidx.media3.exoplayer.upstream.LoaderErrorThrower

/** The default chunks, except that a track releases its server once it loads no more. Media3 itself only closes it after each part. */
@OptIn(UnstableApi::class)
class StreamChunks(private val server: () -> FastestServer, private val cached: (FastestServer) -> DataSource) : DashChunkSource.Factory {
    override fun createDashChunkSource(
        errors: LoaderErrorThrower,
        manifest: DashManifest,
        excluded: BaseUrlExclusionList,
        period: Int,
        adaptationSets: IntArray,
        selection: ExoTrackSelection,
        type: Int,
        elapsedRealtimeOffsetMs: Long,
        eventMessages: Boolean,
        captions: List<Format>,
        emsg: PlayerTrackEmsgHandler?,
        listener: TransferListener?,
        player: PlayerId,
        cmcd: CmcdConfiguration?,
    ): DashChunkSource {
        val server = server()
        val source = cached(server).also { if (listener != null) it.addTransferListener(listener) }
        return object : DefaultDashChunkSource(
            BundledChunkExtractor.Factory(), errors, manifest, excluded, period, adaptationSets, selection, type,
            source, elapsedRealtimeOffsetMs, 1, eventMessages, captions, emsg, player, cmcd,
        ) {
            override fun release() {
                super.release()
                server.release()
            }
        }
    }
}
