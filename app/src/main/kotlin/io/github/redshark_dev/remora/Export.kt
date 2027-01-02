package io.github.redshark_dev.remora

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.system.Os
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.exoplayer.source.ProgressiveMediaExtractor
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.inspector.MediaExtractorCompat
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.MuxerException
import androidx.media3.muxer.SeekableMuxerOutput
import io.github.redshark_dev.remora.youtube.Copy
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalExports = staticCompositionLocalOf<Exports> { error("No exports") }

/** Writes downloads as mp4 into a folder outside the app, one run at a time. */
class Exports(private val app: Remora) {
    private val scope = MainScope()
    private var work: Job? = null
    val place = Place(app, "export")

    /** The name of the folder, null until one was chosen. */
    var folder by mutableStateOf<String?>(null)
        private set

    /** How much of the run is written, null without one. */
    var share by mutableStateOf<Float?>(null)
        private set

    /** Changes only when a run starts or ends. */
    val running by derivedStateOf { share != null }

    /** For a moment, on the button. */
    var done by mutableStateOf(false)
        private set

    private class Full : IOException()

    /** Called once the first frame stands. */
    fun look() {
        scope.launch(Dispatchers.IO) {
            if (!running) place.deletePart()
            folder = place.name
        }
    }

    /** False if a folder has to be chosen first. */
    suspend fun ready() = withContext(Dispatchers.IO) { !place.gone() }

    suspend fun choose(tree: Uri) = withContext(Dispatchers.IO) {
        place.choose(tree)
        folder = place.name
    }

    fun start(videos: List<String>) {
        if (running) return
        val rows = app.downloads.rows.value
        val (there, missing) = videos.partition { rows[it]?.stage == Stage.Done }
        if (missing.isNotEmpty()) app.playback.message.value = Message(app.resources.getQuantityString(R.plurals.not_downloaded_yet, missing.size, missing.size))
        if (there.isEmpty()) return
        work?.cancel()
        done = false
        share = 0f
        work = scope.launch {
            try {
                val (reason, failed) = withContext(Dispatchers.IO) { export(there) }
                if (reason != null) app.playback.message.value = Message(app.getString(reason), retry = { start(failed) }.takeIf { reason != R.string.folder_gone })
                done = failed.isEmpty()
            } finally {
                share = null
            }
            delay(3.seconds)
            done = false
        }
        try {
            app.startForegroundService(Intent(app, ExportService::class.java))
        } catch (_: IllegalStateException) {
            // The app has just left the screen. It goes on for as long as Android lets it.
        }
    }

    fun cancel() {
        if (running) work?.cancel()
    }

    /** Those that failed, and why the last of them did. */
    @OptIn(UnstableApi::class)
    private suspend fun export(videos: List<String>): Pair<Int?, List<String>> {
        val sizes = videos.associateWith { app.downloads.rows.value[it]?.size ?: 0 }
        val all = sizes.values.sum().toFloat()
        var written = 0L
        @StringRes var reason: Int? = null
        val failed = videos.filter { id ->
            val before = written
            written += sizes.getValue(id)
            try {
                export(app.downloads.copies.whole(id) ?: throw IOException("$id is not whole")) { share = (before + it) / all }
                return@filter false
            } catch (_: Full) {
                reason = R.string.no_space_left
            } catch (_: IOException) {
                reason = failure()
            } catch (_: MuxerException) {
                reason = failure()
            } catch (_: RuntimeException) {
                // Whatever the app behind the folder throws arrives here, and that the run was cancelled.
                currentCoroutineContext().ensureActive()
                reason = failure()
            }
            true
        }
        return reason to failed
    }

    private fun failure() = if (place.gone()) R.string.folder_gone else R.string.export_failed

    private suspend fun export(copy: Copy, came: (Long) -> Unit) {
        val picture = Copy.PICTURE in copy.files
        val new = place.create(if (picture) "video/mp4" else "audio/mp4", "${fileName(copy.title).ifEmpty { copy.id }}.${if (picture) "mp4" else "m4a"}")
        try {
            val to = app.contentResolver.openFileDescriptor(new, "rw") ?: throw IOException("$new cannot be written")
            ParcelFileDescriptor.AutoCloseOutputStream(to).use {
                val disk = Os.fstatvfs(to.fileDescriptor)
                if (disk.f_blocks > 0 && disk.f_bavail * disk.f_frsize < copy.size) throw Full()
                join(app, copy.files.keys.map { name -> app.downloads.copies.file(copy.id, name) }, it, came)
            }
            place.finished()
        } catch (e: Exception) {
            place.deletePart()
            throw e
        }
    }
}

/** Puts the only track of each file into 1 mp4, as it is. [came] is told how many bytes are written. */
@OptIn(UnstableApi::class)
private suspend fun join(context: Context, files: List<File>, to: FileOutputStream, came: (Long) -> Unit) {
    // MediaExtractorCompat takes an error for the end of the file.
    var broken: Throwable? = null
    val sources = files.map { file ->
        val reader = BundledExtractorsAdapter(DefaultExtractorsFactory())
        val watched = object : ProgressiveMediaExtractor by reader {
            override fun read(next: PositionHolder) = try {
                reader.read(next)
            } catch (e: Throwable) {
                broken = e
                throw e
            }
        }
        MediaExtractorCompat(watched, DefaultDataSource.Factory(context)).apply { setDataSource(file.path) }
    }
    try {
        Mp4Muxer.Builder(SeekableMuxerOutput.of(to)).setSampleBatchingEnabled(true).build().use { muxer ->
            val tracks = sources.map {
                it.selectTrack(0)
                muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(it.getTrackFormat(0)))
            }
            val last = LongArray(sources.size)
            var written = 0L
            var told = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val next = sources.indices.filter { sources[it].sampleTrackIndex >= 0 }.minByOrNull { sources[it].sampleTime }
                broken?.let { throw IOException(it) }
                if (next == null) break
                val source = sources[next]
                val size = source.sampleSize.toInt()
                // The muxer keeps it until it writes the next second.
                val sample = ByteBuffer.allocate(size)
                source.readSampleData(sample, 0)
                muxer.writeSampleData(tracks[next], sample, BufferInfo(source.sampleTime, size, source.sampleFlags))
                last[next] = maxOf(last[next], source.sampleTime)
                source.advance()
                written += size
                if (written - told > TOLD) {
                    told = written
                    came(written)
                }
            }
            sources.forEachIndexed { i, it ->
                if (!atEnd(last[i], it.getTrackFormat(0).getLong(MediaFormat.KEY_DURATION, 0))) throw IOException("${files[i]} ends early")
            }
        }
    } finally {
        sources.forEach(MediaExtractorCompat::release)
    }
}

/** Zeros in a damaged mp4 count as a box up to the end of the file, so reading stops there without an error. */
fun atEnd(last: Long, length: Long) = last >= length - 2_000_000

/** Without what some storages refuse, and never hidden. */
fun fileName(title: String) = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex(" +"), " ").trim().trimStart('.', ' ')

/** Keeps the app awake while it exports. The work itself is that of [Exports]. */
class ExportService : Service() {
    private val exports get() = (application as Remora).exports
    private val scope = MainScope()
    private var showing: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) exports.cancel()
        channelForDownloads()
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (showing?.isActive != true) showing = scope.launch {
            val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "remora:export").apply { setReferenceCounted(false) }
            try {
                while (exports.running) {
                    awake.acquire(AWAKE_MS)
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
                    delay(SHOW_MS)
                }
            } finally {
                awake.release()
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification() = working(R.drawable.ic_export, getString(R.string.exporting))
        .setProgress(1_000, ((exports.share ?: 0f) * 1_000).toInt(), false)
        .addAction(
            Notification.Action.Builder(
                null,
                getString(R.string.cancel),
                PendingIntent.getService(this, 0, Intent(this, ExportService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE),
            ).build(),
        )
        .build()

    /** Android allows 6 hours a day, and ends the app if it goes on. */
    override fun onTimeout(startId: Int, type: Int) {
        exports.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val NOTIFICATION = 4
        const val CANCEL = "cancel"
        const val SHOW_MS = 1_000L
        const val AWAKE_MS = 30_000L
    }
}

/** In bytes, between 2 looks at the progress. */
private const val TOLD = 1_000_000L
