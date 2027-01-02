package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalCrashes = staticCompositionLocalOf<Crashes> { error("No crashes") }

/** All a report tells about what was done. Never add what was watched or searched: reports end up in public issues. */
enum class Step(val words: String) {
    AppStarted("App started"),
    AppShown("App shown"),
    AppLeft("App left"),
    TurnedSideways("Turned to landscape"),
    TurnedUpright("Turned to portrait"),
    SmallWindow("Small window opened"),
    VideoOpened("Video opened"),
    NextVideo("Next video started by itself"),
    VideoFailed("Video failed"),
    PlayerSmall("Player made small"),
    PlayerLarge("Player made large"),
    PlayerClosed("Player closed"),
    Paused("Paused"),
    Resumed("Resumed"),
    CaptionsChosen("Captions chosen"),
    SoundChosen("Audio chosen"),
    Searched("Searched"),
    ChannelOpened("Channel opened"),
    ListOpened("List opened"),
    LibraryOpened("Library opened"),
    LibraryClosed("Library closed"),
    SettingsOpened("Settings opened"),
    FileImported("File imported"),
}

/** Lives as long as the process, like the handler that reads it. */
object Steps {
    private val last = ArrayDeque<Step>()

    @Synchronized
    fun add(step: Step) {
        if (last.size == 12) last.removeFirst()
        last += step
    }

    @Synchronized
    fun words() = last.map { it.words }
}

/** [text] is what is stored, shown and shared, so nothing can be shared unseen. */
data class Report(val version: String, val android: String, val phone: String, val steps: List<String>, val error: String, val places: List<String>) {
    val text get() = listOf(
        listOf(REMORA + version, ANDROID + android, PHONE + phone),
        listOf(STEPS) + steps,
        listOf(ERROR, error) + places,
    ).joinToString("\n\n") { it.joinToString("\n") }

    companion object {
        private const val REMORA = "Remora: "
        private const val ANDROID = "Android: "
        private const val PHONE = "Phone: "
        private const val STEPS = "Before it:"
        private const val ERROR = "Error:"

        /** `null` for what is no whole report. */
        fun of(text: String): Report? {
            val (facts, steps, error) = text.split("\n\n").map { it.lines() }.takeIf { it.size == 3 } ?: return null
            if (facts.size != 3 || error.size < 2) return null
            return Report(facts[0].removePrefix(REMORA), facts[1].removePrefix(ANDROID), facts[2].removePrefix(PHONE), steps.drop(1), error[1], error.drop(2))
        }
    }
}

/** The first cause, where it all began. */
fun Throwable.root() = generateSequence(this) { it.cause }.take(20).last()

/** Others put addresses, titles or whole answers of YouTube into their messages. */
private val fixedMessages = setOf(
    IllegalStateException::class,
    NullPointerException::class,
    IndexOutOfBoundsException::class,
    ArrayIndexOutOfBoundsException::class,
    ClassCastException::class,
    ArithmeticException::class,
    OutOfMemoryError::class,
)
private val word = Regex("""(-?\d{1,9}|\p{Alpha}+)[,.;]?""")

/** Its kind, and its message up to the first word that could be a value. */
fun Throwable.told(): String {
    val kind = javaClass.name.removePrefix("java.lang.")
    val words = message?.takeIf { this::class in fixedMessages }?.split(Regex("""\s+""")).orEmpty()
    val safe = words.takeWhile(word::matches)
    return if (safe.isEmpty()) kind else "$kind: ${safe.joinToString(" ")}${if (safe.size < words.size) "…" else ""}"
}

/** Written so that `retrace` reads them. R8 puts its long ID in place of every file, and the version already tells which mapping belongs to it. */
fun Throwable.places() = stackTrace.take(20).map { "at ${it.className}.${it.methodName}(${it.fileName?.takeUnless { name -> name.startsWith("r8-map-id-") } ?: "Unknown"}:${it.lineNumber})" }

/** Keeps the last crash on this device. */
class Crashes(private val folder: File) {
    private val file = File(folder, "report.txt")

    /** Only there until the notice was seen. */
    private val unseen = File(folder, "unseen")

    /** Only there if the app may crash again before the notice could be reached. */
    private val early = File(folder, "early")

    var last by mutableStateOf<Report?>(null)
        private set
    var time = 0L
        private set
    private var new by mutableStateOf(false)
    val notice get() = new && last != null
    var shown by mutableStateOf(false)
        private set

    /** Asked before anything else is loaded. */
    fun atStart() = early.exists()

    /** Runs while the process dies, so on whatever thread crashed. */
    fun keep(report: Report, starting: Boolean) {
        folder.mkdirs()
        val part = File(folder, "part")
        part.writeText(report.text)
        if (!part.renameTo(file)) throw IOException("$part cannot be renamed")
        unseen.createNewFile()
        if (starting) early.createNewFile() else early.delete()
    }

    suspend fun look() {
        if (last != null) return
        val (report, isNew) = withContext(Dispatchers.IO) {
            time = file.lastModified()
            runCatching { Report.of(file.readText()) }.getOrNull() to unseen.exists()
        }
        last = report
        new = isNew
    }

    suspend fun dismiss() {
        withContext(Dispatchers.IO) {
            unseen.delete()
            early.delete()
        }
        new = false
    }

    fun show() {
        shown = true
    }

    fun hide() {
        shown = false
    }
}
