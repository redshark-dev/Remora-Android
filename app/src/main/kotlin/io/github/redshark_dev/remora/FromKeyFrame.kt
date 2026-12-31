package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/** Starts at the key frame before [place], in ms. Media3 itself goes to the exact place, as the key frames are only known once the first bytes are there. */
@OptIn(UnstableApi::class)
class FromKeyFrame(source: MediaSource, private val place: Long) : WrappingMediaSource(source) {
    override fun onChildSourceInfoRefreshed(newTimeline: Timeline) = refreshSourceInfo(newTimeline)

    override fun createPeriod(id: MediaPeriodId, allocator: Allocator, startPositionUs: Long) =
        KeyFramePeriod(super.createPeriod(id, allocator, startPositionUs), Util.msToUs(place))

    override fun releasePeriod(mediaPeriod: MediaPeriod) = super.releasePeriod((mediaPeriod as KeyFramePeriod).period)
}

@OptIn(UnstableApi::class)
class KeyFramePeriod(val period: MediaPeriod, private val place: Long) : MediaPeriod by period, MediaPeriod.Callback {
    private lateinit var callback: MediaPeriod.Callback
    private var waiting = false
    private var moved = C.TIME_UNSET

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        this.callback = callback
        period.prepare(this, positionUs)
    }

    override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this)

    override fun onContinueLoadingRequested(source: MediaPeriod) = callback.onContinueLoadingRequested(this)

    override fun selectTracks(
        selections: Array<ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        waiting = positionUs == place
        return period.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, positionUs)
    }

    /** The first call with the key frames known comes before the picture asks for its first part, so nothing is loaded twice. */
    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        waiting = waiting && loadingInfo.playbackPositionUs == place
        if (waiting) {
            val start = period.getAdjustedSeekPositionUs(place, SeekParameters.PREVIOUS_SYNC)
            if (start < place) {
                waiting = false
                moved = period.seekToUs(start)
            }
        }
        return period.continueLoading(loadingInfo)
    }

    override fun seekToUs(positionUs: Long): Long {
        waiting = false
        moved = C.TIME_UNSET
        return period.seekToUs(positionUs)
    }

    override fun readDiscontinuity(): Long {
        val own = period.readDiscontinuity()
        return if (moved == C.TIME_UNSET) own else moved.also { moved = C.TIME_UNSET }
    }
}
