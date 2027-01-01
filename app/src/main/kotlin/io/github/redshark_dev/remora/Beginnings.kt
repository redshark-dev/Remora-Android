package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRendererCapabilitiesList
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.PreloadException
import androidx.media3.exoplayer.source.preload.PreloadMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

/** [control] is that of the [player], which takes over what has loaded. */
@OptIn(UnstableApi::class)
class Beginnings(private val app: Remora, private val player: ExoPlayer, private val control: LoadControl, limit: () -> Limit) : (MediaSource) -> Beginning<MediaSource> {
    private val meter = DefaultBandwidthMeter.getSingletonInstance(app)
    private val selector by lazy { DefaultTrackSelector(app, QualitySelection.Factory(limit)).apply { init({}, meter) } }
    private val renderers by lazy { DefaultRendererCapabilitiesList.Factory(Renderers(app)).createRendererCapabilitiesList().rendererCapabilities }

    override fun invoke(whole: MediaSource): Beginning<MediaSource> = object : Beginning<MediaSource>(), PreloadMediaSource.PreloadControl {
        override val source: PreloadMediaSource = PreloadMediaSource.Factory(DefaultMediaSourceFactory(app), this, selector, meter, renderers, control, player.playbackLooper).createMediaSource(whole)

        init {
            selector.setParameters(player.trackSelectionParameters)
            source.preload(0)
        }

        override fun release() = source.releasePreloadMediaSource()

        override fun onSourcePrepared(source: PreloadMediaSource) = true

        override fun onTracksSelected(source: PreloadMediaSource) = true

        override fun onContinueLoadingRequested(source: PreloadMediaSource, buffered: Long) = (buffered < START_US).also { if (!it) loaded.complete(true) }

        override fun onLoadedToTheEndOfSource(source: PreloadMediaSource) {
            loaded.complete(true)
        }

        override fun onUsedByPlayer(source: PreloadMediaSource) = Unit

        override fun onPreloadError(error: PreloadException, source: PreloadMediaSource) {
            loaded.complete(false)
        }
    }

    private companion object {
        const val START_US = 5_000_000L
    }
}
