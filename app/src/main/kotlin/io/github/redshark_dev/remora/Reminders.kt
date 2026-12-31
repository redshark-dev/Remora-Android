package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.redshark_dev.remora.youtube.Facts
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Of a video that starts later. */
@Entity(tableName = "reminder")
data class Reminder(
    @PrimaryKey val video: String,
    val title: String,
    val channel: String,
    val start: Long,
    /** When to ask whether it has started. Null once it was told; the row stays for a while, so that no bell tells it again. */
    val at: Long? = start,
)

/** To where the feed says that their videos start now. */
const val MOVE_REMINDERS = "UPDATE reminder SET start = (SELECT start FROM new_video WHERE video = reminder.video), at = (SELECT start FROM new_video WHERE video = reminder.video) " +
    "WHERE at IS NOT NULL AND EXISTS(SELECT 1 FROM new_video WHERE video = reminder.video AND start != reminder.start)"

@Dao
interface StoredReminders {
    @Query("SELECT video FROM reminder")
    fun all(): List<String>

    @Query("SELECT * FROM reminder WHERE at IS NOT NULL")
    fun open(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminder WHERE at <= :now")
    fun due(now: Long): List<Reminder>

    @Query("SELECT min(at) FROM reminder")
    fun next(): Long?

    @Upsert
    fun put(reminder: Reminder)

    @Query("DELETE FROM reminder WHERE video = :video")
    fun remove(video: String)

    @Query("UPDATE reminder SET start = :start, at = :start WHERE video = :video AND at IS NOT NULL AND start != :start")
    fun move(video: String, start: Long)

    @Query("DELETE FROM reminder WHERE video = :video AND at = :at")
    fun take(video: String, at: Long): Int

    /** Does nothing if the [old] one was taken back or moved in the meantime. */
    @Transaction
    fun replace(old: Reminder, new: Reminder?): Boolean {
        if (take(old.video, old.at ?: return false) == 0) return false
        new?.let(::put)
        return true
    }

    @Query("DELETE FROM reminder WHERE at IS NULL AND start < :until")
    fun forgetTold(until: Long)
}

/** Whether a video that should have begun at [start] is no longer waited for. */
fun givenUp(start: Long, now: Long = System.currentTimeMillis()) = now - start > DAY

/** What becomes of a reminder that is due: it was told, asks again later, or goes. The facts are null if the video is gone, and a failure if YouTube did not answer. */
fun Reminder.asked(answer: Result<Facts?>, now: Long): Reminder? {
    // It may well have started, and waiting for a connection would tell it too late.
    val facts = answer.getOrElse { return copy(at = null) } ?: return null
    val planned = facts.start ?: return copy(title = facts.title, start = if (at == start) start else now, at = null)
    return if (givenUp(planned, now)) null
    else copy(title = facts.title, start = planned, at = if (planned > now) planned else now + (now - planned).coerceIn(MINUTE, HOUR))
}

val LocalReminders = staticCompositionLocalOf<Reminders> { error("No reminders") }

/** Tells videos once they have started. */
class Reminders(private val app: Remora) {
    private val scope = MainScope()
    private val stored by lazy { app.storage.reminders() }

    /** Those with a reminder that was not told yet. */
    var videos by mutableStateOf(emptySet<String>())
        private set

    fun load() {
        scope.launch {
            withContext(storage) { stored }.open().collect { open ->
                videos = open.mapTo(mutableSetOf(), Reminder::video)
                withContext(storage) { plan() }
            }
        }
    }

    fun remind(reminder: Reminder, on: Boolean) {
        scope.launch(storage) { if (on) stored.put(reminder) else stored.remove(reminder.video) }
    }

    fun move(video: String, start: Long) {
        scope.launch(storage) { stored.move(video, start) }
    }

    /** 1 alarm for all of them. Lint does not know that USE_EXACT_ALARM is enough. */
    @SuppressLint("MissingPermission")
    private fun plan() {
        val alarms = app.getSystemService(AlarmManager::class.java)
        val look = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val next = stored.next() ?: return alarms.cancel(look)
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, look)
    }

    /** Asks for all that are due, and plans the next time. */
    suspend fun look() {
        val due = withContext(storage) { stored.due(System.currentTimeMillis()) }
        coroutineScope { due.forEach { launch(Dispatchers.IO) { look(it) } } }
        withContext(storage) {
            stored.forgetTold(System.currentTimeMillis() - 7 * DAY)
            plan()
        }
    }

    private suspend fun look(reminder: Reminder) {
        val answer = withTimeoutOrNull(4_000) {
            try {
                Result.success(runInterruptible { app.youtube.facts(reminder.video) })
            } catch (e: IOException) {
                Result.failure(e)
            }
        } ?: Result.failure(IOException())
        val now = reminder.asked(answer, System.currentTimeMillis())
        if (!withContext(storage) { stored.replace(reminder, now) } || now == null || now.at != null) return
        val picture = withTimeoutOrNull(2_000) { app.picture(now.video) }
        val kind = NotificationChannel("reminders", app.getString(R.string.planned_videos), NotificationManager.IMPORTANCE_HIGH)
        app.tell(kind, now.video, now.title, app.getString(R.string.starts_now, now.channel), now.start, picture)
    }
}

/** Runs for the alarm, and after a restart or an update of the app, for Android forgets alarms with both. Whoever calls it only makes it look. */
@SuppressLint("UnsafeProtectedBroadcastReceiver")
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = finishLater { (context.applicationContext as Remora).reminders.look() }
}
