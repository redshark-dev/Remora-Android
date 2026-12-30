package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable

/** Small pictures of the whole video, several on each sheet. */
@Serializable
class Storyboard(
    val width: Int,
    val height: Int,
    private val count: Int,
    private val columns: Int,
    private val rows: Int,
    private val interval: Long,
    private val url: String,
    /** Coarser, but 1 sheet covers the whole video. */
    val overview: Storyboard? = null,
) {
    private val perSheet = columns * rows

    /** Without an interval the pictures are spread evenly over the video. */
    fun tile(position: Long, duration: Long): Tile {
        val picture = if (interval > 0) position / interval else position * count / duration.coerceAtLeast(1)
        val index = picture.coerceIn(0L, count - 1L).toInt()
        return Tile(index / perSheet, index % columns * width, index % perSheet / columns * height)
    }

    /** Null outside the video. */
    fun sheet(number: Int) = if (number in 0..(count - 1) / perSheet) url.replace("\$M", "$number") else null

    data class Tile(val sheet: Int, val x: Int, val y: Int)
}

/** The levels grow in size, so the last is the sharpest and the first the overview. */
internal fun storyboardIn(spec: String): Storyboard? {
    val levels = spec.split('|').drop(1)
    val base = spec.substringBefore('|')
    return storyboard(base, levels, levels.lastIndex, if (levels.size > 1) storyboard(base, levels, 0) else null)
}

private fun storyboard(base: String, levels: List<String>, index: Int, overview: Storyboard? = null): Storyboard? {
    val level = levels.getOrNull(index)?.split('#') ?: return null
    val numbers = level.take(6).mapNotNull(String::toIntOrNull)
    if (level.size < 8 || numbers.size < 6 || numbers.take(5).any { it <= 0 }) return null
    val (width, height, count, columns, rows) = numbers
    val url = base.replace("\$L", "$index").replace("\$N", level[6]) + "&sigh=" + level[7]
    return Storyboard(width, height, count, columns, rows, numbers[5].toLong(), url, overview)
}
