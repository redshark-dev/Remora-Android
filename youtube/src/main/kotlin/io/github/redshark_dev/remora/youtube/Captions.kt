package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable

/** The captions of a video in 1 [language], a code like `de-AT`. The [address] ends after some hours. */
@Serializable
class Track(val id: String, val name: String, val language: String, val automatic: Boolean, internal val address: String)

/** Both ends in ms. Only automatic captions tell when each of the [words] starts. */
@Serializable
data class Line(val from: Long, val until: Long, val text: String, val words: List<Word> = emptyList()) {
    /** [at] is its place in the text. */
    @Serializable
    data class Word(val at: Int, val from: Long)
}

/** The lines of several tracks by the ID of each. */
fun written(captions: Map<String, List<Line>>) = json.encodeToString(captions)

/** What [written] made. */
fun captionsIn(text: String) = json.decodeFromString<Map<String, List<Line>>>(text)

/** Automatic captions put events with only a line break between their lines. */
internal fun linesIn(response: String) = json.decodeFromString<Timed>(response).events.mapNotNull { event ->
    val blank = { it: Char -> it.isWhitespace() || it == '\u200B' }
    val whole = event.segs.joinToString("") { it.utf8 }
    val text = whole.trim(blank)
    if (text.isEmpty()) return@mapNotNull null
    val starts = event.segs.runningFold(-whole.indexOfFirst { !blank(it) }) { at, it -> at + it.utf8.length }
    val words = if (event.segs.size == 1) emptyList() else event.segs.zip(starts) { it, at -> Line.Word(at, event.tStartMs + it.tOffsetMs) }
    Line(event.tStartMs, event.tStartMs + event.dDurationMs, text, words)
}

@Serializable
private class Timed(val events: List<Event> = emptyList()) {
    @Serializable
    class Event(val tStartMs: Long = 0, val dDurationMs: Long = 0, val segs: List<Seg> = emptyList())

    @Serializable
    class Seg(val utf8: String = "", val tOffsetMs: Long = 0)
}

@Serializable
internal class Captions(val playerCaptionsTracklistRenderer: Tracks? = null) {
    @Serializable
    class Tracks(
        private val captionTracks: List<Entry> = emptyList(),
        private val audioTracks: List<Audio> = emptyList(),
        private val defaultAudioTrackIndex: Int = 0,
    ) {
        val tracks get() = captionTracks.map { Track(it.vssId, "${it.name}".removeSuffix(" (auto-generated)"), it.languageCode, it.automatic, it.baseUrl) }

        /** The one spoken in the video. YouTube only tells it through the tracks. */
        val language get() = (captionTracks.find { it.automatic } ?: audioTracks.getOrNull(defaultAudioTrackIndex)?.defaultCaptionTrackIndex?.let(captionTracks::getOrNull))?.languageCode
    }

    @Serializable
    class Entry(val baseUrl: String, val name: Text, val vssId: String, val languageCode: String, private val kind: String? = null) {
        val automatic get() = kind == "asr"
    }

    @Serializable
    class Audio(val defaultCaptionTrackIndex: Int? = null)
}
