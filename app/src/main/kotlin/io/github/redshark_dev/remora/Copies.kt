package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Copy
import io.github.redshark_dev.remora.youtube.Refused
import io.github.redshark_dev.remora.youtube.Video
import io.github.redshark_dev.remora.youtube.YouTube
import io.github.redshark_dev.remora.youtube.copy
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

    fun delete(id: String) {
        folder.listFiles()?.find { it.name == id }?.deleteRecursively()
    }

    private fun read(id: String) = try {
        Copy.read(file(id, COPY).readText())
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Asks YouTube anew, for addresses grow old. What is there stays as far as YouTube still sends the same streams. */
    fun begin(id: String, quality: Int): Pair<Video, Copy> {
        val video = youtube.video(id)
        val copy = video.copy(quality, youtube.about(id))
        val before = read(id)?.files.orEmpty()
        File(folder, id).mkdirs()
        for ((name, stream) in copy.files) if (before[name]?.name != stream.name || before[name]?.size != stream.size) file(id, name).delete()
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
        return video to copy
    }

    private fun put(id: String, name: String, write: (File) -> Unit) {
        val part = file(id, "part")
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
        private const val PIECE = 128 * 1024
        private const val TIMEOUT_MS = 10_000
    }
}
