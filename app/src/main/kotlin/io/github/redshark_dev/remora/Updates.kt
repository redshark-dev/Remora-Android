package io.github.redshark_dev.remora

import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

val LocalUpdates = staticCompositionLocalOf<Updates> { error("No updates") }

/** Finds a newer version, loads it and hands it to Android. */
class Updates(private val app: Application, private val settings: LiveSettings, private val connect: (URL) -> URLConnection, private val tell: (Message) -> Unit) {
    private val scope = MainScope()
    private val file by lazy { app.getSharedPreferences("updates", Context.MODE_PRIVATE) }
    private val folder by lazy { File(app.filesDir, "update") }
    private val apk get() = File(folder, "remora.apk")

    /** Only there once the APK next to it is whole. */
    private val news get() = File(folder, "whats-new.json")
    private var looking: Job? = null

    /** Loaded, checked and newer than this one. */
    var ready by mutableStateOf<WhatsNew?>(null)
        private set
    private var dismissed by mutableStateOf<String?>(null)
    val notice get() = ready?.takeIf { it.version != dismissed }

    /** What the page shows. */
    var shown by mutableStateOf<WhatsNew?>(null)
        private set
    var installing by mutableStateOf(false)
        private set

    /** Called once the first frame stands. */
    fun look() {
        if (looking?.isActive == true) return
        looking = scope.launch {
            if (ready == null) {
                val (loaded, away) = withContext(Dispatchers.IO) { loaded() to file.getString(DISMISSED, null) }
                dismissed = away
                ready = loaded
            }
            // The first videos and their pictures go first.
            delay(5.seconds)
            // Android cannot install a release over a build of our own, which has another key.
            if (BuildConfig.VERSION_CODE == 1 || !settings[Switch.UpdateByItself] || !onWifi()) return@launch
            val known = ready?.version ?: BuildConfig.VERSION_NAME
            withContext(Dispatchers.IO) { if (due()) load(known) else null }?.let { ready = it }
        }
    }

    fun dismiss() {
        val version = ready?.version ?: return
        dismissed = version
        file.edit { putString(DISMISSED, version) }
    }

    fun show() {
        scope.launch { shown = ready ?: withContext(Dispatchers.IO) { whatsNew(app.resources.openRawResource(R.raw.whats_new).reader().use { it.readText() }) } }
    }

    fun hide() {
        shown = null
    }

    private fun loaded(): WhatsNew? {
        val found = if (news.exists()) runCatching { whatsNew(news.readText()) }.getOrNull() else null
        if (found != null && found.version newerThan BuildConfig.VERSION_NAME) return found
        folder.deleteRecursively()
        return null
    }

    private fun onWifi(): Boolean {
        val networks = app.getSystemService(ConnectivityManager::class.java)
        val active = networks.getNetworkCapabilities(networks.activeNetwork) ?: return false
        return active.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && active.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun due(): Boolean {
        val now = System.currentTimeMillis()
        return askAgain(file.getLong(ASKED, 0), now).also { if (it) file.edit { putLong(ASKED, now) } }
    }

    /** Whatever fails is tried again the next day. */
    private suspend fun load(known: String) = withTimeoutOrNull(10.minutes) {
        try {
            val release = newestRelease(text(RELEASES))?.takeIf { it.version newerThan known } ?: return@withTimeoutOrNull null
            val sum = sumOf(release.apk.substringAfterLast('/'), text(release.sums))
            val words = text(release.news)
            val found = whatsNew(words)
            folder.mkdirs()
            val part = File(folder, "part")
            val digest = MessageDigest.getInstance("SHA-256")
            open(release.apk) { from -> part.outputStream().use { DigestInputStream(from, digest).copyTo(it) } }
            if (digest.digest().toHexString() != sum) throw IOException("The sum of ${release.apk} is another one")
            news.delete()
            if (!part.renameTo(apk)) throw IOException("$part cannot be renamed")
            news.writeText(words)
            found
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: NoSuchElementException) {
            null
        }
    }

    private suspend fun text(url: String) = open(url) { it.readBytes().decodeToString() }

    private suspend fun <T> open(url: String, read: (InputStream) -> T) = runInterruptible {
        val connection = connect(URI(url).toURL()) as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode != 200) throw IOException("$url answered ${connection.responseCode}")
            connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    /** Without a question from the second time on. This process ends with it. */
    fun install() {
        if (installing) return
        installing = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { commit() }
            } catch (_: IOException) {
                failed()
            }
        }
    }

    private fun commit() {
        val installer = app.packageManager.packageInstaller
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val wanted = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(wanted)
        installer.openSession(id).use { session ->
            session.openWrite("remora", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            app.registerReceiver(Answer(id), IntentFilter(ANSWER), Context.RECEIVER_NOT_EXPORTED)
            session.commit(PendingIntent.getBroadcast(app, id, Intent(ANSWER).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
        }
    }

    private fun failed() {
        installing = false
        tell(Message(app.getString(R.string.install_failed), ::install))
    }

    private inner class Answer(private val id: Int) : BroadcastReceiver() {
        @SuppressLint("UnsafeIntentLaunch")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, id) != id) return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // Whoever leaves the question open can ask again.
                    installing = false
                    app.startActivity(intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> installing = false
                else -> failed()
            }
            app.unregisterReceiver(this)
        }
    }

    private companion object {
        const val RELEASES = "https://api.github.com/repos/redshark-dev/Remora-Android/releases?per_page=10"
        const val ANSWER = "io.github.redshark_dev.remora.INSTALLED"
        const val ASKED = "asked"
        const val DISMISSED = "dismissed"
        const val TIMEOUT_MS = 10_000
    }
}
