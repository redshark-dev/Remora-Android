package io.github.redshark_dev.remora

import io.github.redshark_dev.remora.youtube.Facts
import io.github.redshark_dev.remora.youtube.UPCOMING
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
    fun `each video only once`() {
        fun Queue.adding(moves: Boolean = true, add: Queue.() -> Queue) = add().once(this, moves)
        val second = list.advance(0)!!
        // Queued again it moves, also from the earlier ones, and the one that plays stays.
        assertEquals("a b dc", second.adding { next(videos("d"), 0) }.shown())
        assertEquals("a b dc", second.adding { last(videos("cc"), 0) }.shown())
        assertEquals(" b cda", second.adding { last(videos("ba"), 0) }.shown())
        assertEquals("a b cd", second.adding { last(videos("b"), 0) }.shown())
        assertEquals("a b dc", second.mark(setOf(second.key("c")), true).adding { last(videos("c"), 0) }.shown())
        val again = second.jump(second.key("a"), 0)!!
        assertEquals("a a bcd", again.shown())
        assertEquals("a a cdb", again.adding { last(videos("ab"), 0) }.shown())
        // What plays leaves its old place.
        assertEquals("ab c d", second.adding { playOne(videos("c").single(), 0) }.shown())
        val byHand = second.last(videos("x"), 0).adding { play(videos("exa"), 0) }
        assertEquals("bcd e xa", byHand.shown())
        // More of a list brings back nothing that it had already, but what an earlier list had.
        assertEquals("cd e xab", byHand.adding(false) { append(videos("eaxb"), 0) }.shown())
        assertEquals("bcde x af", byHand.advance(0)!!.adding(false) { append(videos("ef"), 0) }.shown())
        // Those from before the setting was on: the one that still comes stays.
        val twice = list.last(videos("b"), 0)
        assertEquals(" a cdbx", twice.mark(setOf(twice.key("b")), true).adding { last(videos("x"), 0) }.shown())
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
        assertEquals("a c bd", list.jump(list.key("c"), 0).shown())
    }

    @Test
    fun `a tap on an earlier one goes on from there and then with what waits`() {
        val third = list.advance(0)!!.advance(0)!!
        val again = third.jump(third.key("a"), 0)!!
        assertEquals("ab a cd", again.shown())
        assertEquals(null, again.before)
        val then = again.advance(0)!!
        assertEquals("ab b cd", then.shown())
        assertEquals("ab a cd", then.back().shown())
        assertEquals("ab c d", then.advance(0).shown())
        // What is to come next does so, and nothing stands there twice.
        assertEquals("ab a xcd", again.next(videos("x"), 0).shown())
        assertEquals("ab x cd", again.next(videos("x"), 0).advance(0).shown())
        assertEquals("ab d c", again.raise(setOf(again.key("d"))).advance(0).shown())
        assertEquals("ab c d", again.stored().queue(0, Forget.Day, Forget.Week).shown())
        assertEquals("ab - cd", again.close(0).shown())
        // It belongs to what repeats, even from a list before.
        val old = Queue().playOne(videos("x").single(), 0).play(videos("a"), 0).copy(repeat = Repeat.All)
        val replayed = old.jump(old.key("x"), 0)?.advance(0)?.advance(0)
        assertEquals("a", old.next?.video)
        assertEquals(" x a", replayed.shown())
    }

    @Test
    fun `a video that only stands ready waits on when another one is started`() {
        val ready = list.stored().queue(0, Forget.Day, Forget.Week)
        assertEquals("a b cd", ready.shown())
        assertEquals("a x bcd", ready.playOne(videos("x").single(), 0).shown())
        assertEquals("a d bc", ready.jump(ready.key("d"), 0).shown())
        val byHand = Queue().last(videos("abc"), 0).stored().queue(0, Forget.Day, Forget.Week)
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
    fun `a hidden video is passed over and stays where it is`() {
        val hidden = list.copy(hidden = setOf("b", "d"))
        val third = hidden.advance(0)!!
        assertEquals("c", hidden.next?.video)
        assertEquals("a c bd", third.shown())
        assertEquals(null, third.next)
        assertEquals("a", third.copy(repeat = Repeat.All).next?.video)
        assertEquals(" a bdc", third.copy(repeat = Repeat.All).advance(0).shown())
        assertEquals("ac e bd", third.append(videos("e"), 0).advance(0).shown())
        assertEquals("a c bd", hidden.stored().queue(0, Forget.Day, Forget.Week, hidden.hidden).shown())
        assertEquals(" a bcd", hidden.tidy().shown())
        // Among the earlier ones, too.
        val played = list.advance(0)!!.advance(0)!!.copy(hidden = setOf("b"))
        assertEquals("a", played.before?.video)
        assertEquals("c", played.back()?.next?.video)
        // Opened directly, it plays and repeats.
        val single = Queue(repeat = Repeat.All, hidden = setOf("a")).playOne(videos("a").single(), 0)
        assertEquals("a", single.next?.video)
        assertEquals(" a ", single.advance(0).shown())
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
    fun `goes on with a suggestion only once nothing is left`() {
        val end = Queue().playOne(videos("a").single(), 0)
        fun Queue.goesOnWith(suggested: String?, related: String) = suggestion(suggested, related.map { linked("$it") })?.id
        assertEquals("y", end.goesOnWith("y", "xyz"))
        // Hidden videos are not among the related ones.
        assertEquals("x", end.goesOnWith("h", "xyz"))
        assertEquals(null, end.goesOnWith("h", ""))
        assertEquals(null, end.goesOnWith(null, "xyz"))
        assertEquals(null, end.copy(repeat = Repeat.One).goesOnWith("y", "xyz"))
        assertEquals(null, end.copy(repeat = Repeat.All).goesOnWith("y", "xyz"))
        // What has yet to start cannot go on.
        assertEquals("y", end.suggestion("x", listOf(linked("x").copy(length = UPCOMING), linked("y")))?.id)
        val more = end.last(videos("b"), 0)
        assertEquals(null, more.goesOnWith("y", "xyz"))
        assertEquals("y", more.mark(setOf(more.key("b")), true).goesOnWith("y", "xyz"))
    }

    @Test
    fun `passes over what has yet to start and comes back to it`() {
        fun Queue.later(names: String) = copy(later = names.map { "$it" }.toSet())
        // The next one is known to come later.
        val known = list.later("b")
        assertEquals("c", known.next?.video)
        assertEquals("a c bd", known.advance(0).shown())
        assertEquals("ac b d", known.advance(0)!!.later("").advance(0).shown())
        // It turns out only once it was its turn.
        val arrived = list.advance(0)!!.later("b")
        assertEquals("a c bd", arrived.postpone(0).shown())
        assertEquals(null, arrived.later("bcd").postpone(0))
        val all = arrived.copy(repeat = Repeat.All).later("bcd")
        assertEquals(" a bcd", all.postpone(0).shown())
        // Those that wait still show.
        assertEquals("bcd", all.postpone(0)!!.coming.names())
        // In the round of a list that repeats, too.
        val round = list.advance(0)!!.advance(0)!!.run { jump(key("a"), 0)!! }.advance(0)!!.later("b")
        assertEquals("ab d ", round.copy(waiting = round.waiting.filter { it.video == "d" }).postpone(0).shown())
        assertEquals(null, Queue(repeat = Repeat.All).play(videos("a"), 0).later("a").postpone(0))
    }

    @Test
    fun `the stored queue comes back with the next video ready`() {
        fun Queue.again(now: Long, played: Forget = Forget.Day, waiting: Forget = Forget.Week) = stored().shuffled().sortedBy(Queued::position).queue(now, played, waiting)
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
        assertEquals("ab c d", playing.again(7 * day, Forget.Month, Forget.Month).shown())
        assertEquals("ab - ", playing.again(1000 * day, Forget.Never, Forget.Month).shown())
        assertEquals(" c d", playing.again(1000 * day, Forget.Month, Forget.Never).shown())
        assertEquals("ab d ", playing.mark(setOf(playing.key("c")), true).again(1).shown())
    }

    @Test
    fun `only videos known by their ID take the titles that have loaded`() {
        val untitled = videos("bx").map { it.copy(title = "", seconds = 0) }
        val told = list.last(untitled, 0).told("abx".associate { "$it" to Facts("Title $it", "Channel", "UCa", 90, null, false) })
        assertEquals(listOf("b" to 10L, "c" to 10L, "d" to 10L, "Title b" to 90L, "Title x" to 90L), told.waiting.map { it.title to it.length })
        assertEquals("a", told.current?.title)
    }
}
