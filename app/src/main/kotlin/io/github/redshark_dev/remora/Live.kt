package io.github.redshark_dev.remora

import androidx.media3.common.C
import androidx.media3.common.Timeline

/** The player enters a stream at the start of a part, and those last up to 5 s. */
private const val NEAR_MS = 8_000L

/** In ms, 0 at live. The [offset] is how long ago what plays was sent, [usual] is how long ago it is at live. */
fun behind(offset: Long, usual: Long) = if (offset == C.TIME_UNSET || offset - usual < NEAR_MS) 0 else offset - usual

fun lag(behind: Long) = "−" + clock(behind)

val Playback.behind: Long
    get() {
        if (!live || player.currentTimeline.isEmpty) return 0
        val usual = player.currentTimeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).liveConfiguration ?: return 0
        return behind(player.currentLiveOffset, usual.targetOffsetMs)
    }

val Playback.seekable get() = video?.stream?.seekable != false

/** Where the line ends, negative while it is unknown. At live that is where the stream plays, for the player waits some seconds before its end. */
val Playback.length get() = if (live && player.duration > 0) player.currentPosition + behind else player.duration

/** At live there is nothing ahead. */
fun Playback.canSkip(side: Int) = seekable && (side < 0 || !live || behind > 0)

fun Playback.goLive() {
    player.seekToDefaultPosition()
    player.play()
}
