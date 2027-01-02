package io.github.redshark_dev.remora

import android.app.UiModeManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.sqlite.driver.AndroidSQLiteDriver
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Callable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException

/** How often a backup is saved without being asked for. */
enum class Often(override val label: Int, val every: Duration?) : Option {
    Off(R.string.off, null),
    Day(R.string.every_day, 1.days),
    Week(R.string.every_week, 7.days),
}

val saveByItself = Choice("SaveByItself", Often.entries)

/** Where backups go by themselves, and how the [last] one went. */
data class Folder(val name: String, val last: Long?, val trouble: Trouble?)

enum class Trouble(@param:StringRes val label: Int) { Gone(R.string.folder_gone), Failed(R.string.saving_failed) }

val LocalBackup = staticCompositionLocalOf<Backup> { error("No backup") }

/** Saves a copy of the storage and takes over what such a file holds. */
class Backup(private val app: Remora) {
    private val scope = MainScope()
    private val turn = Mutex()

    val place = Place(app, "backup")
    private val notes get() = place.notes

    /** Null until one was chosen. */
    var folder by mutableStateOf<Folder?>(null)
        private set

    var saving by mutableStateOf(false)
        private set

    /** For a moment, on the button. */
    var saved by mutableStateOf(false)
        private set
    var reading by mutableStateOf(false)
        private set

    /** What the import page shows. */
    var found by mutableStateOf<Found?>(null)
        private set

    class Found(@param:StringRes val title: Int, val stock: Stock, val new: Stock) {
        var parts by mutableStateOf(Part.entries.toSet())
        val held = Part.entries.filter { if (it == Part.Settings) stock.settings != null else stock.count(it) > 0 }
    }

    private class Unreadable(@param:StringRes val reason: Int) : Exception()

    fun save(to: Uri) {
        if (saving) return
        saving = true
        scope.launch {
            saved = attempt(R.string.saving_failed, { save(to) }) { turn.withLock { write(to) } } != null
            saving = false
            delay(3.seconds)
            saved = false
        }
    }

    private suspend fun write(to: Uri) {
        val copy = File(app.cacheDir, "backup.db")
        withContext(storage) {
            copy.delete()
            app.storage.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(copy.path))
        }
        withContext(Dispatchers.IO) {
            (app.contentResolver.openOutputStream(to, "wt") ?: throw IOException("$to cannot be written")).use { out -> copy.inputStream().use { it.copyTo(out) } }
            copy.delete()
        }
    }

    /** Android forgets the job when the app is stopped by force, so every start asks for it. */
    fun plan() {
        val every = app.settings[saveByItself].every
        scope.launch(storage) {
            folder = folder()
            val jobs = app.getSystemService(JobScheduler::class.java)
            when {
                every == null -> jobs.cancel(JOB)
                // Asking anew would start the time over.
                jobs.getPendingJob(JOB)?.intervalMillis != every.inWholeMilliseconds -> jobs.schedule(
                    JobInfo.Builder(JOB, ComponentName(app, BackupService::class.java)).setPeriodic(every.inWholeMilliseconds).setRequiresDeviceIdle(true).setPersisted(true).build(),
                )
            }
        }
    }

    private fun folder() = place.name?.let { name ->
        Folder(name, notes.getLong(LAST, 0).takeIf { it > 0 }, Trouble.entries.find { it.name == notes.getString(TROUBLE, null) })
    }

    fun choose(tree: Uri) {
        scope.launch {
            turn.withLock {
                withContext(Dispatchers.IO) {
                    place.choose(tree)
                    folder = folder()
                }
            }
            saveByItself()
        }
    }

    fun again() {
        scope.launch { saveByItself() }
    }

    /** False if another try may help. */
    suspend fun saveByItself() = turn.withLock {
        withContext(Dispatchers.IO) {
            if (place.name == null) return@withContext true
            place.deletePart()
            val trouble = try {
                val new = place.create(BACKUP_TYPE, "remora-auto-${LocalDate.now()}.db")
                write(new)
                val written = notes.getString(WRITTEN, null).orEmpty().lines().filter(String::isNotEmpty) + new.toString()
                place.finished()
                notes.edit {
                    remove(TROUBLE)
                    putLong(LAST, System.currentTimeMillis())
                    putString(WRITTEN, written.takeLast(KEPT).joinToString("\n"))
                }
                written.dropLast(KEPT).forEach { place.delete(it.toUri()) }
                null
            } catch (_: IOException) {
                trouble()
            } catch (_: RuntimeException) {
                // Whatever the app behind the folder throws arrives here.
                trouble()
            }
            folder = folder()
            trouble != Trouble.Failed
        }
    }

    private fun trouble(): Trouble {
        place.deletePart()
        val trouble = if (place.gone()) Trouble.Gone else Trouble.Failed
        notes.edit { putString(TROUBLE, trouble.name) }
        return trouble
    }

    fun read(from: List<Uri>) {
        if (reading) return
        reading = true
        scope.launch {
            found = attempt(R.string.reading_failed, { read(from) }) {
                withContext(Dispatchers.IO) {
                    val (title, stock) = try {
                        stockOf(from)
                    } catch (_: IllegalArgumentException) {
                        // Names in a zip that are not in UTF-8, or broken JSON.
                        throw Unreadable(R.string.unknown_file)
                    } catch (_: SAXException) {
                        throw Unreadable(R.string.unknown_file)
                    } catch (_: SQLException) {
                        throw Unreadable(R.string.unknown_file)
                    }
                    if (stock == Stock()) throw Unreadable(R.string.unknown_file)
                    Found(title, stock, stock.newTo(app.storage.stocks().all()))
                }
            }
            reading = false
        }
    }

    private fun open(from: Uri) = app.contentResolver.openInputStream(from) ?: throw IOException("$from cannot be read")

    private fun starts(from: Uri, with: String) = open(from).use { file -> with.all { file.read() == it.code } }

    /** With the title of the import page. */
    private fun stockOf(from: List<Uri>): Pair<Int, Stock> {
        val single = from.singleOrNull()
        return when {
            from.all { starts(it, "PK\u0003\u0004") } -> single?.let { open(it).buffered().use(::zipIn) } ?: (R.string.import_from_takeout to takeoutIn(from))
            single == null -> throw Unreadable(R.string.unknown_file)
            // The backups Grayjay writes by itself are zips behind 8 bytes of its own.
            starts(single, "\u0011\"3DGJ\u0001\u0000") -> open(single).buffered().use { file ->
                repeat(8) { file.read() }
                zipIn(file)
            } ?: throw Unreadable(R.string.unknown_file)
            starts(single, "\u0011\"3D") -> throw Unreadable(R.string.locked_backup)
            starts(single, "{") || starts(single, "[") -> open(single).use { jsonIn(it, System.currentTimeMillis()) }
            starts(single, "SQLite format 3") -> R.string.import_from_remora to open(single).use { copied(it, ::stockIn) }
            else -> open(single).use { textIn(it, app.nameOf(single).orEmpty().substringBeforeLast('.'), System.currentTimeMillis()) }
        }
    }

    private fun zipIn(zip: InputStream) = zipIn(zip, System.currentTimeMillis()) { database, read ->
        copied(database) { file -> AndroidSQLiteDriver().open(file.path).use(read) }
    }

    /** Google splits a large export. */
    private fun takeoutIn(zips: List<Uri>): Stock {
        val languages = app.resources.configuration.locales
        val takeout = Takeout(System.currentTimeMillis(), ZoneId.systemDefault(), List(languages.size(), languages::get))
        zips.forEach { zip -> open(zip).buffered().use(takeout::read) }
        return takeout.stock() ?: throw Unreadable(R.string.unknown_file)
    }

    private fun copied(database: InputStream, read: (File) -> Stock): Stock {
        val file = File(app.cacheDir, "import.db")
        try {
            file.outputStream().use { database.copyTo(it) }
            return read(file)
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    /** Room brings an older one up to date, like the storage itself after an update. */
    private fun stockIn(file: File): Stock {
        val version = versionOf(file) ?: throw Unreadable(R.string.unknown_file)
        if (version > app.storage.openHelper.readableDatabase.version) throw Unreadable(R.string.newer_backup)
        val backup = app.openStorage(file.path)
        return try {
            backup.stocks().all()
        } catch (_: RuntimeException) {
            throw Unreadable(R.string.unknown_file)
        } finally {
            backup.close()
        }
    }

    /** Null if it is no backup of this app. */
    private fun versionOf(file: File) = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { found ->
            val tables = found.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { generateSequence { if (it.moveToNext()) it.getString(0) else null }.toSet() }
            found.version.takeIf { tables.containsAll(listOf("subscription", "kept", "setting")) }
        }
    } catch (_: SQLException) {
        null
    }

    fun forget() {
        found = null
    }

    fun take(found: Found) {
        Steps.add(Step.FileImported)
        forget()
        val wanted = found.stock.only(found.parts)
        scope.launch {
            // The device may have changed while the page was open.
            val (old, new) = attempt(R.string.import_failed, { take(found) }) {
                withContext(storage) {
                    app.storage.runInTransaction(Callable {
                        val old = app.storage.stocks().all()
                        val new = wanted.newTo(old).also(app.storage.stocks()::add)
                        if (Switch.AllChannels.of((new.settings ?: old.settings)?.get(Switch.AllChannels.name))) app.storage.subscriptions().ring(null, System.currentTimeMillis())
                        old to new
                    })
                }
            } ?: return@launch
            changed(new.settings)
            val undo = {
                scope.launch {
                    withContext(storage) {
                        app.storage.stocks().remove(new)
                        old.subscriptions.filter { it.bell == null }.forEach { app.storage.subscriptions().ring(it.channel, null) }
                    }
                    changed(old.settings.takeIf { new.settings != null })
                }
                Unit
            }
            app.playback.message.value = Message(told(new), undo = undo.takeIf { new != Stock() })
        }
    }

    /** The parts of the app that do not watch the storage. */
    private fun changed(settings: Map<String, String>?) {
        app.playback.askSubscriptions()
        if (settings == null) return
        app.settings.replace(settings)
        plan()
        app.getSystemService(UiModeManager::class.java).setApplicationNightMode(app.settings[theme].night)
    }

    private fun told(new: Stock): String {
        val added = listOf(Part.Subscriptions to R.plurals.channels, Part.History to R.plurals.count, Part.Lists to R.plurals.count_lists)
            .map { (part, words) -> new.count(part) to words }.filter { it.first > 0 }
            .joinToString { (count, words) -> app.resources.getQuantityString(words, count, count) }
        return listOfNotNull(
            if (added.isEmpty()) null else app.getString(R.string.added, added),
            if (new.settings == null) null else app.getString(R.string.settings_replaced),
        ).joinToString(". ").ifEmpty { app.getString(R.string.nothing_new) }
    }

    private suspend fun <T : Any> attempt(@StringRes failure: Int, again: () -> Unit, work: suspend () -> T): T? {
        app.playback.message.value = try {
            return work()
        } catch (e: Unreadable) {
            Message(app.getString(e.reason))
        } catch (_: IOException) {
            Message(app.getString(failure), again)
        } catch (_: SecurityException) {
            Message(app.getString(failure), again)
        } catch (_: SQLException) {
            Message(app.getString(failure), again)
        }
        return null
    }
}

/** Android runs it while nobody uses the phone. */
class BackupService : JobService() {
    override fun onStartJob(job: JobParameters): Boolean {
        MainScope().launch { jobFinished(job, !(application as Remora).backup.saveByItself()) }
        return true
    }

    override fun onStopJob(job: JobParameters) = true
}

const val BACKUP_TYPE = "application/octet-stream"

/** So many that the app saved by itself stay. */
private const val KEPT = 5
private const val JOB = 1
private const val WRITTEN = "written"
private const val LAST = "last"
private const val TROUBLE = "trouble"
