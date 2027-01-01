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
import io.github.redshark_dev.remora.youtube.Unplayable
import io.github.redshark_dev.remora.youtube.Video
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Loads the start of the Short that a swipe leads to. [control] is that of the [player], which takes over what has loaded. */
@OptIn(UnstableApi::class)
class NextShort(
    private val app: Remora,
    private val scope: CoroutineScope,
    private val player: ExoPlayer,
    private val control: LoadControl,
    private val limit: () -> Limit,
    private val busy: () -> Boolean,
    private val ask: suspend (String) -> Pair<Video, MediaSource>,
) : PreloadMediaSource.PreloadControl {
    private class Asked(val id: String, val since: Long, val answer: Deferred<Pair<Video, PreloadMediaSource>>)

    private var asked: Asked? = null
    private var taken: PreloadMediaSource? = null
    private val selector by lazy { DefaultTrackSelector(app, QualitySelection.Factory(limit)).apply { init({}, meter) } }
    private val meter = DefaultBandwidthMeter.getSingletonInstance(app)
    private val sources by lazy {
        val renderers = DefaultRendererCapabilitiesList.Factory(Renderers(app)).createRendererCapabilitiesList().rendererCapabilities
        PreloadMediaSource.Factory(DefaultMediaSourceFactory(app), this, selector, meter, renderers, control, player.playbackLooper)
    }

    suspend fun load(id: String?) {
        if (asked?.id != id) drop()
        if (id == null || asked != null) return
        val now = Asked(id, System.currentTimeMillis(), scope.async { ask(id).let { (video, source) -> video to sources.createMediaSource(source) } })
        asked = now
        try {
            val source = now.answer.await().second
            while (busy()) delay(LOOK_MS)
            selector.setParameters(player.trackSelectionParameters)
            if (asked === now) source.preload(0)
        } catch (_: IOException) {
            forget(now)
        } catch (_: Unplayable) {
            forget(now)
        }
    }

    /** What was asked for too early or failed is asked for anew, so its error shows. */
    suspend fun take(id: String): Pair<Video, MediaSource>? {
        val now = asked?.takeIf { it.id == id && System.currentTimeMillis() - it.since in 0..HOUR } ?: return null
        asked = null
        return now.answer.await().also { taken = it.second }
    }

    /** The player still holds what it took until it stops. */
    fun release() {
        taken?.releasePreloadMediaSource()
        taken = null
    }

    private fun forget(failed: Asked) {
        if (asked === failed) asked = null
    }

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private fun drop() {
        val answer = asked?.answer ?: return
        asked = null
        answer.cancel()
        if (!answer.isCancelled) answer.getCompleted().second.releasePreloadMediaSource()
    }

    override fun onSourcePrepared(source: PreloadMediaSource) = true

    override fun onTracksSelected(source: PreloadMediaSource) = true

    override fun onContinueLoadingRequested(source: PreloadMediaSource, buffered: Long) = buffered < START_US

    override fun onUsedByPlayer(source: PreloadMediaSource) = Unit

    override fun onPreloadError(error: PreloadException, source: PreloadMediaSource) {
        scope.launch { if (asked?.answer?.run { isCompleted && await().second === source } == true) drop() }
    }

    private companion object {
        const val START_US = 5_000_000L
        const val LOOK_MS = 250L
    }
}
