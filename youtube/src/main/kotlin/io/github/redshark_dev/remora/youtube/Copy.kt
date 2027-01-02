package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Everything about a video that is needed to play it without YouTube. Its [dash] names the [files] beside it. */
@Serializable
class Copy(
    val id: String,
    val title: String,
    val author: String,
    val channel: String,
    val seconds: Long,
    val short: Boolean,
    val thumbnail: String?,
    val storyboard: Storyboard?,
    val captions: List<Track>,
    val language: String?,
    val about: About,
    val quality: Int,
    val dash: String,
    val files: Map<String, Stream>,
) {
    val size get() = files.values.sumOf { it.size }

    /** Files with the same [name] hold the same bytes. The [address] grows old, so it is not kept. */
    @Serializable
    data class Stream(val name: String, val size: Long, @Transient val address: String = "")

    fun written() = json.encodeToString(this)

    companion object {
        const val PICTURE = "picture"
        const val SOUND = "sound"

        /** The quality of a copy without a picture. */
        const val SOUND_ONLY = 0

        /** What [written] made. */
        fun read(text: String) = json.decodeFromString<Copy>(text)
    }
}

/** In [quality] or the next lower one there is. */
fun Video.copy(quality: Int, about: About): Copy {
    val files = files(quality) ?: throw Unplayable("YouTube sent no stream this app can download")
    val names = files.entries.associate { it.value to it.key }
    return Copy(
        id, title, author, channel, seconds, short, thumbnail, storyboard, captions, language, about, files.quality,
        dash(id, files.values.toList(), seconds, sounds.usual(youtube.dubbed())) { "<BaseURL>${names[it]}</BaseURL>" },
        files.mapValues { (_, it) -> Copy.Stream(streamOf(it.url!!), it.size!!, it.url) },
    )
}

/** How many bytes a [copy] would have, and in which quality. */
fun Video.sizeOfCopy(quality: Int) = files(quality)?.let { files -> files.values.sumOf { it.size!! } to files.quality }

/** Of the pictures a [copy] can have, from the lowest on. */
val Video.copyQualities get() = formats.filter { it.size != null && it.width != null }.map(Format::quality).distinct().sorted()

private val Map<String, Format>.quality get() = this[Copy.PICTURE]?.quality ?: Copy.SOUND_ONLY

private fun Video.files(quality: Int): Map<String, Format>? {
    val (pictures, sounds) = formats.filter { it.size != null }.partition { it.width != null }
    val picture = pictures.filter { it.quality <= quality }.ifEmpty { pictures.sortedBy(Format::quality).take(1) }
        .maxWithOrNull(compareBy(Format::quality, { PICTURES.indexOf(it.codec) }, Format::bitrate))
    val usual = this.sounds.usual(youtube.dubbed())?.id
    val sound = sounds.filter { it.audioTrack?.id == usual }.maxWithOrNull(compareBy({ it.codec == "opus" }, Format::bitrate))
    return when {
        sound == null -> null
        quality == Copy.SOUND_ONLY -> mapOf(Copy.SOUND to sound)
        picture == null -> null
        else -> mapOf(Copy.PICTURE to picture, Copy.SOUND to sound)
    }
}

/** From the last to the first choice. Not every phone decodes AV1 without effort. */
private val PICTURES = listOf("av01", "avc1", "vp9")
