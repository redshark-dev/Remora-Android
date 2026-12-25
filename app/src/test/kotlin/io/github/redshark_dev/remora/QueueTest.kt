package io.github.redshark_dev.remora

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class QueueTest {
    private fun videos(names: String) = names.map { Kept("$it", "", "$it", "", 10, null, 0) }

    private fun List<Queued>.names() = joinToString("") { it.video }

    /** "earlier current waiting", a removed one in brackets. */
    private fun Queue?.shown() = this?.run {
        listOf(earlier.names(), current?.video ?: "-", waiting.joinToString("") { if (it.key in gone) "(${it.video})" else it.video }).joinToString(" ")
    }

    private fun Queue.key(video: String) = (earlier + waiting).first { it.video == video }.key

    private val list = Queue().play(videos("abcd"), 0)

    @Test
    fun `puts videos right after the current one or at the end, in the order shown`() {
        assertEquals(" a xybcd", list.next(videos("xy"), 0).shown())
        assertEquals(" a bcdxy", list.last(videos("xy"), 0).shown())
        assertEquals(" a abcd", list.next(videos("a"), 0).shown())
        // Nothing plays: the first of them starts.
        val closed = list.close(0)
        assertEquals("a x ybcd", closed.next(videos("xy"), 0).shown())
        assertEquals("a x bcdy", closed.last(videos("xy"), 0).shown())
    }

    @Test
    fun `another list goes on top and keeps what was queued by hand`() {
        val queue = list.next(videos("x"), 0).last(videos("y"), 0).play(videos("ef"), 0)
        assertEquals("abcd e fxy", queue.shown())
        // The rest of a list that is still loading comes before them.
        assertEquals("abcd e fghxy", queue.append(videos("gh"), 0).shown())
        assertEquals("a x bcd", list.playOne(videos("x").single(), 0).shown())
    }

    @Test
    fun `goes through the row and back`() {
        val third = list.advance(0)?.advance(0)
        assertEquals("ab c d", third.shown())
        assertEquals("a b cd", third?.back().shown())
        assertEquals("abc d ", third?.advance(0).shown())
        assertEquals(null, third?.advance(0)?.advance(0).shown())
        assertEquals(null, list.back().shown())
        // Neither what never played nor what could not play was the video before.
        assertEquals("bcd a e", list.play(videos("e"), 0).back().shown())
        assertEquals("b a cd", list.advance(0)?.advance(0, played = false)?.back().shown())
    }

    @Test
    fun `a tap plays any video and leaves the others in their order`() {
        val queue = list.jump(list.key("c"), 0)!!
        assertEquals("a c bd", queue.shown())
        assertEquals("c a bd", queue.jump(queue.key("a"), 0).shown())
    }

    @Test
    fun `a video that only stands ready waits on when another one is started`() {
        val ready = list.stored().queue(0)
        assertEquals("a b cd", ready.shown())
        assertEquals("a x bcd", ready.playOne(videos("x").single(), 0).shown())
        assertEquals("a d bc", ready.jump(ready.key("d"), 0).shown())
        val byHand = Queue().last(videos("abc"), 0).stored().queue(0)
        assertEquals("a x bc", byHand.play(videos("x"), 0).shown())
    }

    @Test
    fun `moves a waiting video`() {
        assertEquals(" a dbc", list.move(list.key("d"), list.key("b")).shown())
        assertEquals(" a cdb", list.move(list.key("b"), list.key("d")).shown())
        val keys = setOf(list.key("b"), list.key("d"))
        assertEquals(" a bdc", list.raise(keys).shown())
        assertEquals(" a cbd", list.lower(keys).shown())
    }

    @Test
    fun `a removed video is passed over and can come back until the queue is closed`() {
        val removed = list.mark(setOf(list.key("b")), true)
        assertEquals(" a (b)cd", removed.shown())
        assertEquals("a c (b)d", removed.advance(0).shown())
        assertEquals(list, removed.mark(setOf(list.key("b")), false))
        assertEquals(" a cd", removed.tidy().shown())
        val cleared = list.mark(list.waiting.map(Queued::key), true)
        assertEquals(null, cleared.next)
        assertEquals(" a (b)(c)(d)(e)", cleared.append(videos("e"), 0).shown())
        // Playing one brings it back.
        assertEquals("a b (c)(d)", cleared.jump(list.key("b"), 0).shown())
    }

    @Test
    fun `repeats what played or was queued since a list was started`() {
        val before = Queue().playOne(videos("x").single(), 0).play(videos("ab"), 0).copy(repeat = Repeat.All)
        val end = before.last(videos("y"), 0).advance(0)?.advance(0)
        assertEquals("xab y ", end.shown())
        assertEquals("a", end?.next?.video)
        assertEquals("x a by", end?.advance(0).shown())
        val single = Queue(repeat = Repeat.All).playOne(videos("a").single(), 0)
        assertEquals(" a ", single.advance(0).shown())
    }

    @Test
    fun `the stored queue comes back with the next video ready`() {
        fun Queue.again(now: Long) = stored().shuffled().sortedBy(Queued::position).queue(now)
        val playing = list.advance(0)!!
        val back = playing.again(1)
        assertEquals("ab c d", back.shown())
        // It has not played: neither another start nor closing loses it.
        assertEquals("ab c d", back.again(1).shown())
        assertEquals("ab - cd", back.close(1).shown())
        assertEquals("abc - d", back.copy(current = back.current?.copy(played = true)).close(1).shown())
        val day = TimeUnit.DAYS.toMillis(1)
        assertEquals("b c d", Queue(playing.earlier, playing.current, playing.waiting).close(day / 2).again(day + 1).shown())
        assertEquals(" - ", playing.again(7 * day).shown())
        assertEquals("ab d ", playing.mark(setOf(playing.key("c")), true).again(1).shown())
    }
}
