package io.github.redshark_dev.remora

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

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

@Database([Subscription::class], version = 1)
abstract class Storage : RoomDatabase() {
    abstract fun subscriptions(): Subscriptions
}
