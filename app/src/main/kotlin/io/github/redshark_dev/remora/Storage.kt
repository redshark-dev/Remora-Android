package io.github.redshark_dev.remora

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** YouTube's channel ID is the key: it is the same on every device. */
@Entity(tableName = "subscription")
class Subscription(@PrimaryKey val channel: String, val name: String, val since: Long)

@Dao
interface Subscriptions {
    @Query("SELECT EXISTS(SELECT 1 FROM subscription WHERE channel = :channel)")
    fun contains(channel: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(subscription: Subscription)

    @Query("DELETE FROM subscription WHERE channel = :channel")
    fun remove(channel: String)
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

    @Query("SELECT * FROM kept WHERE shelf = :shelf ORDER BY since DESC")
    fun videos(shelf: Shelf): Flow<List<Kept>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun add(kept: List<Kept>)

    @Query("DELETE FROM kept WHERE video = :video AND shelf NOT IN (:shelves)")
    fun leaveOnly(video: String, shelves: Set<Shelf>)
}

@Database([Subscription::class, Kept::class], version = 2, autoMigrations = [AutoMigration(1, 2)])
abstract class Storage : RoomDatabase() {
    abstract fun subscriptions(): Subscriptions
    abstract fun library(): Library
}
