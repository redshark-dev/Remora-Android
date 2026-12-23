package io.github.redshark_dev.remora.youtube

/** Small pictures of the whole video, several on each sheet. */
class Storyboard(
    val width: Int,
    val height: Int,
    private val count: Int,
    private val columns: Int,
    private val rows: Int,
    private val interval: Long,
    private val url: String,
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

/** The levels grow in size, so the last is the sharpest. */
internal fun storyboardIn(spec: String): Storyboard? {
    val levels = spec.split('|')
    val level = levels.last().split('#')
    val numbers = level.take(6).mapNotNull(String::toIntOrNull)
    if (levels.size < 2 || level.size < 8 || numbers.size < 6 || numbers.take(5).any { it <= 0 }) return null
    val (width, height, count, columns, rows) = numbers
    val url = levels[0].replace("\$L", "${levels.size - 2}").replace("\$N", level[6]) + "&sigh=" + level[7]
    return Storyboard(width, height, count, columns, rows, numbers[5].toLong(), url)
}
