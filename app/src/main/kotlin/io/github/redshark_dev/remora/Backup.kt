package io.github.redshark_dev.remora

import android.app.UiModeManager
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.sqlite.driver.AndroidSQLiteDriver
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalBackup = staticCompositionLocalOf<Backup> { error("No backup") }

/** Saves a copy of the storage and takes over what such a file holds. */
class Backup(private val app: Remora) {
    private val scope = MainScope()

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
            val copy = File(app.cacheDir, "backup.db")
            saved = attempt(R.string.saving_failed, { save(to) }) {
                withContext(storage) {
                    copy.delete()
                    app.storage.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(copy.path))
                }
                withContext(Dispatchers.IO) {
                    (app.contentResolver.openOutputStream(to, "wt") ?: throw IOException("$to cannot be written")).use { out -> copy.inputStream().use { it.copyTo(out) } }
                    copy.delete()
                }
            } != null
            saving = false
            delay(3.seconds)
            saved = false
        }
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
            from.all { starts(it, "PK\u0003\u0004") } -> single?.let(::newPipeIn)?.let { R.string.import_from_newpipe to it } ?: (R.string.import_from_takeout to takeoutIn(from))
            single == null -> throw Unreadable(R.string.unknown_file)
            starts(single, "{") -> R.string.import_from_newpipe to open(single).use { subscriptionsIn(it, System.currentTimeMillis()) }
            else -> R.string.import_from_remora to open(single).use { copied(it, ::stockIn) }
        }
    }

    /** Null if it is another zip. The files of NewPipe lie in no folder, so the videos of a Takeout are not read here. */
    private fun newPipeIn(zip: Uri) = ZipInputStream(open(zip).buffered()).use { files ->
        generateSequence(files::getNextEntry).takeWhile { '/' !in it.name }.find { it.name == "newpipe.db" }?.let {
            copied(files) { file -> AndroidSQLiteDriver().open(file.path).use { newPipeIn(it, System.currentTimeMillis()) } }
        }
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
        forget()
        val wanted = found.stock.only(found.parts)
        scope.launch {
            // The device may have changed while the page was open.
            val (old, new) = attempt(R.string.import_failed, { take(found) }) {
                withContext(storage) {
                    app.storage.runInTransaction(Callable {
                        val old = app.storage.stocks().all()
                        old.settings to wanted.newTo(old).also(app.storage.stocks()::add)
                    })
                }
            } ?: return@launch
            changed(new.settings)
            val undo = {
                scope.launch {
                    withContext(storage) { app.storage.stocks().remove(new) }
                    changed(old.takeIf { new.settings != null })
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
