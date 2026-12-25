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
import androidx.room.RoomDatabase
import androidx.room.Transaction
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
)

data class NewVideoOfChannel(val video: String, val name: String, val title: String, val published: Long, val length: String?)

@Dao
interface Subscriptions {
    @Query("SELECT EXISTS(SELECT 1 FROM subscription WHERE channel = :channel AND left_at IS NULL)")
    fun contains(channel: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(subscription: Subscription)

    @Query("UPDATE subscription SET left_at = :now WHERE channel = :channel")
    fun leave(channel: String, now: Long)

    @Query("UPDATE subscription SET left_at = NULL WHERE channel = :channel")
    fun rejoin(channel: String)

    @Transaction
    fun subscribe(channel: String, name: String, on: Boolean) {
        val now = System.currentTimeMillis()
        if (!on) return leave(channel, now)
        add(Subscription(channel, name, now))
        rejoin(channel)
    }

    @Query("DELETE FROM subscription WHERE left_at < :until")
    fun removeLeftBefore(until: Long)

    /** Includes the ones just left. */
    @Query("SELECT channel, name, picture, left_at FROM subscription ORDER BY name COLLATE LOCALIZED, channel")
    fun channels(): Flow<List<SubscribedChannel>>

    @Query("SELECT * FROM subscription WHERE channel = :channel")
    fun subscription(channel: String): Subscription?

    @Query("SELECT channel FROM subscription WHERE loaded <= :until AND left_at IS NULL")
    fun loadedUntil(until: Long): List<String>

    @Query("UPDATE subscription SET loaded = :now, picture = coalesce(:picture, picture) WHERE channel = :channel")
    fun loaded(channel: String, now: Long, picture: String?): Int

    @Query("SELECT video, name, title, published, length FROM new_video JOIN subscription USING (channel) WHERE left_at IS NULL ORDER BY published DESC LIMIT 1000")
    fun newVideos(): Flow<List<NewVideoOfChannel>>

    @Query("SELECT * FROM new_video WHERE channel = :channel")
    fun newVideos(channel: String): List<NewVideo>

    @Query("DELETE FROM new_video WHERE channel = :channel")
    fun forget(channel: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun add(videos: List<NewVideo>)

    /** Does nothing if the channel was removed while its videos loaded. */
    @Transaction
    fun replace(channel: String, videos: List<NewVideo>, now: Long, picture: String?) {
        if (loaded(channel, now, picture) == 0) return
        forget(channel)
        add(videos)
    }
}

enum class Shelf { Saved, Liked, Disliked }

/** Taps the button of a shelf: a video on it leaves it, and nobody likes and dislikes the same video. */
fun Set<Shelf>.tapped(shelf: Shelf) = when (shelf) {
    in this -> this - shelf
    Shelf.Saved -> this + shelf
    Shelf.Liked -> this - Shelf.Disliked + shelf
    Shelf.Disliked -> this - Shelf.Liked + shelf
}

/** Holds what the list shows, so the library also opens without a connection. */
@Entity(tableName = "kept", primaryKeys = ["video", "shelf"])
class Kept(
    val video: String,
    val shelf: Shelf,
    val title: String,
    val channel: String,
    val seconds: Long,
    val thumbnail: String?,
    val since: Long,
)

@Dao
interface Library {
    @Query("SELECT shelf FROM kept WHERE video = :video")
    fun shelves(video: String): List<Shelf>

    @Query("SELECT * FROM kept ORDER BY since DESC")
    fun videos(): Flow<List<Kept>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(kept: List<Kept>)

    @Query("DELETE FROM kept WHERE video = :video AND shelf NOT IN (:shelves)")
    fun leaveOnly(video: String, shelves: Set<Shelf>)
}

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

@Database([Subscription::class, Kept::class, NewVideo::class, PostTap::class], version = 5, autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4), AutoMigration(4, 5)])
abstract class Storage : RoomDatabase() {
    abstract fun subscriptions(): Subscriptions
    abstract fun library(): Library
    abstract fun posts(): PostTaps
}
