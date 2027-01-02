package io.github.redshark_dev.remora.youtube

import java.security.MessageDigest
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/** A part of a video that viewers marked, both ends in ms. SponsorBlock names its [category]. Only a chapter has a [title], and a highlight ends where it starts. */
@Serializable
data class Part(val category: String, val from: Long, val until: Long, val title: String = "")

fun written(parts: List<Part>) = json.encodeToString(parts)

/** What [written] made. */
fun partsIn(text: String) = json.decodeFromString<List<Part>>(text)

/** All that SponsorBlock learns of the video. */
internal fun hashStart(id: String) = MessageDigest.getInstance("SHA-256").digest(id.encodeToByteArray()).take(2).joinToString("") { "%02x".format(it) }

/** The answer also holds other videos. */
internal fun partsIn(response: String, id: String) = json.decodeFromString<List<Marked>>(response).filter { it.videoID == id }.flatMap { it.segments }.map {
    val (from, until) = it.segment.map { second -> (second * 1000).roundToLong() }
    Part(it.category, from, until, it.description)
}

@Serializable
private class Marked(val videoID: String, val segments: List<Segment>)

@Serializable
private class Segment(val category: String, val segment: List<Double>, val description: String = "")
