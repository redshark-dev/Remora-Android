package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.chunk.Chunk
import androidx.media3.exoplayer.source.chunk.MediaChunk
import androidx.media3.exoplayer.source.chunk.MediaChunkIterator
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.google.common.collect.ImmutableList

/** Media3 drops the names of the streams of HLS, so there the label names the video. */
fun pictureOf(format: Format) = picture(format.id ?: format.label, format.width, format.height)

/** One of the [group] that the phone can play. */
class Stream(val group: Tracks.Group, val index: Int) {
    val format get() = group.getTrackFormat(index)
    val quality = pictureOf(format).quality
}

/** Those of the picture. */
fun Tracks.streams() = groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group -> (0 until group.length).filter(group::isTrackSupported).map { Stream(group, it) } }

/** Follows the [limit] while the video plays. Parameters of the player would load it anew with each change and stop the picture. */
@OptIn(UnstableApi::class)
class QualitySelection(
    group: TrackGroup,
    tracks: IntArray,
    type: Int,
    meter: BandwidthMeter,
    checkpoints: List<AdaptationCheckpoint>,
    private val limit: () -> Limit,
) : AdaptiveTrackSelection(
    group, tracks, type, meter,
    DEFAULT_MIN_DURATION_FOR_QUALITY_INCREASE_MS.toLong(),
    DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS.toLong(),
    DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS.toLong(),
    DEFAULT_MAX_WIDTH_TO_DISCARD,
    DEFAULT_MAX_HEIGHT_TO_DISCARD,
    DEFAULT_BANDWIDTH_FRACTION,
    DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE,
    checkpoints,
    Clock.DEFAULT,
) {
    private val pictures = List(length()) { pictureOf(getFormat(it)) }
    private var known = limit()
    private var allowed = known.allowed(pictures)
    private var changed = false

    private fun look(): Boolean {
        val now = limit()
        if (now == known) return false
        known = now
        val before = allowed
        allowed = now.allowed(pictures)
        if (allowed == before) return false
        changed = true
        return true
    }

    override fun isTrackExcluded(index: Int, nowMs: Long) = pictures[index] !in allowed || super.isTrackExcluded(index, nowMs)

    override fun updateSelectedTrack(position: Long, buffered: Long, available: Long, queue: List<MediaChunk>, next: Array<MediaChunkIterator>) {
        look()
        super.updateSelectedTrack(position, if (changed) FREE_US else buffered, available, queue, next)
        changed = false
    }

    override fun evaluateQueueSize(position: Long, queue: List<MediaChunk>): Int {
        if (!look()) return super.evaluateQueueSize(position, queue)
        super.updateSelectedTrack(position, FREE_US, C.TIME_UNSET, queue, emptyArray())
        val best = pictures[selectedIndex]
        return queue.indexOfFirst { it.startTimeUs >= position + KEPT_US && known.drops(pictureOf(it.trackFormat), best) }.takeIf { it >= 0 } ?: queue.size
    }

    override fun shouldCancelChunkLoad(position: Long, loading: Chunk, queue: List<MediaChunk>): Boolean {
        val now = limit()
        if (now == known) return false
        val free = now.allowed(pictures)
        return free != allowed && now.drops(pictureOf(loading.trackFormat), free.maxBy { it.quality })
    }

    class Factory(private val limit: () -> Limit) : AdaptiveTrackSelection.Factory() {
        override fun createAdaptiveTrackSelection(group: TrackGroup, tracks: IntArray, type: Int, meter: BandwidthMeter, checkpoints: ImmutableList<AdaptationCheckpoint>) =
            if (group.type == C.TRACK_TYPE_VIDEO) QualitySelection(group, tracks, type, meter, checkpoints, limit)
            else super.createAdaptiveTrackSelection(group, tracks, type, meter, checkpoints)
    }

    private companion object {
        /** Between the buffer from which on Media3 allows a sharper picture and the one from which on it refuses a coarser one. */
        const val FREE_US = 15_000_000L

        /** Plays on while the first part of another quality loads. */
        const val KEPT_US = 2_000_000L
    }
}
