package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.Serializable

@Serializable
internal class Thumbnails(private val thumbnails: List<Thumbnail> = emptyList()) {
    val largest get() = thumbnails.maxByOrNull { it.width }?.url

    @Serializable
    class Thumbnail(val url: String, val width: Int = 0)
}

@Serializable
internal class Text(private val runs: List<Run> = emptyList()) {
    override fun toString() = runs.joinToString("") { it.text }

    @Serializable
    class Run(val text: String)
}
