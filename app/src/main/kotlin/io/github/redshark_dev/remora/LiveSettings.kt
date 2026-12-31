package io.github.redshark_dev.remora

import android.app.UiModeManager
import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

val LocalSettings = staticCompositionLocalOf<LiveSettings> { error("No settings") }

/** The settings of the whole app. They change at the tap and are stored after it. */
class LiveSettings(private val table: () -> Settings) {
    private val scope = MainScope()
    private var stored by mutableStateOf<Map<String, String>?>(null)

    /** Before that the app draws nothing. */
    val known get() = stored != null

    fun load() {
        scope.launch(storage) { stored = table().all().associate { it.name to it.value } }
    }

    operator fun get(switch: Switch) = switch.of(stored?.get(switch.name))

    operator fun set(switch: Switch, on: Boolean) = put(switch.name, on.toString())

    operator fun <T> get(choice: Choice<T>) where T : Enum<T>, T : Option = choice.of(stored?.get(choice.name))

    operator fun <T> set(choice: Choice<T>, option: T) where T : Enum<T>, T : Option = put(choice.name, option.name)

    private val places by derivedStateOf { placesOf(stored?.get(SWIPING)) }

    /** What swiping a video offers: 2 to the right, then 2 to the left. A long swipe runs the first of a side. */
    var swiping
        get() = places
        set(places) = put(SWIPING, places.joinToString(",") { it.name })

    /** Where search and suggestions are asked for. It follows the phone until somebody chooses another one. */
    var country
        get() = country(stored?.get(COUNTRY), phoneCountry)
        set(code) = put(COUNTRY, if (code == country(null, phoneCountry)) "" else code)

    /** How fast a video starts. */
    var speed
        get() = speedOf(stored?.get(SPEED))
        set(speed) = put(SPEED, speed.toString())

    fun replace(settings: Map<String, String>) {
        stored = settings
        scope.launch(storage) { table().replace(settings.map { (name, value) -> Setting(name, value) }) }
    }

    private fun put(name: String, value: String) {
        stored = stored.orEmpty() + (name to value)
        scope.launch(storage) { table().put(Setting(name, value)) }
    }
}

private const val SWIPING = "Swiping"

fun placesOf(stored: String?): List<Swiping> {
    val places = stored?.split(',')?.mapNotNull { name -> Swiping.entries.find { it.name == name } }
    return places?.takeIf { it.size == 4 } ?: listOf(Swiping.Next, Swiping.Last, Swiping.Saved, Swiping.List)
}

/** An [action] that already has a place swaps with the one it replaces. */
fun List<Swiping>.choosing(place: Int, action: Swiping) = mapIndexed { index, old ->
    if (index == place) action else if (old == action && action != Swiping.Nothing) this[place] else old
}

private const val COUNTRY = "Country"
private const val SPEED = "Speed"

/** The region set for the phone. The default locale is the one of the texts of the app. */
private val phoneCountry get() = Resources.getSystem().configuration.locales[0].country

/** Those YouTube offers. For any other it finds nothing. */
val countries = (
    "AE AM AR AT AU AZ BA BD BE BG BH BO BR BY CA CH CL CO CR CY CZ DE DK DO DZ EC EE EG ES FI FR GB GE GH GR GT HK HN HR HU ID IE IL IN IQ IS IT JM JO JP " +
        "KE KH KR KW KZ LA LB LI LK LT LU LV LY MA MD ME MK MT MX MY NG NI NL NO NP NZ OM PA PE PG PH PK PL PR PT PY QA RO RS RU SA SE SG SI SK SN SV TH TN TR TW TZ " +
        "UA UG US UY VE VN YE ZA ZW"
    ).split(" ")

fun country(stored: String?, phone: String) = listOf(stored, phone).find { it in countries } ?: "US"

interface Option {
    @get:StringRes
    val label: Int
}

/** 1 of several [options], stored by its [name]. The [initial] one holds until somebody changes it. */
class Choice<T>(val name: String, val options: List<T>, private val initial: T = options.first()) where T : Enum<T>, T : Option {
    fun of(stored: String?) = options.find { it.name == stored } ?: initial
}

val theme = Choice("Theme", Theme.entries)
val startPage = Choice("StartPage", StartPage.entries)
val doubleTap = Choice("DoubleTap", Jump.entries, Jump.Ten)
val holding = Choice("Holding", Holding.entries, Holding.Double)
val qualityOnWifi = Choice("QualityOnWifi", UpTo.entries)
val qualityOnMobile = Choice("QualityOnMobile", UpTo.entries, UpTo.P720)
val codec = Choice("Codec", Codec.entries)
val vibration = Choice("Vibration", Vibration.entries)
val renewal = Choice("Renewal", Renewal.entries)
val forgetPlayed = Choice("ForgetPlayed", Forget.entries)
val forgetWaiting = Choice("ForgetWaiting", Forget.entries, Forget.Week)
val bookmark = Choice("Bookmark", Bookmarking.entries)

/** Android keeps the [night] mode of the app, so the first window has its colour before the app runs. */
enum class Theme(override val label: Int, val night: Int) : Option {
    System(R.string.system, UiModeManager.MODE_NIGHT_AUTO),
    Light(R.string.light, UiModeManager.MODE_NIGHT_NO),
    Dark(R.string.dark, UiModeManager.MODE_NIGHT_YES),
}

/** The page of the library the app starts on. */
enum class StartPage(override val label: Int, val shelf: Int?) : Option {
    Home(R.string.home, null),
    New(R.string.new_videos, 0),
    Lists(R.string.lists, 1),
    History(R.string.history, 2),
}

enum class Vibration(override val label: Int) : Option {
    All(R.string.all),
    Gestures(R.string.gestures),
    Off(R.string.off),
    ;

    fun allows(type: HapticFeedbackType) = when (this) {
        All -> true
        Gestures -> type != HapticFeedbackType.Confirm && type != HapticFeedbackType.ContextClick
        Off -> false
    }
}

/** How far a double tap on the video goes. */
enum class Jump(override val label: Int, val seconds: Int) : Option {
    Five(R.string.five_seconds, 5),
    Ten(R.string.ten_seconds, 10),
    Fifteen(R.string.fifteen_seconds, 15),
    Thirty(R.string.thirty_seconds, 30),
}

/** How fast the video plays while a finger holds it. */
enum class Holding(override val label: Int, val speed: Float) : Option {
    OneAndAHalf(R.string.one_and_a_half_speed, 1.5f),
    Double(R.string.double_speed, 2f),
    Triple(R.string.triple_speed, 3f),
}

/** The best [quality] that loads by itself. */
enum class UpTo(override val label: Int, val quality: Int?) : Option {
    Auto(R.string.auto, null),
    P1440(R.string.up_to_1440p, 1440),
    P1080(R.string.up_to_1080p, 1080),
    P720(R.string.up_to_720p, 720),
    P480(R.string.up_to_480p, 480),
    P360(R.string.up_to_360p, 360),
    P240(R.string.up_to_240p, 240),
    P144(R.string.up_to_144p, 144),
}

@OptIn(UnstableApi::class)
enum class Codec(override val label: Int, val mime: String?) : Option {
    Auto(R.string.auto, null),
    H264(R.string.h264, MimeTypes.VIDEO_H264),
    Vp9(R.string.vp9, MimeTypes.VIDEO_VP9),
    Av1(R.string.av1, MimeTypes.VIDEO_AV1),
}

/** When coming to the app renews the suggestions. */
enum class Renewal(override val label: Int) : Option {
    Hourly(R.string.after_an_hour),
    Always(R.string.at_every_opening),
}

/** When a video leaves the queue by itself. */
enum class Forget(override val label: Int, private val after: Duration) : Option {
    Day(R.string.after_a_day, 1.days),
    Week(R.string.after_7_days, 7.days),
    Month(R.string.after_30_days, 30.days),
    Never(R.string.never, Duration.INFINITE),
    ;

    fun keeps(since: Long, now: Long) = (now - since).milliseconds < after
}

enum class Swiping(override val label: Int, @param:DrawableRes val icon: Int?) : Option {
    Next(R.string.next, R.drawable.ic_first),
    Last(R.string.last, R.drawable.ic_last),
    Saved(R.string.saved, R.drawable.ic_save),
    List(R.string.list, R.drawable.ic_folder),
    Download(R.string.download, R.drawable.ic_download),
    Watched(R.string.watched, R.drawable.ic_watch),
    Share(R.string.share, R.drawable.ic_share),
    Channel(R.string.channel, R.drawable.ic_people),
    Nothing(R.string.nothing, null),
}

/** What a tap on the bookmark of the player does. */
enum class Bookmarking(override val label: Int) : Option {
    Choose(R.string.choose_list),
    Save(R.string.saved_at_once),
}

class Haptics(private val phone: HapticFeedback, private val settings: LiveSettings) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (settings[vibration].allows(hapticFeedbackType)) phone.performHapticFeedback(hapticFeedbackType)
    }
}
