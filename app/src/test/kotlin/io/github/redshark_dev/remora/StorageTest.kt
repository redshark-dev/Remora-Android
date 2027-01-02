package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.redshark_dev.remora.Shelf.Disliked
import io.github.redshark_dev.remora.Shelf.Liked
import io.github.redshark_dev.remora.Shelf.Saved
import io.github.redshark_dev.remora.youtube.SearchResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class StorageTest {
    @Test
    fun `a tap switches its shelf and replaces the other thumb`() {
        val cases = listOf(
            Triple(emptySet(), Saved, setOf(Saved)),
            Triple(setOf(Saved, Liked), Saved, setOf(Liked)),
            Triple(setOf(Saved, Liked), Disliked, setOf(Saved, Disliked)),
            Triple(setOf(Disliked), Liked, setOf(Liked)),
            Triple(setOf(Liked), Liked, emptySet()),
        )
        for ((before, tap, after) in cases) assertEquals(after, before.tapped(tap), "$tap on $before")
    }

    private fun kept(id: String, title: String = "", channel: String = "", seconds: Long = 0, since: Long = 0, position: Long = since) =
        Kept(id, "list", title, channel, seconds, null, since, position = position)

    @Test
    fun `moves videos while a list is edited`() {
        val editing = Editing("", listOf(kept("b", since = 2), kept("a", since = 1), kept("d", since = 4), kept("c", since = 3)))
        fun order() = editing.videos.joinToString("") { it.video }
        assertEquals("abcd", order())
        editing.move("a", "c")
        assertEquals("bcad", order())
        editing.move("d", "b")
        assertEquals("dbca", order())
        // A step goes past the removed ones.
        editing.mark("b", true)
        assertEquals(listOf("d", "a", null), listOf(editing.next("c", -1), editing.next("c", 1), editing.next("a", 1)))
    }

    @Test
    fun `sorts a list by its order`() {
        // Moved to the order b, a, then c was added.
        val videos = listOf(kept("a", "élan", "Zoo", 30, 100, 1), kept("b", "Fall", "alps", 10, 200, 0), kept("c", "dune", "Berg", 20, 300))
        val orders = mapOf(
            ListOrder.Mine to "bac",
            ListOrder.Latest to "cba",
            ListOrder.Oldest to "abc",
            ListOrder.Title to "cab",
            ListOrder.Channel to "bca",
            ListOrder.Length to "bca",
        )
        for ((order, ids) in orders) assertEquals(ids, videos.arranged(order).joinToString("") { it.video }, "$order")
    }

    @Test
    fun `reads lengths and ages back from their words`() {
        for (seconds in listOf(7L, 754, 11_045)) assertEquals(seconds, secondsOf(clock(seconds * 1_000)))
        for (word in listOf(null, "Live", "")) assertEquals(0, secondsOf(word))
        for (age in listOf("1 minute", "23 hours", "13 days", "3 weeks", "11 months", "2 years"))
            assertEquals(age, age(millisOf(age)!!))
        assertEquals(null, millisOf("12K watching"))
    }

    private fun schema(version: Int) = Json.parseToJsonElement(File("schemas/${Storage::class.qualifiedName}/$version.json").readText()).jsonObject.getValue("database").jsonObject

    private fun SQLiteConnection.create(schema: JsonObject) = schema.getValue("entities").jsonArray.map { it.jsonObject }.map { entity ->
        val table = entity.getValue("tableName").jsonPrimitive.content
        execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
        table
    }

    private fun SQLiteConnection.rows(query: String) = prepare(query).use { row ->
        buildList { while (row.step()) add((0 until row.getColumnCount()).associate { row.getColumnName(it) to if (row.isNull(it)) null else row.getText(it) }) }
    }

    private fun SQLiteConnection.run(query: String, vararg values: Pair<String, Any?>) = prepare(query).use {
        val names = Regex(":\\w+").findAll(query).map(MatchResult::value).distinct().toList()
        for ((name, value) in values) when (value) {
            null -> it.bindNull(names.indexOf(name) + 1)
            is Long -> it.bindLong(names.indexOf(name) + 1, value)
            else -> it.bindText(names.indexOf(name) + 1, "$value")
        }
        it.step()
    }

    private fun SQLiteConnection.columns(table: String) = rows("PRAGMA table_info($table)").map { Triple(it["name"], it["type"], it["notnull"]) }.toSet()

    @Test
    fun `an update keeps every row of 0_1_0`() {
        val now = schema(24)
        BundledSQLiteDriver().open(":memory:").use { old ->
            val tables = old.create(schema(12))
            for (table in tables) {
                val columns = old.columns(table)
                old.execSQL("INSERT INTO $table (${columns.joinToString { "`${it.first}`" }}) VALUES (${columns.joinToString { (name, type) -> if (type == "TEXT") "'$name of $table'" else "7" }})")
            }
            val before = tables.associateWith { old.rows("SELECT * FROM $it").single() }
            Storage_AutoMigration_12_13_Impl().migrate(old)
            Storage_AutoMigration_13_14_Impl().migrate(old)
            Storage_AutoMigration_14_15_Impl().migrate(old)
            Storage_AutoMigration_15_16_Impl().migrate(old)
            Storage_AutoMigration_16_17_Impl().migrate(old)
            Storage_AutoMigration_17_18_Impl().migrate(old)
            Storage_AutoMigration_18_19_Impl().migrate(old)
            Storage_AutoMigration_19_20_Impl().migrate(old)
            Storage_AutoMigration_20_21_Impl().migrate(old)
            old.execSQL("INSERT INTO kept (video, list, title, channel, seconds, since, position, gone, short) VALUES ('a', '$DOWNLOADS', '', '', 0, 0, 0, 0, 0)")
            Storage_AutoMigration_21_22_Impl().migrate(old)
            assertEquals(listOf(mapOf("video" to "a", "list" to DOWNLOADS)), old.rows("SELECT * FROM kept_for"))
            old.execSQL("DELETE FROM kept WHERE video = 'a'")
            Storage_AutoMigration_22_23_Impl().migrate(old)
            Storage_AutoMigration_23_24_Impl().migrate(old)
            for (table in tables) {
                val added = when (table) {
                    "kept" -> mapOf("channelId" to null, "taught" to "0")
                    "queued" -> mapOf("channelId" to null)
                    "history" -> mapOf("alone" to "0")
                    "new_video", "suggestion" -> mapOf("start" to null)
                    "subscription" -> mapOf("bell" to null, "taught" to null, "rung" to null)
                    else -> emptyMap()
                }
                assertEquals(before.getValue(table) + added, old.rows("SELECT * FROM $table").single(), table)
            }
            BundledSQLiteDriver().open(":memory:").use { new ->
                assertEquals(new.create(now).associateWith { new.columns(it) }, (tables + "skipped" + "searched" + "word" + "download" + "reminder" + "shared_video" + "loaded_list" + "kept_for" + "title" + "shown").associateWith { old.columns(it) })
            }
        }
    }

    @Test
    fun `a stored video keeps the channel it was added with`() {
        val video = SearchResult("a", "", "A", null, null, "1:40", null, channelId = "UCa").kept(null)
        val queued = Queue().last(listOf(video, video), 0).stored().last()
        assertEquals(listOf("UCa", "UCa", "UCa"), listOf(video.copy(list = "Saved").channelId, video.result().channelId, queued.kept().channelId))
    }

    @Test
    fun `only what is known by its ID takes what has loaded`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            for ((id, title) in listOf("known" to "Mine", "new" to "")) {
                storage.execSQL("INSERT INTO kept (video, list, title, channel, seconds, since, position, gone, short) VALUES ('a', '$id', '$title', '', 0, 7, 3, 0, 0)")
                storage.execSQL("INSERT INTO history (id, video, title, channel, name, seconds, opened, place, played, watched, short) VALUES ('$id', 'a', '$title', '', '', 0, 7, 0, 0, 0, 0)")
                storage.execSQL("INSERT INTO subscription (channel, name, since) VALUES ('$id', '$title', 7)")
            }
            fun run(query: String, vararg values: String) = storage.prepare(query).use {
                values.forEachIndexed { index, value -> it.bindText(index + 1, value) }
                it.step()
            }
            for (query in listOf(TELL, TELL_HISTORY)) run(query, "Theirs", "Channel", "90", "5", "1", "UCa", "a")
            for (channel in listOf("known", "new")) run(LOADED, "9", "picture", "Theirs", channel)
            assertEquals(
                listOf(listOf("known", "Mine", "", null, "0", "7"), listOf("new", "Theirs", "Channel", "UCa", "90", "7")),
                storage.rows("SELECT list, title, channel, channelId, seconds, since FROM kept ORDER BY list").map { it.values.toList() },
            )
            assertEquals(
                listOf(listOf("known", "Mine", "", "", "0", "7"), listOf("new", "Theirs", "Channel", "UCa", "90", "7")),
                storage.rows("SELECT id, title, name, channel, seconds, opened FROM history ORDER BY id").map { it.values.toList() },
            )
            assertEquals(listOf("Mine", "Theirs"), storage.rows("SELECT name FROM subscription ORDER BY channel").map { it["name"] })
        }
    }

    @Test
    fun `a bell starts once and comes back only right after the channel was left`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            // Channel, when it was left and its bell.
            for ((channel, left, bell) in listOf(Triple("on", "NULL", "5"), Triple("off", "NULL", "NULL"), Triple("just left", "99000", "5"), Triple("long left", "1000", "5"))) {
                storage.execSQL("INSERT INTO subscription (channel, name, since, left_at, bell) VALUES ('$channel', '', 0, $left, $bell)")
            }
            fun bells() = storage.rows("SELECT channel, bell FROM subscription").associate { it["channel"]!! to it["bell"] }

            storage.run(RING_BELLS, ":now" to 100_000L, ":channel" to null)
            assertEquals(mapOf("on" to "5", "off" to "100000", "just left" to "5", "long left" to "5"), bells())
            storage.run(RING_BELLS, ":now" to null, ":channel" to "on")
            for (channel in listOf("off", "just left", "long left")) storage.run(REJOIN, ":now" to 100_001L, ":bell" to null, ":channel" to channel)
            assertEquals(mapOf("on" to null, "off" to "100000", "just left" to "100001", "long left" to null), bells())
        }
    }

    @Test
    fun `a tap teaches once, and as long as what it changed lasts`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            fun taught() = storage.rows(TAUGHT).map { "${it["channel"]} ${it["good"]} ${it["since"]}" }.sorted()
            fun pause(on: Boolean) = storage.execSQL("INSERT OR REPLACE INTO setting (name, value) VALUES ('PauseHistory', '$on')")
            fun leave(at: Long) = storage.execSQL("UPDATE subscription SET left_at = $at")
            fun rejoin(now: Long) = storage.run(REJOIN, ":now" to now, ":bell" to null, ":channel" to "a")
            fun ring(now: Long?, channel: String? = "a") = storage.run(RING_BELLS, ":now" to now, ":channel" to channel)

            storage.execSQL("INSERT INTO subscription (channel, name, since, taught) VALUES ('a', 'A', 1, 1), ('imported', '', 1, NULL)")
            ring(2)
            ring(3)
            ring(4, null)
            assertEquals(listOf("a 2.0 1", "a 2.0 2"), taught(), "a bell counts once, and not if all are rung")
            leave(5)
            assertEquals(emptyList(), taught())
            rejoin(6)
            assertEquals(listOf("a 2.0 1", "a 2.0 2"), taught(), "undone")
            ring(null)
            leave(7)
            rejoin(100_000)
            assertEquals(listOf("a 2.0 100000"), taught(), "subscribed anew")
            pause(true)
            ring(100_001)
            leave(100_002)
            rejoin(200_000)
            assertEquals(emptyList(), taught(), "paused")

            fun share(video: String, now: Long) = storage.run(SHARE, ":video" to video, ":channel" to "s", ":name" to "", ":now" to now)
            share("x", 1)
            pause(false)
            share("y", 2)
            share("y", 3)
            assertEquals(listOf("s 0.5 2"), taught())

            storage.execSQL("DELETE FROM shared_video")
            storage.execSQL("INSERT INTO own_list (id, name, used, `order`, gone) VALUES ('deleted', '', 0, 'Mine', 1)")
            // Video, list, since when, and whether it was taken out or was not tapped.
            val rows = listOf("v Saved 1 0 1", "v one 3 0 1", "v two 2 0 1", "v Downloads 4 0 1", "v Liked 5 0 1", "v deleted 1 0 1", "w Saved 6 1 1", "w one 7 0 0")
            for ((video, list, since, gone, tapped) in rows.map { it.split(' ') }) {
                storage.execSQL("INSERT INTO kept (video, list, title, channel, seconds, since, gone, short, channelId, taught) VALUES ('$video', '$list', '', '', 0, $since, $gone, 0, '$video', $tapped)")
            }
            assertEquals(listOf("v 0.5 1", "v 0.5 2", "v 0.5 4"), taught())
        }
    }

    @Test
    fun `what was shown 3 times without being opened speaks against its channel, and lingering for it`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            fun taught() = storage.rows(TAUGHT).map { "${it["channel"]} ${it["good"]} ${it["bad"]} ${it["since"]}" }
            fun show(video: String, now: Long) = storage.run(SHOW, ":video" to video, ":channel" to video.uppercase(), ":name" to "", ":now" to now)
            fun linger(video: String, now: Long) = storage.run(LINGER, ":video" to video, ":now" to now)
            fun open(video: String) =
                storage.execSQL("INSERT INTO history (id, video, title, channel, name, seconds, opened, place, played, watched, short) VALUES ('$video', '$video', '', '', '', 0, 7, 0, 0, 0, 0)")
            fun pause(on: Boolean) = storage.execSQL("INSERT OR REPLACE INTO setting (name, value) VALUES ('PauseHistory', '$on')")

            show("a", 1)
            linger("a", 2)
            linger("a", 3)
            show("a", 4)
            pause(true)
            show("a", 5)
            show("b", 5)
            pause(false)
            assertEquals(listOf("A 0.1 0.0 2"), taught(), "shown twice, lingered at once")
            show("a", 6)
            assertEquals(listOf("A 0.0 0.1 6", "A 0.1 0.0 2"), taught())
            open("a")
            show("a", 7)
            open("c")
            show("c", 7)
            assertEquals(listOf("A 0.1 0.0 2"), taught(), "opened")
            assertEquals(listOf("a" to "3"), storage.rows("SELECT video, times FROM shown").map { it["video"] to it["times"] })
        }
    }

    @Test
    fun `a reminder moves along with its video until it was told`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            // Video, its start in the feed and when its reminder asks next. All were planned for 5.
            for ((video, start, at) in listOf(Triple("moved", "9", "5"), Triple("late", "5", "6"), Triple("told", "9", "NULL"), Triple("running", "NULL", "5"))) {
                storage.execSQL("INSERT INTO new_video (video, channel, title, published, short, start) VALUES ('$video', '', '', 0, 0, $start)")
                storage.execSQL("INSERT INTO reminder (video, title, channel, start, at) VALUES ('$video', '', '', 5, $at)")
            }
            storage.execSQL("INSERT INTO reminder (video, title, channel, start, at) VALUES ('not in the feed', '', '', 5, 5)")
            storage.execSQL(MOVE_REMINDERS)
            assertEquals(
                mapOf("moved" to listOf("9", "9"), "late" to listOf("5", "6"), "told" to listOf("5", null), "running" to listOf("5", "5"), "not in the feed" to listOf("5", "5")),
                storage.rows("SELECT * FROM reminder").associate { it["video"]!! to listOf(it["start"], it["at"]) },
            )
        }
    }

    @Test
    fun `the 5_000 titles learned last stay`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            storage.execSQL("WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 5001) INSERT INTO title SELECT i, 'old' FROM n")
            storage.execSQL("INSERT OR REPLACE INTO title VALUES ('1', 'new')")
            storage.execSQL(FORGET_TITLES)
            assertEquals(
                listOf(mapOf("count" to "5000", "first" to "3", "again" to "new")),
                storage.rows("SELECT count(*) AS count, min(CAST(video AS INTEGER)) FILTER (WHERE title = 'old') AS first, max(title) FILTER (WHERE video = '1') AS again FROM title"),
            )
        }
    }

    @Test
    fun `words how long a list is`() {
        for ((seconds, text) in listOf(0L to null, 5L to "1 min", 3_599L to "59 min", 3_600L to "1 h 0 min", 11_400L to "3 h 10 min")) assertEquals(text, duration(seconds))
    }

    @Test
    fun `a download goes once neither a list nor a hand keeps it`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            fun on(list: String, vararg videos: String) = videos.forEach { storage.execSQL("INSERT INTO kept (video, list, title, channel, seconds, since, position, gone, short) VALUES ('$it', '$list', '', '', 0, 0, 0, 0, 0)") }
            fun because(list: String, vararg videos: String) = videos.forEach { storage.execSQL("INSERT INTO kept_for VALUES ('$it', '$list')") }
            fun settle() = listOf(LISTS_ENDED, REASONS_ENDED, UNWANTED).forEach(storage::execSQL)
            fun wanted() = storage.rows("SELECT video FROM kept WHERE list = '$DOWNLOADS' AND NOT gone ORDER BY video").map { it["video"] }
            storage.execSQL("INSERT INTO own_list VALUES ('own', '', 0, 'Mine', 0)")
            storage.execSQL("INSERT INTO loaded_list VALUES ('own', 720, 1, NULL, NULL, NULL), ('Saved', 720, 1, NULL, NULL, NULL), ('PL', 720, 1, 'Title', NULL, NULL)")
            on("own", "a", "b", "c", "d")
            on("Saved", "b")
            on(DOWNLOADS, "a", "b", "c", "d", "e")
            because("own", "a", "b", "c", "d")
            because("Saved", "b")
            because(DOWNLOADS, "c")
            because("PL", "e")
            settle()
            assertEquals(listOf("a", "b", "c", "d", "e"), wanted())
            storage.execSQL("DELETE FROM kept WHERE list = 'own' AND video = 'a'")
            settle()
            assertEquals(listOf("b", "c", "d", "e"), wanted())
            storage.execSQL("DELETE FROM own_list")
            settle()
            assertEquals(listOf("b", "c", "e"), wanted())
            storage.execSQL("DELETE FROM loaded_list WHERE id = 'PL'")
            settle()
            assertEquals(listOf("b", "c"), wanted())
        }
    }

    @Test
    fun `a channel keeps its newest and not what was watched`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(23))
            storage.execSQL("INSERT INTO loaded_list VALUES ('UC1', 720, 1, 'One', NULL, NULL), ('UC2', 720, 0, 'Two', NULL, NULL), ('PL', 720, 1, 'List', NULL, NULL)")
            fun load(video: String, published: Int, since: Int, vararg lists: String) {
                storage.execSQL("INSERT INTO kept (video, list, title, channel, seconds, published, since, position, gone, short) VALUES ('$video', '$DOWNLOADS', '', '', 0, $published, $since, 0, 0, 0)")
                lists.forEach { storage.execSQL("INSERT INTO kept_for VALUES ('$video', '$it')") }
            }
            fun watch(video: String, opened: Int) = storage.execSQL("INSERT INTO history (id, video, title, channel, name, seconds, opened, place, played, watched, short) VALUES ('$video$opened', '$video', '', '', '', 0, $opened, 0, 0, 1, 0)")
            fun settle(newest: Int, before: Int) = listOf(LISTS_ENDED, REASONS_ENDED, OUTNUMBERED, WATCHED_BEFORE, UNWANTED).forEach { storage.execSQL(it.replace(":newest", "$newest").replace(":before", "$before")) }
            fun wanted() = storage.rows("SELECT video FROM kept WHERE NOT gone ORDER BY video").map { it["video"] }
            load("a", 4, 10, "UC1")
            load("b", 3, 9, "UC1")
            load("c", 2, 8, "UC1")
            load("d", 1, 7, "UC1", DOWNLOADS)
            load("e", 1, 6, "UC1", "PL")
            load("f", 1, 5, "UC2")
            settle(5, 0)
            assertEquals(listOf("a", "b", "c", "d", "e", "f"), wanted())
            settle(2, 0)
            assertEquals(listOf("a", "b", "d", "e", "f"), wanted())
            listOf("a", "d", "e", "f").forEach { watch(it, 20) }
            settle(2, 20)
            assertEquals(listOf("a", "b", "d", "e", "f"), wanted())
            settle(2, 21)
            assertEquals(listOf("b", "d", "e"), wanted())
            assertEquals(listOf("a", "b"), storage.rows("SELECT video FROM kept_for WHERE list = 'UC1' ORDER BY video").map { it["video"] })
            load("g", 0, 30, "UC2")
            watch("g", 20)
            settle(2, 25)
            assertEquals(listOf("b", "d", "e", "g"), wanted())
        }
    }

    @Test
    fun `a list only loads what it has not loaded before`() {
        BundledSQLiteDriver().open(":memory:").use { storage ->
            storage.create(schema(24))
            storage.execSQL("INSERT INTO loaded_list VALUES ('Saved', 720, 1, NULL, NULL, NULL), ('Liked', 720, 0, NULL, NULL, NULL)")
            for ((video, list, gone, short) in listOf(listOf("new", "Saved", 0, 0), listOf("short", "Saved", 0, 1), listOf("gone", "Saved", 1, 0), listOf("deleted", "Saved", 0, 0), listOf("other", "Liked", 0, 0))) {
                storage.execSQL("INSERT INTO kept (video, list, title, channel, seconds, since, position, gone, short) VALUES ('$video', '$list', '', '', 0, 0, 0, $gone, $short)")
            }
            storage.execSQL("INSERT INTO kept_for VALUES ('deleted', 'Saved')")
            fun arrived(hide: Int) = storage.rows(ARRIVED.replace(":hide", "$hide")).map { it["video"] }.toSet()
            assertEquals(setOf("new", "short"), arrived(0))
            assertEquals(setOf("new"), arrived(1))
        }
    }
}
