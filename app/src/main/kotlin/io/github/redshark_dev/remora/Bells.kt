package io.github.redshark_dev.remora

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.redshark_dev.remora.youtube.UPCOMING
import io.github.redshark_dev.remora.youtube.videoId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How often the feeds of the channels with a bell are loaded. */
enum class Interval(override val label: Int, val every: Duration) : Option {
    Quarter(R.string.every_15_minutes, 15.minutes),
    Hour(R.string.every_hour, 1.hours),
    Hours(R.string.every_3_hours, 3.hours),
}

val lookForVideos = Choice("LookForVideos", Interval.entries, Interval.Hour)

val LocalBells = staticCompositionLocalOf<Bells> { error("No bells") }

/** Tells the new videos of the channels with a bell. */
class Bells(private val app: Remora) {
    private val scope = MainScope()
    private val threads = Dispatchers.IO.limitedParallelism(4)
    private val subscriptions by lazy { app.storage.subscriptions() }

    /** The channels with a bell, null until the storage has answered. */
    var ringing by mutableStateOf<Set<String>?>(null)
        private set

    val channels by lazy { subscriptions.channels().map { all -> all.filter { it.left == null } } }

    fun load() {
        scope.launch { withContext(storage) { subscriptions }.ringing().collect { ringing = it.toSet() } }
        scope.launch {
            snapshotFlow {
                val channels = ringing
                if (!app.settings.known || channels == null) null
                else if (channels.isEmpty() || !app.settings[Switch.TellVideos]) Duration.ZERO
                else app.settings[lookForVideos].every
            }.filterNotNull().collect { withContext(storage) { plan(it.inWholeMilliseconds) } }
        }
    }

    private fun plan(every: Long) {
        val jobs = app.getSystemService(JobScheduler::class.java)
        val old = jobs.getPendingJob(JOB)
        if (every == 0L) return jobs.cancel(JOB)
        // Asking anew would start the time over.
        if (old?.intervalMillis == every) return
        // What came during a pause is not told.
        if (old == null) subscriptions.startBells(System.currentTimeMillis())
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(app, BellService::class.java)).setPeriodic(every).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    /** All of them without a [channel]. */
    fun ring(channel: String?, on: Boolean) {
        if (channel == null) app.settings[Switch.AllChannels] = on
        else if (!on && app.settings[Switch.AllChannels]) app.settings[Switch.AllChannels] = false
        scope.launch(storage) { subscriptions.ring(channel, if (on) System.currentTimeMillis() else null) }
    }

    /** Asks the storage for the settings, because Android may start the app only for this. */
    suspend fun look() = coroutineScope {
        val settings = app.storage.settings()
        val (channels, watched, shorts) = withContext(threads) {
            Triple(subscriptions.withBell(), app.storage.history().watched().toSet(), settings.on(Switch.TellShorts) && !settings.on(Switch.HideShorts))
        }
        val reminded = withContext(threads) { app.storage.reminders().all().toSet() }
        channels.forEach { channel ->
            launch(threads) {
                val waiting = subscriptions.newVideos(channel.channel).filterNot(NewVideo::watchable).map(NewVideo::video).toSet()
                runInterruptible { subscriptions.load(channel.channel, app.youtube) }
                val videos = subscriptions.newVideos(channel.channel)
                videos.untold(channel.bell ?: return@launch, waiting, watched, reminded, shorts).forEach { tell(it, channel.name) }
                videos.maxOfOrNull(NewVideo::published)?.let { subscriptions.told(channel.channel, it) }
            }
        }
    }

    private suspend fun tell(video: NewVideo, channel: String) {
        fun action(name: String, label: Int) = Notification.Action.Builder(
            null,
            app.getString(label),
            PendingIntent.getBroadcast(app, 0, Intent(name, link(video.video), app, BellReceiver::class.java), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        val kind = NotificationChannel("new_videos", app.getString(R.string.new_videos), NotificationManager.IMPORTANCE_DEFAULT)
        app.tell(kind, video.video, video.title, channel, video.published, app.picture(video.video), action(NEXT, R.string.next), action(SAVE, R.string.save))
    }

    /** Runs an action of the notification of a [video]. */
    suspend fun act(action: String?, video: String) {
        val kept = (withContext(storage) { subscriptions.newVideo(video) }?.result(System.currentTimeMillis()) ?: linked(video)).kept(null)
        if (action == NEXT) app.playback.queueQuietly(kept)
        else app.lists.write { change(listOf(kept), setOf(Shelf.Saved.name), emptySet(), System.currentTimeMillis()) }
        // Both are stored in order, so then theirs is, too.
        withContext(storage) {}
        app.getSystemService(NotificationManager::class.java).cancel(video, NOTIFICATION)
    }

    private companion object {
        const val JOB = 3
        const val NEXT = "next"
        const val SAVE = "save"
    }
}

private const val NOTIFICATION = 3

private fun link(video: String) = "https://youtu.be/$video".toUri()

suspend fun Remora.picture(video: String) =
    SingletonImageLoader.get(this).execute(ImageRequest.Builder(this).data("https://i.ytimg.com/vi_webp/$video/mqdefault.webp").allowHardware(false).build()).image?.toBitmap()

/** A tap opens the [video]. */
fun Remora.tell(kind: NotificationChannel, video: String, title: String, text: String, since: Long, picture: Bitmap?, vararg actions: Notification.Action) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(kind)
    manager.notify(
        video,
        NOTIFICATION,
        Notification.Builder(this, kind.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(picture)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(since)
            .setShowWhen(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(Intent.ACTION_VIEW, link(video), this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setActions(*actions)
            .build(),
    )
}

/** One that YouTube tells neither a length nor views of has yet to start, or it did not say so yet. */
private fun NewVideo.watchable() = short || if (length == null) views != null else length != UPCOMING

/** Those published after the [bell] was last heard, and those that were [waiting] to start until now. A reminder speaks for its video alone. */
fun List<NewVideo>.untold(bell: Long, waiting: Set<String>, watched: Set<String>, reminded: Set<String>, shorts: Boolean) =
    filter { it.watchable() && (it.published > bell || it.video in waiting) && it.video !in watched && it.video !in reminded && (shorts || !it.short) }

class BellService : JobService() {
    private val scope = MainScope()

    override fun onStartJob(job: JobParameters): Boolean {
        scope.launch {
            (application as Remora).bells.look()
            jobFinished(job, false)
        }
        return true
    }

    override fun onStopJob(job: JobParameters): Boolean {
        scope.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

class BellReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val video = videoId(intent.dataString ?: return) ?: return
        finishLater { (context.applicationContext as Remora).bells.act(intent.action, video) }
    }
}

fun BroadcastReceiver.finishLater(work: suspend () -> Unit) {
    val scope = MainScope()
    // Without a window nobody else tells the flows of the app that its state has changed.
    val writes = Snapshot.registerGlobalWriteObserver { scope.launch { Snapshot.sendApplyNotifications() } }
    val pending = goAsync()
    scope.launch {
        try {
            // Android waits 10 s.
            withTimeoutOrNull(8_000) { work() }
        } finally {
            writes.dispose()
            pending.finish()
        }
    }
}

/** Rings the bell of a channel, or of all without one. */
@Composable
fun rememberRing(): (channel: String?, on: Boolean) -> Unit {
    val bells = LocalBells.current
    val ask = rememberPermission()
    return { channel, on ->
        bells.ring(channel, on)
        if (on) ask()
    }
}

/** Asks Android for the permission to notify while it is missing. */
@Composable
fun rememberPermission(): () -> Unit {
    val message = LocalMessage.current
    val context = LocalContext.current
    val blocked = stringResource(R.string.notifications_blocked)
    val asks = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (!granted) message.value = Message(blocked, settings = { context.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName)) })
    }
    return {
        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) asks.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
