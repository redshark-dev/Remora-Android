package io.github.redshark_dev.remora

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.io.Closeable

/** The rest of a stream from where it was asked for. [length] is `C.LENGTH_UNSET` when the server does not say. */
interface Answer : Closeable {
    val length: Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

/** Asks for more than the beginning of a stream and reads the next part from the same answer, which saves a round trip. */
@OptIn(UnstableApi::class)
class Ahead(private val bytes: Long, private val ask: (position: Long, length: Long) -> Answer) : Closeable {
    var answer: Answer? = null
        private set
    private var url = ""
    private var position = 0L

    /** What is left of the answer and of the part being read. */
    private var answered = 0L
    private var left = 0L

    fun open(url: String, position: Long, length: Long): Long {
        if (url != this.url || position != this.position || answered <= 0) {
            close()
            this.url = url
            this.position = position
            request(if (position == 0L && length != UNSET) length + bytes else length)
        }
        left = if (length == UNSET) answered else length
        return left
    }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        if (answered == 0L) {
            close()
            request(left)
        }
        val read = answer!!.read(buffer, offset, if (left == UNSET) length else minOf(length.toLong(), left).toInt())
        if (read == C.RESULT_END_OF_INPUT) return read
        position += read
        if (answered != UNSET) answered -= read
        if (left != UNSET) left -= read
        return read
    }

    /** Ends the part being read. The answer stays open while the next part can go on from it. */
    fun pause() {
        if (left != 0L || answered == 0L) close()
    }

    override fun close() {
        answer?.close()
        answer = null
        answered = 0
    }

    private fun request(length: Long) {
        answer = ask(position, length).also { answered = it.length }
    }

    private companion object {
        const val UNSET = C.LENGTH_UNSET.toLong()
    }
}
