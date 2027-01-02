package io.github.redshark_dev.remora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Context.channelForDownloads() =
    getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(DOWNLOADS, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW))

/** Tells of work on the downloads that goes on without the app on the screen. */
fun Context.working(@DrawableRes icon: Int, title: String): Notification.Builder = Notification.Builder(this, DOWNLOADS)
    .setSmallIcon(icon)
    .setContentTitle(title)
    .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
    .setOngoing(true)
    .setOnlyAlertOnce(true)

/** Android runs it as a job. Before Android 14 there is none that lasts as long as a download, so there it is a foreground service. */
class DownloadService : JobService() {
    private val app get() = application as Remora
    private val downloads get() = app.downloads
    private val scope = MainScope()
    private var work: Job? = null

    override fun onCreate() {
        super.onCreate()
        channelForDownloads()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onStartJob(job: JobParameters): Boolean {
        work({ setNotification(job, NOTIFICATION, notification(), JOB_END_NOTIFICATION_POLICY_REMOVE) }) { jobFinished(job, false) }
        return true
    }

    override fun onStopJob(job: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        // Such a service keeps its network with the screen off, but not the processor.
        val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "remora:downloads").apply { setReferenceCounted(false) }
        if (work?.isActive != true) work({
            if (downloads.loading.value != null) awake.acquire(AWAKE_MS)
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
        }) {
            awake.release()
            stopSelf()
        }
        return START_STICKY
    }

    private fun work(show: () -> Unit, done: () -> Unit) {
        work = scope.launch {
            val showing = launch {
                while (true) {
                    show()
                    delay(SHOW_MS)
                }
            }
            downloads.run()
            showing.cancel()
            done()
            downloads.look()
        }
    }

    private fun notification(): Notification {
        val id = downloads.loading.value
        val video = downloads.wanted.value?.find { it.video == id }
        val size = downloads.rows.value[id]?.size ?: 0
        val text = downloads.waits.value?.let(::getString)
        return working(R.drawable.ic_download, video?.let(app.titles::named)?.title ?: getString(R.string.downloads))
            .setContentText(text)
            .setProgress(if (text == null) 1_000 else 0, if (size > 0) ((downloads.loaded[id] ?: 0) * 1_000 / size).toInt() else 0, id != null && size == 0L)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val NOTIFICATION = 2
        const val SHOW_MS = 1_000L
        const val AWAKE_MS = 30_000L
    }
}

/** Android runs it without the app. A download that takes longer than such a job goes on in the next one. */
class FindService : JobService() {
    private val scope = MainScope()

    override fun onStartJob(job: JobParameters): Boolean {
        scope.launch {
            (application as Remora).downloads.find()
            jobFinished(job, false)
        }
        return true
    }

    override fun onStopJob(job: JobParameters): Boolean {
        scope.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
