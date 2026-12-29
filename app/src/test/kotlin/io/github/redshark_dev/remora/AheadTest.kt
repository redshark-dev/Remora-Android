package io.github.redshark_dev.remora

import androidx.media3.common.C
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class AheadTest {
    private val stream = ByteArray(100) { it.toByte() }
    private val asked = mutableListOf<Pair<Long, Long>>()
    private var open = 0

    private val ahead = Ahead(20) { position, length ->
        asked += position to length
        open++
        object : Answer {
            private var at = position.toInt()
            private val end = if (length == UNSET) stream.size else minOf(at + length.toInt(), stream.size)
            override val length = if (length == UNSET) (end - at).toLong() else length

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (at == end) return C.RESULT_END_OF_INPUT
                val read = minOf(length, end - at, 7)
                stream.copyInto(buffer, offset, at, at + read)
                at += read
                return read
            }

            override fun close() {
                open--
            }
        }
    }

    private fun read(position: Int, length: Int, url: String = "a", stopAfter: Int = Int.MAX_VALUE): ByteArray {
        ahead.open(url, position.toLong(), length.toLong())
        val read = mutableListOf<Byte>()
        val buffer = ByteArray(9)
        while (read.size < stopAfter) {
            val count = ahead.read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) break
            read += buffer.take(count)
        }
        ahead.pause()
        return read.toByteArray()
    }

    private fun expect(from: Int, until: Int, read: ByteArray) = assertContentEquals(stream.copyOfRange(from, until), read)

    @Test
    fun `the next part reads on from the same answer and fetches what it lacks`() {
        expect(0, 10, read(0, 10))
        assertEquals(1, open)
        expect(10, 25, read(10, 15))
        expect(25, 60, read(25, 35))
        expect(60, 80, read(60, 20))
        assertEquals(listOf(0L to 30L, 30L to 30L, 60L to 20L), asked)
        assertEquals(0, open)
    }

    @Test
    fun `an answer that ends with its part is closed`() {
        read(0, 10)
        expect(10, 30, read(10, 20))
        assertEquals(1, asked.size)
        assertEquals(0, open)
    }

    @Test
    fun `another place or stream asks anew`() {
        read(0, 10)
        expect(50, 60, read(50, 10))
        read(0, 10)
        expect(10, 20, read(10, 10, url = "b"))
        assertEquals(listOf(0L to 30L, 50L to 10L, 0L to 30L, 10L to 10L), asked)
        assertEquals(0, open)
    }

    @Test
    fun `a part left early asks anew`() {
        read(0, 10, stopAfter = 1)
        assertEquals(0, open)
        expect(0, 10, read(0, 10))
        assertEquals(2, asked.size)
    }

    @Test
    fun `a stream shorter than asked ends`() {
        expect(0, 90, read(0, 90))
        expect(90, 100, read(90, 15))
        assertEquals(0, open)
    }

    @Test
    fun `an unknown length reads to the end`() {
        expect(40, 100, read(40, UNSET.toInt()))
        assertEquals(listOf(40L to UNSET), asked)
        assertEquals(0, open)
    }

    @Test
    fun `leaving closes the answer that waits for the next part`() {
        read(0, 10)
        ahead.close()
        assertEquals(0, open)
    }

    private companion object {
        const val UNSET = C.LENGTH_UNSET.toLong()
    }
}
