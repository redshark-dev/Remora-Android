package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.upstream.DefaultAllocator

/** A player with a picture of its own. Besides the one that is open, those beside it wait with the Short a swipe leads to. */
@OptIn(UnstableApi::class)
class Scene(val name: String, val player: ExoPlayer, private val failed: (Scene) -> Unit) : AnalyticsListener {
    /** The Short that waits here, `null` while this is the one that is open. */
    var waiting by mutableStateOf<String?>(null)

    /** Whether the player has drawn a picture of the video it has. */
    var framed by mutableStateOf(false)
    var format by mutableStateOf<Format?>(null)
        private set
    private var reported by mutableStateOf(VideoSize.UNKNOWN)

    // Until its first picture the player may still report the size of the video before.
    val size get() = if (framed) reported else VideoSize.UNKNOWN
    val ratio get() = size.run { if (this == VideoSize.UNKNOWN) null else width * pixelWidthHeightRatio / height }

    init {
        player.addAnalyticsListener(this)
    }

    fun clear() {
        player.stop()
        player.clearMediaItems()
        framed = false
        waiting = null
    }

    override fun onRenderedFirstFrame(time: EventTime, output: Any, at: Long) {
        framed = true
    }

    override fun onVideoSizeChanged(time: EventTime, size: VideoSize) {
        // Unknown for a moment when a refused stream is loaded again.
        if (size != VideoSize.UNKNOWN) reported = size
    }

    override fun onVideoInputFormatChanged(time: EventTime, format: Format, reuse: DecoderReuseEvaluation?) {
        this.format = format
    }

    override fun onPlayerError(time: EventTime, error: PlaybackException) {
        if (waiting != null) failed(this)
    }
}

/** What waits beside the [open] player loads no more than its beginning. */
@OptIn(UnstableApi::class)
class Loading : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    DEFAULT_MIN_BUFFER_MS,
    LEAST_BUFFER_MS,
    DEFAULT_MAX_BUFFER_MS,
    DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
    DEFAULT_TARGET_BUFFER_BYTES,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS_FOR_LOCAL_PLAYBACK,
    BACK_BUFFER_MS,
    true,
) {
    @Volatile
    var open = ""

    override fun shouldContinueLoading(now: LoadControl.Parameters) =
        (now.playerId.name == open || now.bufferedDurationUs < BEGINNING_US) && super.shouldContinueLoading(now)

    private companion object {
        const val BACK_BUFFER_MS = 30_000

        // Media3 takes a manifest without an address for a local file and would load only once 1 s is left.
        const val LEAST_BUFFER_MS = 15_000
    }
}
