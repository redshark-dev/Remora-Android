package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Part
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Track
import io.github.redshark_dev.remora.youtube.Unplayable
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.YouTube
import io.github.redshark_dev.remora.youtube.captionsIn
import io.github.redshark_dev.remora.youtube.copy
import io.github.redshark_dev.remora.youtube.partsIn
import io.github.redshark_dev.remora.youtube.written
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** The files of the downloads, with a [folder] for each video. All but [part] block. */
class Copies(private val folder: File, private val youtube: YouTube, private val connect: (URL) -> URLConnection) {
    /** Null until all of it is there. */
    fun whole(id: String) = read(id)?.takeIf { copy -> copy.files.all { (name, stream) -> file(id, name).length() == stream.size } }

    fun file(id: String, name: String) = File(File(folder, id), name)

    fun loaded(id: String) = file(id, Copy.PICTURE).length() + file(id, Copy.SOUND).length()

    @Synchronized
    fun delete(id: String) {
        folder.listFiles()?.find { it.name == id }?.deleteRecursively()
    }

    private fun read(id: String) = read(id, COPY, Copy::read)

    /** By the ID of their track. */
    fun captions(id: String) = read(id, CAPTIONS, ::captionsIn).orEmpty()

    /** What SponsorBlock had marked when it was last asked. */
    fun parts(id: String) = read(id, PARTS, ::partsIn).orEmpty()

    /** Asks SponsorBlock anew, and keeps the answer if the video is downloaded. */
    fun askParts(id: String): List<Part> {
        val parts = youtube.parts(id, PartKind.entries.map { it.category } + HIGHLIGHT + CHAPTER)
        synchronized(this) { if (File(folder, id).exists()) put(id, PARTS) { it.writeText(written(parts)) } }
        return parts
    }

    private fun <T> read(id: String, name: String, parse: (String) -> T) = try {
        parse(file(id, name).readText())
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Asks YouTube anew, for addresses grow old. What is there stays as far as YouTube still sends the same streams. Of its captions it keeps those [chosen], and with [parts] what SponsorBlock marked. */
    fun begin(id: String, quality: Int, parts: Boolean, chosen: (Video) -> List<Track>): Pair<Video, Copy> {
        val video = youtube.video(id)
        val copy = video.copy(quality, youtube.about(id))
        val before = read(id)?.files.orEmpty()
        File(folder, id).mkdirs()
        for (name in listOf(Copy.PICTURE, Copy.SOUND)) if (before[name]?.name != copy.files[name]?.name || before[name]?.size != copy.files[name]?.size) file(id, name).delete()
        put(id, COPY) { it.writeText(copy.written()) }
        val picture = copy.thumbnail
        if (picture != null && !file(id, THUMBNAIL).exists()) {
            val connection = open(picture, HttpURLConnection.HTTP_OK)
            try {
                put(id, THUMBNAIL) { file -> connection.inputStream.use { from -> file.outputStream().use(from::copyTo) } }
            } finally {
                connection.disconnect()
            }
        }
        val there = captions(id)
        val missing = chosen(video).filter { it.id !in there }
        if (missing.isNotEmpty()) put(id, CAPTIONS) { it.writeText(written(there + missing.mapNotNull { track -> optional { youtube.lines(id, track) }?.let { track.id to it } })) }
        if (parts) optional { askParts(id) }
        return video to copy
    }

    /** A video without its captions or parts is better than none. */
    private fun <T> optional(ask: () -> T) = try {
        ask()
    } catch (_: IOException) {
        null
    } catch (_: Unplayable) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun put(id: String, name: String, write: (File) -> Unit) {
        val part = file(id, "$name.part")
        write(part)
        if (!part.renameTo(file(id, name))) throw IOException("$part cannot be renamed")
    }

    /** Adds the next part to the first file that lacks one, and is false once none does. [turn] is waited for before each piece, [came] is told its length. */
    suspend fun part(video: Video, copy: Copy, turn: suspend () -> Unit, came: (Int) -> Unit): Boolean {
        val (name, stream) = copy.files.entries.find { (name, stream) -> file(copy.id, name).length() < stream.size } ?: return false
        val file = file(copy.id, name)
        val from = file.length()
        var left = minOf(PART, stream.size - from)
        turn()
        val connection = runInterruptible(Dispatchers.IO) {
            video.open(stream.address, HttpURLConnection::disconnect) { open(it, HttpURLConnection.HTTP_PARTIAL, "bytes=$from-${from + left - 1}") }
        }
        try {
            FileOutputStream(file, true).use { to ->
                val piece = ByteArray(PIECE)
                while (left > 0) {
                    turn()
                    val read = runInterruptible(Dispatchers.IO) {
                        connection.inputStream.readNBytes(piece, 0, minOf(PIECE.toLong(), left).toInt()).also { to.write(piece, 0, it) }
                    }
                    if (read == 0) throw EOFException("$name ended $left bytes early")
                    left -= read
                    came(read)
                }
            }
        } finally {
            connection.disconnect()
        }
        return true
    }

    private fun open(url: String, expected: Int, range: String? = null): HttpURLConnection {
        val connection = connect(URI(url).toURL()) as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", YouTube.USER_AGENT)
            range?.let { connection.setRequestProperty("Range", it) }
            if (connection.responseCode != expected) throw Refused("A file answered ${connection.responseCode}", connection.responseCode)
            return connection
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
    }

    companion object {
        const val THUMBNAIL = "thumbnail"
        const val PART = 10L * 1024 * 1024
        private const val COPY = "copy.json"
        private const val CAPTIONS = "captions.json"
        private const val PARTS = "parts.json"
        private const val PIECE = 128 * 1024
        private const val TIMEOUT_MS = 10_000
    }
}
