package io.github.redshark_dev.remora

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RenameColumn
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import io.github.redshark_dev.remora.youtube.Facts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/** YouTube's channel ID is the key: it is the same on every device. */
@Entity(tableName = "subscription")
class Subscription(
    @PrimaryKey val channel: String,
    val name: String,
    val since: Long,
    /** When its new videos were last loaded. */
    @ColumnInfo(defaultValue = "0") val loaded: Long = 0,
    val picture: String? = null,
    /** When it was unsubscribed. The row stays for a while, so undo brings back everything. */
    @ColumnInfo(name = "left_at") val left: Long? = null,
    /** Null without a bell, otherwise the time up to which its videos were told. */
    val bell: Long? = null,
    /** When it was tapped, null if that taught nothing. */
    val taught: Long? = null,
    /** The same for the bell. */
    val rung: Long? = null,
)

data class SubscribedChannel(val channel: String, val name: String, val picture: String?, @ColumnInfo(name = "left_at") val left: Long?)

/** The latest videos of the subscribed channels, gone with the subscription. */
@Entity(
    tableName = "new_video",
    foreignKeys = [ForeignKey(Subscription::class, ["channel"], ["channel"], ForeignKey.CASCADE)],
    indices = [Index("channel"), Index("published")],
)
class NewVideo(
    @PrimaryKey val video: String,
    val channel: String,
    val title: String,
    val published: Long,
    val short: Boolean,
    /** A word instead of a time while the video is live or has yet to start. */
    val length: String?,
    val views: String? = null,
    /** Known of a video that has yet to start, in milliseconds since 1970. */
    val start: Long? = null,
)

data class NewVideoOfChannel(val video: String, val channel: String, val name: String, val title: String, val published: Long, val short: Boolean, val length: String?, val views: String?, val picture: String?, val start: Long? = null)

const val PAUSED = "EXISTS(SELECT 1 FROM setting WHERE name = 'PauseHistory' AND value = 'true')"
const val REJOIN = "UPDATE subscription SET left_at = NULL, bell = CASE WHEN bell IS NOT NULL AND left_at > :now - 60000 THEN :now ELSE :bell END, " +
    "taught = CASE WHEN left_at > :now - 60000 THEN taught WHEN NOT $PAUSED THEN :now END, rung = CASE WHEN left_at > :now - 60000 THEN rung END WHERE channel = :channel AND left_at IS NOT NULL"
const val RING_BELLS = "UPDATE subscription SET bell = CASE WHEN :now IS NOT NULL THEN coalesce(bell, :now) END, " +
    "rung = CASE WHEN :now IS NULL THEN NULL WHEN bell IS NULL AND :channel IS NOT NULL AND NOT $PAUSED THEN :now ELSE rung END WHERE left_at IS NULL AND (:channel IS NULL OR channel = :channel)"

/** An import may know no more of a channel than its ID. */
const val LOADED = "UPDATE subscription SET loaded = :now, picture = coalesce(:picture, picture), name = CASE WHEN name = '' THEN coalesce(:name, '') ELSE name END WHERE channel = :channel"

@Dao
interface Subscriptions {
    @Query("SELECT EXISTS(SELECT 1 FROM subscription WHERE channel = :channel AND left_at IS NULL)")
    fun contains(channel: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(subscription: Subscription)

    @Query("UPDATE subscription SET left_at = :now WHERE channel = :channel")
    fun leave(channel: String, now: Long)

    /** A bell and what was taught come back only right after the channel was left. Otherwise it has the [bell] of a new one. */
    @Query(REJOIN)
    fun rejoin(channel: String, now: Long, bell: Long?)

    @Query("SELECT EXISTS(SELECT 1 FROM setting WHERE name = 'AllChannels' AND value = 'true')")
    fun allRing(): Boolean

    @Query("SELECT $PAUSED")
    fun paused(): Boolean

    @Transaction
    fun subscribe(channel: String, name: String, on: Boolean) {
        val now = System.currentTimeMillis()
        if (!on) return leave(channel, now)
        val bell = if (allRing()) now else null
        add(Subscription(channel, name, now, bell = bell, taught = if (paused()) null else now))
        rejoin(channel, now, bell)
    }

    /** All of them without a [channel], which teaches nothing. Those that have a bell keep what it has told. */
    @Query(RING_BELLS)
    fun ring(channel: String?, now: Long?)

    @Query("UPDATE subscription SET bell = :now WHERE bell IS NOT NULL")
    fun startBells(now: Long)

    @Query("UPDATE subscription SET bell = :until WHERE channel = :channel AND bell < :until")
    fun told(channel: String, until: Long)

    @Query("SELECT channel FROM subscription WHERE bell IS NOT NULL AND left_at IS NULL")
    fun ringing(): Flow<List<String>>

    @Query("SELECT * FROM subscription WHERE bell IS NOT NULL AND left_at IS NULL")
    fun withBell(): List<Subscription>

    @Query("DELETE FROM subscription WHERE left_at < :until")
    fun removeLeftBefore(until: Long)

    /** Includes the ones just left. */
    @Query("SELECT channel, name, picture, left_at FROM subscription ORDER BY name COLLATE LOCALIZED, channel")
    fun channels(): Flow<List<SubscribedChannel>>

    @Query("SELECT * FROM subscription WHERE channel = :channel")
    fun subscription(channel: String): Subscription?

    @Query("SELECT channel FROM subscription WHERE loaded <= :until AND left_at IS NULL")
    fun loadedUntil(until: Long): List<String>

    @Query(LOADED)
    fun loaded(channel: String, now: Long, picture: String?, name: String?): Int

    @Query("SELECT video, channel, name, title, published, short, length, views, picture, start FROM new_video JOIN subscription USING (channel) WHERE left_at IS NULL ORDER BY published DESC LIMIT 1000")
    fun newVideos(): Flow<List<NewVideoOfChannel>>

    @Query("SELECT * FROM new_video WHERE channel = :channel")
    fun newVideos(channel: String): List<NewVideo>

    @Query("SELECT video, channel, name, title, published, short, length, views, picture, start FROM new_video JOIN subscription USING (channel) WHERE video = :video")
    fun newVideo(video: String): NewVideoOfChannel?

    @Query("DELETE FROM new_video WHERE channel = :channel")
    fun forget(channel: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun add(videos: List<NewVideo>)

    @Query(MOVE_REMINDERS)
    fun moveReminders()

    /** Does nothing if the channel was removed while its videos loaded. */
    @Transaction
    fun replace(channel: String, videos: List<NewVideo>, now: Long, picture: String?, name: String?) {
        if (loaded(channel, now, picture, name) == 0) return
        forget(channel)
        add(videos)
        moveReminders()
    }
}

// One at a time, so quick taps are stored in their order.
val storage = Dispatchers.IO.limitedParallelism(1)

/** The lists that are always there. */
enum class Shelf { Saved, Liked, Disliked }

/** Taps the button of a shelf: a video on it leaves it, and nobody likes and dislikes the same video. */
fun Set<Shelf>.tapped(shelf: Shelf) = when (shelf) {
    in this -> this - shelf
    Shelf.Saved -> this + shelf
    Shelf.Liked -> this - Shelf.Disliked + shelf
    Shelf.Disliked -> this - Shelf.Liked + shelf
}

/** Holds what the list shows, so the library also opens without a connection. */
@Entity(tableName = "kept", primaryKeys = ["video", "list"])
data class Kept(
    val video: String,
    /** The name of a [Shelf], [DOWNLOADS] or the id of an [OwnList]. */
    val list: String,
    val title: String,
    val channel: String,
    /** 0 if unknown, as for a live video. */
    val seconds: Long,
    val thumbnail: String?,
    val since: Long,
    /** Only as exact as the age that YouTube tells. */
    val published: Long? = null,
    /** In "My order". A new one stands behind all that were moved, which count from 0. */
    @ColumnInfo(defaultValue = "0") val position: Long = since,
    /** Stays until its list closes, so it can be brought back. */
    @ColumnInfo(defaultValue = "0") val gone: Boolean = false,
    val short: Boolean = false,
    /** Null in rows from before version 13, and where YouTube does not tell it. */
    val channelId: String? = null,
    /** Whether putting it there counts for its channel. */
    @ColumnInfo(defaultValue = "0") val taught: Boolean = false,
) {
    /** Null until its title has loaded. */
    val length get() = seconds.takeIf { title.isNotEmpty() }

    fun told(facts: Facts) = copy(title = facts.title, channel = facts.channel, seconds = facts.seconds, published = facts.published, short = facts.short, channelId = facts.channelId)
}

enum class ListOrder { Mine, Latest, Oldest, Title, Channel, Length }

/** A list as a whole, wherever its videos are. */
sealed interface VideoList {
    val id: String
    val gone: Boolean
}

/** The order of [Shelf.Saved] is stored as one, too. */
@Entity(tableName = "own_list")
data class OwnList(
    @PrimaryKey override val id: String,
    val name: String,
    /** When a video was last added. */
    val used: Long,
    val order: ListOrder = ListOrder.Mine,
    /** Stays until the library opens again, so it can be brought back. */
    override val gone: Boolean = false,
) : VideoList

/** Only the way to it: its videos are loaded from YouTube each time. */
@Entity(tableName = "kept_playlist")
data class KeptPlaylist(
    @PrimaryKey override val id: String,
    val title: String,
    val channel: String?,
    val count: String?,
    val thumbnail: String?,
    val since: Long,
    /** Known once all of its videos were loaded. */
    val seconds: Long? = null,
    override val gone: Boolean = false,
) : VideoList

/** What a tile tells of a list, with the picture of its newest video. Its [seconds] are 0 while one is unknown. */
class Content(val list: String, val count: Int, val seconds: Long, val thumbnail: String?, val newest: Long)

@Dao
interface Library {
    /** Those with each of the [videos] on them. */
    @Query("SELECT list FROM kept WHERE video IN (:videos) AND NOT gone GROUP BY list HAVING count(*) = :count")
    fun lists(videos: List<String>, count: Int = videos.size): Flow<List<String>>

    @Query("SELECT * FROM kept WHERE list = :list")
    fun videos(list: String): Flow<List<Kept>>

    @Query("SELECT list, count(*) AS count, CASE WHEN sum(title = '') THEN 0 ELSE sum(seconds) END AS seconds, thumbnail, max(since) AS newest FROM kept WHERE NOT gone AND (NOT :hide OR video NOT IN ($SHORTS)) GROUP BY list")
    fun contents(hide: Boolean): Flow<List<Content>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun add(kept: List<Kept>)

    @Query("DELETE FROM kept WHERE video = :video AND list IN (:lists)")
    fun remove(video: String, lists: Set<String>)

    @Query(TELL)
    fun tell(video: String, title: String, channel: String, seconds: Long, published: Long?, short: Boolean, channelId: String)

    @Query(TELL_HISTORY)
    fun tellHistory(video: String, title: String, channel: String, seconds: Long, published: Long?, short: Boolean, channelId: String)

    @Transaction
    fun tell(facts: Map<String, Facts>) = facts.forEach { (video, it) ->
        tell(video, it.title, it.channel, it.seconds, it.published, it.short, it.channelId)
        tellHistory(video, it.title, it.channel, it.seconds, it.published, it.short, it.channelId)
    }

    @Query("SELECT $PAUSED")
    fun paused(): Boolean

    @Query("UPDATE own_list SET used = :now WHERE id IN (:lists)")
    fun use(lists: Set<String>, now: Long)

    /** Puts the videos on the lists [on] and takes them from the lists [off]. The first of them counts as the latest. A download only counts as gone, so its files are still there if it comes back. */
    @Transaction
    fun change(videos: List<Kept>, on: Set<String>, off: Set<String>, now: Long) {
        val taught = !paused()
        videos.forEachIndexed { index, video ->
            remove(video.video, off - DOWNLOADS)
            if (DOWNLOADS in off) mark(DOWNLOADS, listOf(video.video), true)
            put(video, on, now, index, taught)
        }
        if (DOWNLOADS in on) because(videos.map { KeptFor(it.video, DOWNLOADS) })
        use(on, now)
    }

    fun put(video: Kept, lists: Set<String>, now: Long, index: Int, taught: Boolean) =
        add(lists.filterNot { contains(video.video, it) }.map { video.copy(list = it, since = now - index, position = now + index, taught = taught) })

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun because(reasons: List<KeptFor>)

    @Query("DELETE FROM kept_for WHERE video = :video AND list = :list")
    fun noLonger(video: String, list: String)

    /** Downloads the [videos] as long as they are on the [list]. */
    @Transaction
    fun keep(videos: List<Kept>, list: String, now: Long) {
        videos.forEachIndexed { index, video ->
            // A download that was deleted is no longer there by hand.
            if (!contains(video.video, DOWNLOADS)) noLonger(video.video, DOWNLOADS)
            put(video, setOf(DOWNLOADS), now, index, false)
        }
        because(videos.map { KeptFor(it.video, list) })
    }

    @Query("SELECT * FROM loaded_list")
    fun loadedLists(): Flow<List<LoadedList>>

    @Upsert
    fun put(list: LoadedList)

    @Transaction
    fun load(list: LoadedList, videos: List<Kept>, now: Long) {
        put(list)
        keep(videos, list.id, now)
    }

    @Query("DELETE FROM loaded_list WHERE id = :list")
    fun unload(list: String)

    @Query("UPDATE loaded_list SET follows = :on WHERE id = :list")
    fun follow(list: String, on: Boolean)

    @Query("UPDATE loaded_list SET count = :count WHERE id = :list")
    fun counted(list: String, count: String?)

    @Query("SELECT video FROM kept_for WHERE list = :list")
    fun keptFor(list: String): List<String>

    /** The one of the list that wants the [video], null if it was loaded by hand. */
    @Query("SELECT quality FROM loaded_list JOIN kept_for ON id = list WHERE video = :video AND video NOT IN (SELECT video FROM kept_for WHERE list = '$DOWNLOADS') LIMIT 1")
    fun qualityOf(video: String): Int?

    @Query(LISTS_ENDED)
    fun endLists()

    @Query(REASONS_ENDED)
    fun endReasons()

    @Query(ARRIVED)
    fun arrived(hide: Boolean): List<Kept>

    @Query(OUTNUMBERED)
    fun dropOutnumbered(newest: Int)

    @Query(WATCHED_BEFORE)
    fun dropWatched(before: Long)

    @Query(UNWANTED)
    fun dropUnwanted()

    /** Brings the downloads in line with the lists on this device, and those of channels with how many are kept and until when. */
    @Transaction
    fun settle(hide: Boolean, now: Long, newest: Int, before: Long) {
        endLists()
        endReasons()
        arrived(hide).groupBy(Kept::list).forEach { (list, videos) -> keep(videos, list, now) }
        dropOutnumbered(newest)
        dropWatched(before)
        dropUnwanted()
    }

    @Query("SELECT EXISTS(SELECT 1 FROM kept WHERE video = :video AND list = :list AND NOT gone)")
    fun contains(video: String, list: String): Boolean

    @Transaction
    fun toggle(video: Kept, list: String, now: Long) {
        val lists = setOf(list)
        if (contains(video.video, list)) change(listOf(video), emptySet(), lists, now) else change(listOf(video), lists, emptySet(), now)
    }

    @Query("UPDATE kept SET gone = :gone WHERE list = :list AND video IN (:videos)")
    fun mark(list: String, videos: List<String>, gone: Boolean)

    @Query("UPDATE kept SET position = :position WHERE list = :list AND video = :video")
    fun place(list: String, video: String, position: Int)

    @Transaction
    fun arrange(list: String, videos: List<String>) = videos.forEachIndexed { position, video -> place(list, video, position) }

    @Query("SELECT * FROM own_list ORDER BY used DESC")
    fun own(): Flow<List<OwnList>>

    @Query("SELECT * FROM own_list WHERE id = :id")
    fun own(id: String): OwnList?

    @Upsert
    fun put(list: OwnList)

    @Transaction
    fun edit(id: String, how: OwnList.() -> OwnList) = put((own(id) ?: OwnList(id, "", 0)).how())

    @Query("SELECT * FROM kept_playlist ORDER BY since DESC")
    fun playlists(): Flow<List<KeptPlaylist>>

    @Upsert
    fun put(playlist: KeptPlaylist)

    @Query("UPDATE kept_playlist SET count = :count, seconds = :seconds WHERE id = :id")
    fun loaded(id: String, count: String?, seconds: Long?)

    @Query("DELETE FROM kept WHERE gone OR list IN (SELECT id FROM own_list WHERE gone)")
    fun forgetVideos()

    @Query("DELETE FROM own_list WHERE gone")
    fun forgetOwn()

    @Query("DELETE FROM kept_playlist WHERE gone")
    fun forgetPlaylists()

    @Transaction
    fun forgetGone() {
        forgetVideos()
        forgetOwn()
        forgetPlaylists()
    }

    @Query("DELETE FROM kept WHERE list = :list")
    fun empty(list: String)

    @Query("DELETE FROM kept WHERE list = :list AND gone")
    fun forgetGone(list: String)
}

/** Any row that knows it tells it for all of the same video. */
const val SHORTS = "SELECT video FROM kept WHERE short UNION SELECT video FROM queued WHERE short UNION SELECT video FROM history WHERE short " +
    "UNION SELECT video FROM new_video WHERE short UNION SELECT id FROM suggestion WHERE short"

/** A list that was downloaded as a whole. */
@Entity(tableName = "loaded_list")
data class LoadedList(
    @PrimaryKey val id: String,
    val quality: Int,
    /** Whether what comes onto it later is downloaded, too. */
    val follows: Boolean = true,
    /** Null for a list on this device, which knows its own. That of a channel is its name. */
    val title: String? = null,
    val thumbnail: String? = null,
    /** What YouTube told when all of it was last looked through. */
    val count: String? = null,
) {
    val channel get() = id.startsWith("UC")
}

/** Why a video is downloaded: for the [list], or by hand if that is [DOWNLOADS]. Stays when the download is deleted, so the list does not load it again. */
@Entity(tableName = "kept_for", primaryKeys = ["video", "list"])
data class KeptFor(val video: String, val list: String)

const val LISTS_ENDED = "DELETE FROM loaded_list WHERE title IS NULL AND id NOT IN ('Saved', 'Liked') AND id NOT IN (SELECT id FROM own_list)"

/** What somebody takes out of a playlist on YouTube stays. */
const val REASONS_ENDED = "DELETE FROM kept_for WHERE list != '$DOWNLOADS' AND list NOT IN (SELECT id FROM loaded_list) " +
    "OR list NOT IN (SELECT id FROM loaded_list WHERE title IS NOT NULL) AND NOT EXISTS (SELECT 1 FROM kept WHERE kept.video = kept_for.video AND kept.list = kept_for.list)"
const val ARRIVED = "SELECT kept.* FROM kept JOIN loaded_list ON id = list WHERE follows AND loaded_list.title IS NULL AND NOT gone " +
    "AND NOT EXISTS (SELECT 1 FROM kept_for WHERE kept_for.video = kept.video AND kept_for.list = kept.list) AND (NOT :hide OR video NOT IN ($SHORTS)) ORDER BY since DESC"

/** Loses its reason, unlike one that was [watched][WATCHED_BEFORE]: it is no longer among the newest, so nothing loads it again. */
const val OUTNUMBERED = "DELETE FROM kept_for WHERE list || video IN (SELECT id FROM " +
    "(SELECT kept_for.list || kept.video AS id, row_number() OVER (PARTITION BY kept_for.list ORDER BY published DESC, since DESC) AS place " +
    "FROM kept_for JOIN kept ON kept.video = kept_for.video WHERE kept.list = '$DOWNLOADS' AND NOT gone AND kept_for.list GLOB 'UC*') WHERE place > :newest)"
const val WATCHED_BEFORE = "UPDATE kept SET gone = 1 WHERE list = '$DOWNLOADS' AND NOT gone AND since < :before AND video IN (SELECT video FROM history WHERE watched AND opened < :before) " +
    "AND video IN (SELECT video FROM kept_for WHERE list GLOB 'UC*') AND video NOT IN (SELECT video FROM kept_for WHERE list NOT GLOB 'UC*')"
const val UNWANTED = "UPDATE kept SET gone = 1 WHERE list = '$DOWNLOADS' AND NOT gone AND video NOT IN (SELECT video FROM kept_for)"

/** To every row that knows no more than its ID. */
const val TELL = "UPDATE kept SET title = :title, channel = :channel, seconds = :seconds, published = :published, short = :short, channelId = :channelId WHERE video = :video AND title = ''"
const val TELL_HISTORY = "UPDATE history SET title = :title, name = :channel, seconds = :seconds, published = :published, short = :short, channel = :channelId WHERE video = :video AND title = ''"

/** What was tapped on a post, for YouTube counts only votes of an account. */
@Entity(tableName = "post_tap")
data class PostTap(@PrimaryKey val post: String, val thumb: Shelf? = null, val choice: Int? = null)

@Dao
interface PostTaps {
    @Query("SELECT * FROM post_tap")
    fun all(): List<PostTap>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(tap: PostTap)
}

@Dao
interface StoredQueue {
    @Query("SELECT * FROM queued ORDER BY position")
    fun all(): List<Queued>

    @Query("DELETE FROM queued")
    fun clear()

    @Insert
    fun add(videos: List<Queued>)

    @Transaction
    fun replace(videos: List<Queued>) {
        clear()
        add(videos)
    }
}

@Dao
interface KnownShorts {
    @Query(SHORTS)
    fun all(): Flow<List<String>>

    @Query("UPDATE kept SET short = 1 WHERE video = :video AND NOT short")
    fun inLists(video: String)

    @Query("UPDATE history SET short = 1 WHERE video = :video AND NOT short")
    fun inHistory(video: String)

    @Query("UPDATE suggestion SET short = 1 WHERE id = :video AND NOT short")
    fun inFeed(video: String)

    @Transaction
    fun learn(video: String) {
        inLists(video)
        inHistory(video)
        inFeed(video)
    }
}

@RenameColumn("kept", "shelf", "list")
class ShelvesAreLists : AutoMigrationSpec

/** Until then every download was one by hand. */
class DownloadsHaveReasons : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) = connection.execSQL("INSERT INTO kept_for SELECT video, list FROM kept WHERE list = '$DOWNLOADS'")
}

/** By hand, for an embedded column can state no default. */
val tellsShorts = object : Migration(11, 12) {
    override fun migrate(connection: SQLiteConnection) =
        listOf("kept", "queued", "history", "suggestion").forEach { connection.execSQL("ALTER TABLE $it ADD COLUMN short INTEGER NOT NULL DEFAULT 0") }
}

@Database(
    [Subscription::class, Kept::class, OwnList::class, KeptPlaylist::class, NewVideo::class, PostTap::class, Queued::class, Opening::class, Setting::class, Preference::class, Suggestion::class, Skipped::class, Searched::class, Word::class, Download::class, Reminder::class, SharedVideo::class, ShownVideo::class, LoadedList::class, KeptFor::class, Title::class],
    version = 24,
    autoMigrations = [
        AutoMigration(1, 2),
        AutoMigration(2, 3),
        AutoMigration(3, 4),
        AutoMigration(4, 5),
        AutoMigration(5, 6, ShelvesAreLists::class),
        AutoMigration(6, 7),
        AutoMigration(7, 8),
        AutoMigration(8, 9),
        AutoMigration(9, 10),
        AutoMigration(10, 11),
        AutoMigration(12, 13),
        AutoMigration(13, 14),
        AutoMigration(14, 15),
        AutoMigration(15, 16),
        AutoMigration(16, 17),
        AutoMigration(17, 18),
        AutoMigration(18, 19),
        AutoMigration(19, 20),
        AutoMigration(20, 21),
        AutoMigration(21, 22, DownloadsHaveReasons::class),
        AutoMigration(22, 23),
        AutoMigration(23, 24),
    ],
)
abstract class Storage : RoomDatabase() {
    abstract fun shorts(): KnownShorts
    abstract fun subscriptions(): Subscriptions
    abstract fun library(): Library
    abstract fun posts(): PostTaps
    abstract fun queue(): StoredQueue
    abstract fun history(): History
    abstract fun skipped(): SkippedTime
    abstract fun searches(): StoredSearches
    abstract fun settings(): Settings
    abstract fun preferences(): Preferences
    abstract fun feed(): StoredFeed
    abstract fun stocks(): Stocks
    abstract fun downloads(): StoredDownloads
    abstract fun reminders(): StoredReminders
    abstract fun titles(): StoredTitles
}
