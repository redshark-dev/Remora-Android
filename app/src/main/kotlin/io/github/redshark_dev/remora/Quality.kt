package io.github.redshark_dev.remora

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** How large the video is in the mini player, in dp. */
const val MINI_WIDTH = 86
const val MINI_HEIGHT = 48

/** A stream of the picture of a [video]. */
data class Picture(val video: String, val quality: Int, val width: Int, val height: Int)

/** The [name] is the one the player answer gives a stream. Any other stream belongs to no video and counts by its shorter side. */
fun picture(name: String?, width: Int, height: Int): Picture {
    val parts = name.orEmpty().split(' ')
    return Picture(parts[0], parts.getOrNull(2)?.toIntOrNull() ?: min(width, height), width, height)
}

/** What may load: the [chosen] quality of the [video], and otherwise at most [cap] and what fills [width] × [height], whichever way it is turned. */
data class Limit(val video: String?, val chosen: Int?, val cap: Int?, val width: Int, val height: Int) {
    private fun chose(picture: Picture) = picture.video == video && picture.quality == chosen

    private fun filledBy(picture: Picture) = min(
        max(width, height).toFloat() / max(picture.width, picture.height),
        min(width, height).toFloat() / min(picture.width, picture.height),
    ) <= NEARLY

    /** Never empty, unless there are no [pictures]. */
    fun allowed(pictures: List<Picture>): Set<Picture> {
        val chosen = pictures.filter(::chose)
        if (chosen.isNotEmpty()) return chosen.toSet()
        val sorted = pictures.sortedBy { it.quality }
        val most = sorted.filter { cap == null || it.quality <= cap }.ifEmpty { sorted.take(1) }
        val enough = most.find(::filledBy) ?: return most.toSet()
        return most.filter { it.quality <= enough.quality }.toSet()
    }

    /** Whether what has loaded of it makes way for the [best] of now. Only a choice also drops what is sharper. */
    fun drops(loaded: Picture, best: Picture) = if (chose(best)) loaded.quality != best.quality else loaded.quality < best.quality

    private companion object {
        /** Nobody sees that a picture is stretched by so little. */
        const val NEARLY = 1.02f
    }
}

fun megabytesPerMinute(bitsPerSecond: Int) = "%.1f".format(Locale.ROOT, bitsPerSecond * 7.5e-6)
