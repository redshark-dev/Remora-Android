package io.github.redshark_dev.remora

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.StatFs
import android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.reflect.KMutableProperty0
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The search finds an entry by its [label] and its [words]. */
class Entry(@param:StringRes val label: Int, val words: List<Int> = emptyList(), val row: @Composable (colours: Colours, open: (SettingsPage) -> Unit) -> Unit)

/** The pages a row opens. */
enum class SettingsPage { Countries, Languages, Channels, InFull, NewVideos, Licences }

fun switch(@StringRes label: Int, switch: Switch, @StringRes about: Int? = null) = Entry(label) { colours, _ ->
    val settings = LocalSettings.current
    val on = settings[switch]
    Line(stringResource(label), colours, Modifier.toggleable(on, role = Role.Switch) { settings[switch] = it }, about?.let { stringResource(it) }) { Knob(on, colours) }
}

fun <T> choice(@StringRes label: Int, choice: Choice<T>, @StringRes about: Int? = null, chosen: @Composable () -> (T) -> Unit = { {} }) where T : Enum<T>, T : Option =
    Entry(label, choice.options.map { it.label }) { colours, _ ->
        val settings = LocalSettings.current
        val then = chosen()
        Chosen(label, choice.options, settings[choice], colours, about) {
            settings[choice] = it
            then(it)
        }
    }

/** Shows no value while the kinds differ. */
private val everyKind = Entry(R.string.all_kinds, Skipping.entries.map { it.label }) { colours, _ ->
    val settings = LocalSettings.current
    val common = PartKind.entries.map { settings[it.choice] }.distinct().singleOrNull()?.takeIf { settings[highlighting] == it.ofHighlight }
    Chosen(R.string.all_kinds, Skipping.entries, common, colours, R.string.about_all_kinds) {
        PartKind.entries.forEach { kind -> settings[kind.choice] = it }
        settings[highlighting] = it.ofHighlight
    }
}

private fun channels(@StringRes label: Int, page: SettingsPage, words: List<Int> = emptyList(), count: @Composable () -> Int) = Entry(label, words) { colours, open ->
    Line(stringResource(label), colours, Modifier.clickable(role = Role.Button) { open(page) }) {
        val chosen = count()
        Value(if (chosen == 0) stringResource(R.string.none) else stringResource(R.string.number, chosen), colours)
        Icon(R.drawable.ic_forward, null, colours.secondary)
    }
}

@Composable
private fun <T : Option> Chosen(@StringRes label: Int, options: List<T>, chosen: T?, colours: Colours, @StringRes about: Int?, choose: (T) -> Unit) {
    val menu = remember { MutableTransitionState(false) }
    Line(stringResource(label), colours, Modifier.clickable(role = Role.DropdownList) { menu.targetState = true }, about?.let { stringResource(it) }) {
        Box {
            Value(chosen?.let { stringResource(it.label) }.orEmpty(), colours)
            Choices(menu, options, chosen, { it.label }, colours, atEnd = true, 32.dp, choose)
        }
    }
}

private fun example(places: IntRange, @StringRes label: Int) = Entry(label, Swiping.entries.map { it.label }) { colours, _ -> SwipedExample(places, label, colours) }

/** An action that waits until the settings close. Until then its row takes it back. */
fun later(@StringRes label: Int, waiting: @Composable () -> KMutableProperty0<Boolean>) = Entry(label) { colours, _ ->
    val state = waiting()
    val on = state.get()
    Line(stringResource(if (on) R.string.undo else label), colours, Modifier.clickable(role = Role.Button) { state.set(!on) }) {
        if (on) Icon(R.drawable.ic_undo, null, colours.secondary)
    }
}

private val lastCrash = Entry(R.string.last_crash) { colours, _ ->
    val crashes = LocalCrashes.current
    Line(stringResource(R.string.last_crash), colours, Modifier.clickable(role = Role.Button, onClick = crashes::show), stringResource(R.string.about_last_crash)) {
        Value(remember(crashes.last) { age(System.currentTimeMillis() - crashes.time) }, colours)
    }
}

/** At each of the [cuts] another card begins. While the switch [needs] is off, only the first card shows. */
enum class Group(@param:StringRes val label: Int, @param:StringRes val about: Int, private vararg val rows: Entry, private val cuts: List<Int> = emptyList(), private val needs: Switch? = null) {
    Look(
        R.string.look,
        R.string.about_look,
        choice(R.string.theme, theme) {
            val mode = LocalContext.current.getSystemService(UiModeManager::class.java);
            { mode.setApplicationNightMode(it.night) }
        },
        choice(R.string.videos_in_lists, videosInLists),
        choice(R.string.start_with, startPage),
        choice(R.string.vibration, vibration),
    ),
    Videos(
        R.string.videos,
        R.string.about_videos,
        switch(R.string.hide_shorts, Switch.HideShorts),
        switch(R.string.hide_watched, Switch.HideWatched),
        choice(R.string.renew_suggestions, renewal),
        switch(R.string.show_dislikes, Switch.ShowDislikes),
        switch(R.string.show_comments, Switch.ShowComments),
        switch(R.string.suggest_while_typing, Switch.SuggestWhileTyping),
        switch(R.string.translated_titles, Switch.TranslatedTitles),
        Entry(R.string.country) { colours, open ->
            Line(stringResource(R.string.country), colours, Modifier.clickable(role = Role.Button) { open(SettingsPage.Countries) }) {
                Value(countryName(LocalSettings.current.country), colours)
                Icon(R.drawable.ic_forward, null, colours.secondary)
            }
        },
    ),
    Notifications(
        R.string.notifications,
        R.string.about_notifications,
        switch(R.string.new_videos, Switch.TellVideos),
        channels(R.string.channels, SettingsPage.Channels, listOf(R.string.all_channels)) { LocalBells.current.ringing?.size ?: 0 },
        switch(R.string.shorts_too, Switch.TellShorts),
        choice(R.string.look_for_them, lookForVideos),
        cuts = listOf(1),
        needs = Switch.TellVideos,
    ),
    Playing(
        R.string.playing,
        R.string.about_playing,
        switch(R.string.go_on, Switch.GoOn),
        switch(R.string.offer_other, Switch.OfferOther),
        switch(R.string.autoplay, Switch.Autoplay),
        switch(R.string.small_window, Switch.SmallWindow),
        switch(R.string.glow, Switch.Glow, R.string.about_glow),
        choice(R.string.double_tap, doubleTap),
        choice(R.string.holding, holding),
        choice(R.string.on_left, onLeft),
        choice(R.string.on_right, onRight),
        switch(R.string.zoom_with_two_fingers, Switch.ZoomWithTwoFingers),
        switch(R.string.lock_in_fullscreen, Switch.LockInFullscreen),
        Entry(R.string.speed) { colours, _ ->
            val settings = LocalSettings.current
            var open by remember { mutableStateOf(false) }
            Column {
                Line(stringResource(R.string.speed), colours, Modifier.clickable(role = Role.DropdownList) { open = !open }) { Value(speedName(settings.speed), colours) }
                AnimatedVisibility(open) { Box(Modifier.padding(vertical = 8.dp)) { SpeedScale(settings.speed, colours) { settings.speed = it } } }
            }
        },
        choice(R.string.quality_on_wifi, qualityOnWifi),
        choice(R.string.quality_on_mobile, qualityOnMobile),
        choice(R.string.codec, codec, R.string.about_codec),
        switch(R.string.dubbed_audio, Switch.DubbedAudio, R.string.about_dubbed_audio),
        cuts = listOf(11),
    ),
    Captions(
        R.string.captions,
        R.string.about_captions,
        Entry(R.string.captions) { _, _ -> CaptionExample() },
        switch(R.string.always_on, Switch.CaptionsOn),
        Entry(R.string.language, listOf(R.string.like_the_phone)) { colours, open ->
            Line(stringResource(R.string.language), colours, Modifier.clickable(role = Role.Button) { open(SettingsPage.Languages) }) {
                val language = LocalSettings.current.language
                Value(if (language.isEmpty()) stringResource(R.string.like_the_phone) else languageName(language), colours)
                Icon(R.drawable.ic_forward, null, colours.secondary)
            }
        },
        choice(R.string.size, captionSize),
        choice(R.string.background, captionGround),
        cuts = listOf(1),
    ),
    SponsorBlock(
        R.string.sponsorblock,
        R.string.about_sponsorblock,
        switch(R.string.use_sponsorblock, Switch.SponsorBlock),
        everyKind,
        *PartKind.entries.map { choice(it.label, it.choice, it.about) }.toTypedArray(),
        choice(R.string.highlight, highlighting, R.string.about_highlight),
        switch(R.string.length_without_parts, Switch.LengthWithoutParts),
        channels(R.string.play_in_full, SettingsPage.InFull) { LocalSettings.current.inFull.size },
        cuts = listOf(1, 2, 3 + PartKind.entries.size),
        needs = Switch.SponsorBlock,
    ),
    Swiping(
        R.string.swiping,
        R.string.about_swiping,
        example(0..1, R.string.swiped_right),
        example(2..3, R.string.swiped_left),
    ),
    Queue(
        R.string.queue_and_saving,
        R.string.about_queue,
        switch(R.string.only_once, Switch.OnlyOnce),
        choice(R.string.forget_played, forgetPlayed),
        choice(R.string.forget_waiting, forgetWaiting),
        choice(R.string.bookmark, bookmark),
    ),
    Downloads(
        R.string.downloads,
        R.string.about_downloads,
        choice(R.string.quality, downloadQuality),
        switch(R.string.ask_every_time, Switch.AskEveryTime),
        switch(R.string.only_on_wifi, Switch.OnlyOnWifi),
        switch(R.string.captions_too, Switch.CaptionsToo),
        Entry(R.string.new_videos, listOf(R.string.lists, R.string.channels)) { colours, open ->
            Line(stringResource(R.string.new_videos), colours, Modifier.clickable(role = Role.Button) { open(SettingsPage.NewVideos) }) {
                val (channels, lists) = loadedLists().orEmpty().filter { it.list.follows }.partition { it.list.channel }
                val counts = listOf(R.plurals.channels to channels.size, R.plurals.count_lists to lists.size).filter { it.second > 0 }.map { (name, count) -> pluralStringResource(name, count, count) }
                Value(counts.joinToString().ifEmpty { stringResource(R.string.none) }, colours)
                Icon(R.drawable.ic_forward, null, colours.secondary)
            }
        },
        choice(R.string.of_each_channel, ofEachChannel),
        choice(R.string.delete_watched, deleteWatched),
        Entry(R.string.storage) { colours, _ -> Storage(colours) },
        choice(R.string.for_played, forPlayed),
        Entry(R.string.export_to) { colours, _ ->
            val exports = LocalExports.current
            val scope = rememberCoroutineScope()
            val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { if (it != null) scope.launch { exports.choose(it) } }
            Line(stringResource(R.string.export_to), colours, Modifier.clickable(role = Role.Button) { picker.launch(null) }) {
                Box(Modifier.widthIn(max = 200.dp)) { Value(exports.folder ?: stringResource(R.string.choose), colours) }
            }
        },
        later(R.string.delete_all_downloads) { LocalDownloads.current::clearing },
        cuts = listOf(4, 7),
    ),
    History(
        R.string.history,
        R.string.about_history,
        switch(R.string.pause_history, Switch.PauseHistory),
        switch(R.string.remember_searches, Switch.RememberSearches),
        later(R.string.clear_history) { LocalWatched.current::clearing },
        later(R.string.clear_searches) { LocalSearches.current::clearing },
        later(R.string.forget_recommendations) { LocalHome.current::forgetting },
    ),
    Backup(
        R.string.backup,
        R.string.about_backup,
        Entry(R.string.save_backup) { colours, _ ->
            val backup = LocalBackup.current
            val picker = rememberLauncherForActivityResult(CreateDocument(BACKUP_TYPE)) { if (it != null) backup.save(it) }
            Line(stringResource(R.string.save_backup), colours, about = stringResource(R.string.about_save_backup)) {
                Action(if (backup.saved) R.string.saved else R.string.save, backup.saving, colours) { picker.launch("remora-${LocalDate.now()}.db") }
            }
        },
        Entry(R.string.save_by_itself, Often.entries.map { it.label } + R.string.folder + R.string.last_backup) { colours, _ ->
            val settings = LocalSettings.current
            val backup = LocalBackup.current
            val folder = backup.folder
            val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { if (it != null) backup.choose(it) }
            Column {
                Chosen(R.string.save_by_itself, Often.entries, settings[saveByItself], colours, null) {
                    settings[saveByItself] = it
                    backup.plan()
                    if (it != Often.Off && folder == null) picker.launch(null)
                }
                AnimatedVisibility(settings[saveByItself] != Often.Off) {
                    Column {
                        Line(stringResource(R.string.folder), colours, Modifier.clickable(role = Role.Button) { picker.launch(null) }) {
                            Box(Modifier.widthIn(max = 200.dp)) { Value(folder?.name ?: stringResource(R.string.choose), colours) }
                        }
                        if (folder != null) Line(
                            stringResource(R.string.last_backup),
                            colours,
                            if (folder.trouble == null) Modifier else Modifier.clickable(role = Role.Button) { if (folder.trouble == Trouble.Gone) picker.launch(null) else backup.again() },
                            folder.trouble?.let { stringResource(it.label) },
                        ) { Value(folder.last?.let { moment(it) } ?: stringResource(R.string.never), colours) }
                    }
                }
            }
        },
        Entry(R.string.import_file) { colours, _ ->
            Line(stringResource(R.string.import_file), colours, about = stringResource(R.string.about_import)) { ImportAction(R.string.choose, colours) }
        },
        cuts = listOf(1, 2),
    ),
    App(
        R.string.app,
        R.string.about_app,
        Entry(R.string.open_links) { colours, _ ->
            val context = LocalContext.current
            var on by remember { mutableStateOf(false) }
            LifecycleResumeEffect(Unit) {
                on = opensLinks(context)
                onPauseOrDispose {}
            }
            val open = Modifier.clickable(role = Role.Button) { context.startActivity(Intent(ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, "package:${context.packageName}".toUri())) }
            Line(stringResource(R.string.open_links), colours, open, stringResource(R.string.about_open_links)) { Value(stringResource(if (on) R.string.on else R.string.off), colours) }
        },
        Entry(R.string.version) { colours, _ ->
            val updates = LocalUpdates.current
            val ready = updates.ready
            val open = Modifier.clickable(role = Role.Button, onClick = updates::show)
            if (ready == null) Line(stringResource(R.string.version), colours, open) { Value(BuildConfig.VERSION_NAME, colours) }
            else Line(stringResource(R.string.version_ready, ready.version), colours, open, stringResource(R.string.version_now, BuildConfig.VERSION_NAME)) { Install(updates, colours) }
        },
        switch(R.string.update_by_itself, Switch.UpdateByItself, R.string.about_update_by_itself),
        lastCrash,
        Entry(R.string.licences) { colours, open ->
            Line(stringResource(R.string.licences), colours, Modifier.clickable(role = Role.Button) { open(SettingsPage.Licences) }) { Icon(R.drawable.ic_forward, null, colours.secondary) }
        },
        Entry(R.string.source_code) { colours, _ ->
            val browser = LocalUriHandler.current
            Line(stringResource(R.string.source_code), colours, Modifier.clickable(role = Role.Button) { browser.openUri(SOURCE) }) { Icon(R.drawable.ic_forward, null, colours.secondary) }
        },
        cuts = listOf(1, 3, 4),
    ),
    ;

    fun cards(settings: LiveSettings, crashed: Boolean) =
        (listOf(0) + cuts + rows.size).zipWithNext { from, until -> rows.slice(from..<until) }.let { if (needs == null || settings[needs]) it else it.take(1) }.filter { crashed || lastCrash !in it }
}

/** Android asks nobody but the user, and a site that is not theirs has to be ticked, too. */
private fun opensLinks(context: Context) = context.getSystemService(DomainVerificationManager::class.java).getDomainVerificationUserState(context.packageName)
    .let { it != null && it.isLinkHandlingAllowed && it.hostToStateMap.values.any { state -> state != DomainVerificationUserState.DOMAIN_STATE_NONE } }

private const val SOURCE = "https://github.com/redshark-dev/Remora-Android"

@Composable
private fun moment(time: Long) =
    "${named(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate())}, ${DateFormat.getTimeFormat(LocalContext.current).format(Date(time))}"

private fun countryName(code: String) = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH)

private fun languageName(code: String) = Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH)

private fun named(codes: List<String>, name: (String) -> String) = codes.map { it to name(it) }.sortedWith(compareBy(Collator.getInstance(Locale.ENGLISH)) { it.second })

/** The bar stays while the pages slide below it. */
@Composable
fun SettingsScreen(page: Sheet, colours: Colours) {
    val focus = LocalFocusManager.current
    val inFull = rememberPage()
    val inNewVideos = rememberPage()
    val ofSettings = rememberTextFieldState()
    val ofPage = rememberTextFieldState()
    val field = if (inFull.open || inNewVideos.open) ofPage else ofSettings
    var typing by remember { mutableStateOf(false) }
    val searching = typing || field.text.isNotEmpty()
    val inGroup = rememberPage()
    val inCountries = rememberPage()
    val inLanguages = rememberPage()
    val inChannels = rememberPage()
    val inLicences = rememberPage()
    val inText = rememberPage()
    var group by rememberSaveable { mutableStateOf(Group.Look) }
    var work by rememberSaveable { mutableIntStateOf(0) }
    fun endSearch() {
        focus.clearFocus()
        ofSettings.clearText()
        ofPage.clearText()
    }
    val (inImport, imported) = rememberImport(::endSearch)
    val front = listOf(inImport, inText, inLicences, inNewVideos, inFull, inChannels, inLanguages, inCountries, inGroup).find { it.open } ?: page
    fun open(inner: SettingsPage) {
        endSearch()
        when (inner) {
            SettingsPage.Countries -> inCountries
            SettingsPage.Languages -> inLanguages
            SettingsPage.Channels -> inChannels
            SettingsPage.InFull -> inFull
            SettingsPage.NewVideos -> inNewVideos
            SettingsPage.Licences -> inLicences
        }.show()
    }
    BackHandler(page.open) { if (searching) endSearch() else front.close() }
    Screen(
        colours,
        if (searching) R.drawable.ic_close else R.drawable.ic_back,
        if (searching) R.string.close else R.string.back,
        { if (searching) endSearch() else front.close() },
        {
            if (inImport.open) imported?.let { ImportButton(it, colours) }
            else SearchField(field, colours, { typing = it }, hint = if (inFull.open) R.string.search_channels else if (inNewVideos.open) R.string.search else R.string.search_settings) { focus.clearFocus() }
        },
    ) { edges ->
        val shade = edges.calculateTopPadding() + 8.dp
        Named(stringResource(R.string.settings), colours, edges, Modifier.below(inGroup, inCountries, inLanguages, inChannels, inFull, inNewVideos, inLicences, inImport)) {
            wide("card") {
                GreyCard(colours) {
                    Group.entries.forEach {
                        Way(stringResource(it.label), stringResource(it.about), colours) {
                            group = it
                            inGroup.show()
                        }
                    }
                }
            }
        }
        InnerPage(inGroup, colours, shade) {
            val settings = LocalSettings.current
            val crashed = LocalCrashes.current.last != null
            Named(stringResource(group.label), colours, edges, Modifier.below(inCountries, inLanguages, inChannels, inFull, inNewVideos, inLicences, inImport)) {
                group.cards(settings, crashed).forEach { wide("card") { GreyCard(colours) { it.forEach { it.row(colours, ::open) } } } }
            }
        }
        InnerPage(inCountries, colours, shade) {
            val settings = LocalSettings.current
            val named = remember { named(countries, ::countryName) }
            Picking(R.string.country, named, settings.country, colours, edges) {
                settings.country = it
                inCountries.close()
            }
        }
        InnerPage(inLanguages, colours, shade) {
            val settings = LocalSettings.current
            val phone = stringResource(R.string.like_the_phone)
            val named = remember { listOf("" to phone) + named(languages, ::languageName) }
            Picking(R.string.language, named, settings.language, colours, edges) {
                settings.language = it
                inLanguages.close()
            }
        }
        InnerPage(inChannels, colours, shade) {
            val bells = LocalBells.current
            val ring = rememberRing()
            val channels by remember { bells.channels }.collectAsState(emptyList())
            Named(stringResource(R.string.channels), colours, edges, between = 0.dp) {
                wide("card") {
                    val all = LocalSettings.current[Switch.AllChannels]
                    GreyCard(colours) { Line(stringResource(R.string.all_channels), colours, Modifier.toggleable(all, role = Role.Switch) { ring(null, it) }, stringResource(R.string.about_all_channels)) { Knob(all, colours) } }
                    Spacer(Modifier.height(12.dp))
                }
                switches(channels, colours, { it.channel }, { it.name }, { it.channel in bells.ringing.orEmpty() }, { it, on -> ring(it.channel, on) }) { Picture(it.name, it.picture, 32.dp, colours) }
            }
        }
        InnerPage(inFull, colours, shade) {
            val settings = LocalSettings.current
            val bells = LocalBells.current
            val subscribed by remember { bells.channels }.collectAsState(null)
            // One that was left stands here, too, until the page closes, or nobody could take it off.
            val before = remember { settings.inFull }
            val all = subscribed?.let { it + (before - it.map(SubscribedChannel::channel).toSet()).map { (id, name) -> SubscribedChannel(id, name, null, null) } }
            val found = all?.matching(ofPage.text.trim(), SubscribedChannel::name)
            if (found?.isEmpty() == true) Empty(R.drawable.ic_search, if (all.isEmpty()) R.string.no_subscriptions else R.string.no_results, colours, Modifier.fillMaxSize().padding(edges))
            Named(stringResource(R.string.play_in_full), colours, edges, between = 0.dp) {
                switches(
                    found.orEmpty(),
                    colours,
                    { it.channel },
                    { it.name },
                    { it.channel in settings.inFull },
                    { it, on -> settings.inFull = if (on) settings.inFull + (it.channel to it.name) else settings.inFull - it.channel },
                ) { Picture(it.name, it.picture, 32.dp, colours) }
            }
        }
        InnerPage(inNewVideos, colours, shade) {
            val downloads = LocalDownloads.current
            val all = loadedLists()
            val found = all?.matching(ofPage.text.trim(), ListOfDownloads::name)
            if (found?.isEmpty() == true) Empty(if (all.isEmpty()) R.drawable.ic_download else R.drawable.ic_search, if (all.isEmpty()) R.string.no_lists_or_channels else R.string.no_results, colours, Modifier.fillMaxSize().padding(edges))
            Named(stringResource(R.string.new_videos), colours, edges, between = 0.dp) {
                val (channels, lists) = found.orEmpty().partition { it.list.channel }
                for ((label, some) in listOf(R.string.lists to lists, R.string.channels to channels)) if (some.isNotEmpty()) {
                    wide("label") { BasicText(stringResource(label), Modifier.padding(16.dp, 8.dp), metaType.copy(colours.secondary)) }
                    switches(some, colours, { it.list.id }, ListOfDownloads::name, { it.list.follows }, { it, on -> downloads.follow(it.list.id, on) }) {
                        if (it.list.channel) Picture(it.name, it.thumbnail, 32.dp, colours)
                        else AsyncImage(it.thumbnail, null, Modifier.size(50.dp, 28.dp).clip(RoundedCornerShape(4.dp)).ground { colours.chosen }, contentScale = ContentScale.Crop)
                    }
                }
            }
        }
        InnerPage(inLicences, colours, shade) {
            Named(stringResource(R.string.licences), colours, edges, Modifier.below(inText)) {
                wide("card") {
                    GreyCard(colours) {
                        works.forEachIndexed { index, it ->
                            Way(it.name, it.licence.title, colours) {
                                work = index
                                inText.show()
                            }
                        }
                    }
                }
            }
        }
        InnerPage(inText, colours, shade) {
            val shown = works[work]
            val resources = LocalResources.current
            val text by produceState(emptyList<String>(), shown) {
                value = withContext(Dispatchers.IO) { paragraphs(resources.openRawResource(shown.licence.text).bufferedReader().use { it.readText() }) }
            }
            Named(shown.name, colours, edges) {
                wide("text") { BasicText(shown.notice, style = textType.copy(colours.text)) }
                items(text.size, { it }, { GridItemSpan(maxLineSpan) }, { "text" }) { BasicText(text[it], style = textType.copy(colours.secondary)) }
            }
        }
        InnerPage(inImport, colours, shade) { imported?.let { Importing(it, colours, edges) } }
        if (ofSettings.text.isNotBlank()) Found(ofSettings.text, colours, edges, ::open)
    }
}

@Composable
fun ImportAction(@StringRes text: Int, colours: Colours) {
    val backup = LocalBackup.current
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) backup.read(it) }
    Action(text, backup.reading, colours) { picker.launch(arrayOf("*/*")) }
}

@Composable
fun ImportButton(found: Backup.Found, colours: Colours) {
    val backup = LocalBackup.current
    PillButton(R.drawable.ic_download, R.string.import_file, colours, white = true) { backup.take(found) }
}

/** The page that [opens] once a file was read, and what was found in it. */
@Composable
fun rememberImport(opens: () -> Unit): Pair<Sheet, Backup.Found?> {
    val scope = rememberCoroutineScope()
    val backup = LocalBackup.current
    val page = remember { Sheet(scope, backup.found != null) }
    // Stays while the page slides away.
    var shown by remember { mutableStateOf(backup.found) }
    LaunchedEffect(backup.found) {
        shown = backup.found ?: return@LaunchedEffect page.close()
        opens()
        page.show()
        snapshotFlow { page.visible }.first { !it }
        backup.forget()
    }
    return page to shown
}

@Composable
fun Importing(found: Backup.Found, colours: Colours, edges: PaddingValues) = Named(stringResource(found.title), colours, edges) {
    wide("card") {
        GreyCard(colours) {
            found.held.forEach { part ->
                val on = part in found.parts
                val count = found.stock.count(part)
                val new = found.new.count(part)
                val held = if (part == Part.History) pluralStringResource(R.plurals.count, count, count) else stringResource(R.string.number, count)
                val about = when {
                    part == Part.Settings -> stringResource(R.string.replaces_settings)
                    new == count -> held
                    new == 0 -> stringResource(R.string.none_new, held)
                    else -> pluralStringResource(R.plurals.some_new, new, held, new)
                }
                Line(stringResource(part.label), colours, Modifier.toggleable(on, role = Role.Switch) { found.parts = if (it) found.parts + part else found.parts - part }, about) { Knob(on, colours) }
            }
        }
    }
    wide("note") { BasicText(stringResource(R.string.import_note), Modifier.padding(horizontal = 16.dp), textType.copy(colours.secondary)) }
}

@Composable
private fun Found(query: CharSequence, colours: Colours, edges: PaddingValues, open: (SettingsPage) -> Unit) = Box(Modifier.fillMaxSize().ground { colours.background }.clickable(false) {}) {
    val resources = LocalResources.current
    val settings = LocalSettings.current
    val crashed = LocalCrashes.current.last != null
    val found = Group.entries.flatMap { group -> group.cards(settings, crashed).flatten().map { it to (it.words + it.label + group.label).joinToString(" ", transform = resources::getString) } }.matching(query.trim()) { it.second }
    if (found.isEmpty()) Empty(R.drawable.ic_search, R.string.no_results, colours, Modifier.fillMaxSize().padding(edges))
    else Rows(rememberLazyGridState(), edges.calculateBottomPadding(), top = edges.calculateTopPadding() + 8.dp) {
        wide("card") { GreyCard(colours) { found.forEach { (entry) -> key(entry) { entry.row(colours, open) } } } }
    }
}

@Composable
private fun rememberPage(): Sheet {
    val scope = rememberCoroutineScope()
    return rememberSaveable(saver = Saver({ it.open }, { Sheet(scope, it) })) { Sheet(scope) }
}

@Composable
private fun Named(name: String, colours: Colours, edges: PaddingValues, modifier: Modifier = Modifier, list: LazyGridState = rememberLazyGridState(), between: Dp = 12.dp, rows: LazyGridScope.() -> Unit) = Box(modifier.fillMaxSize()) {
    val top = edges.calculateTopPadding() + 8.dp
    Rows(list, edges.calculateBottomPadding(), between = between, top = top) {
        wide("heading") { Spacer(Modifier.height(60.dp - between)) }
        rows()
    }
    Floated(list, name, 1, colours, top) {}
}

/** Too many for a menu. 2 others stay above the [chosen] one. */
@Composable
private fun Picking(@StringRes title: Int, named: List<Pair<String, String>>, chosen: String, colours: Colours, edges: PaddingValues, choose: (String) -> Unit) {
    val list = rememberLazyGridState(remember { (named.indexOfFirst { it.first == chosen } - 1).coerceAtLeast(0) })
    Named(stringResource(title), colours, edges, list = list, between = 0.dp) {
        itemsIndexed(named, { _, (code) -> code }, { _, _ -> GridItemSpan(maxLineSpan) }, { _, _ -> "name" }) { index, (code, name) ->
            Line(name, colours, Modifier.inCard(index, named.lastIndex, colours).selectable(code == chosen, role = Role.RadioButton) { choose(code) }) {
                if (code == chosen) Icon(R.drawable.ic_check, null, colours.text)
            }
        }
    }
}

@Composable
fun GreyCard(colours: Colours, rows: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).ground { colours.fill }, content = rows)

private class ListOfDownloads(val list: LoadedList, val name: String, val thumbnail: String?)

/** By name, null until the storage has answered. */
@Composable
private fun loadedLists(): List<ListOfDownloads>? {
    val mine = LocalMyLists.current
    val downloads = LocalDownloads.current
    val own = mine.own.collectAsState().value ?: return null
    val contents = mine.contents.collectAsState().value ?: return null
    val all = remember { downloads.whole }.collectAsState(null).value ?: return null
    val names = Shelf.entries.associate { it.name to stringResource(it.label) } + own.filterNot(OwnList::gone).associate { it.id to it.name }
    return all.mapNotNull { ListOfDownloads(it, it.title ?: names[it.id] ?: return@mapNotNull null, it.thumbnail ?: contents[it.id]?.thumbnail) }.sortedWith(compareBy(Collator.getInstance(), ListOfDownloads::name))
}

private fun <T> LazyGridScope.switches(all: List<T>, colours: Colours, id: (T) -> String, name: (T) -> String, on: (T) -> Boolean, set: (T, Boolean) -> Unit, picture: @Composable (T) -> Unit) =
    itemsIndexed(all, { _, it -> id(it) }, { _, _ -> GridItemSpan(maxLineSpan) }, { _, _ -> "switch" }) { index, it ->
        val chosen = on(it)
        Line(
            name(it),
            colours,
            Modifier.inCard(index, all.lastIndex, colours).toggleable(chosen, role = Role.Switch) { on -> set(it, on) },
            start = { picture(it) },
        ) { Knob(chosen, colours) }
    }

/** A row of a lazy list that looks like a [GreyCard] as a whole. */
private fun Modifier.inCard(index: Int, last: Int, colours: Colours): Modifier {
    val above = if (index == 0) 12.dp else 0.dp
    val below = if (index == last) 12.dp else 0.dp
    return clip(RoundedCornerShape(above, above, below, below)).ground { colours.fill }
}

@Composable
private fun Way(name: String, about: String, colours: Colours, open: () -> Unit) =
    Line(name, colours, Modifier.clickable(role = Role.Button, onClick = open), about) { Icon(R.drawable.ic_forward, null, colours.secondary) }

@Composable
fun Line(name: String, colours: Colours, modifier: Modifier = Modifier, about: String? = null, start: @Composable () -> Unit = {}, end: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 48.dp).padding(16.dp, 8.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    start()
    Column(Modifier.weight(1f)) {
        BasicText(name, style = bodyType.copy(colours.text))
        if (about != null) BasicText(about, style = metaType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)
    }
    end()
}

private class Sizes(val downloads: Long, val played: Long, val free: Long)

/** What the app takes of the phone, on a bar true to scale. */
@Composable
private fun Storage(colours: Colours) {
    val downloads = LocalDownloads.current
    val playback = LocalPlayback.current
    val rows by downloads.rows.collectAsState()
    val limit = LocalSettings.current[forPlayed]
    val folder = LocalContext.current.filesDir
    val sizes by produceState<Sizes?>(null, rows, limit) { value = Sizes(downloads.used(), playback.trim(), withContext(Dispatchers.IO) { StatFs(folder.path).availableBytes }) }
    Column {
        Line(stringResource(R.string.storage), colours) { Value(sizes?.let { stringResource(R.string.size_free, bytes(it.free)) }.orEmpty(), colours) }
        Spacer(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(12.dp).clip(CircleShape).drawBehind {
                drawRect(colours.chosen)
                val sizes = sizes ?: return@drawBehind
                var x = 0f
                for ((part, colour) in listOf(sizes.downloads to colours.text, sizes.played to colours.secondary)) {
                    if (part == 0L) continue
                    val width = (size.width * part / (sizes.downloads + sizes.played + sizes.free)).coerceAtLeast(4.dp.toPx())
                    drawRect(colour, Offset(x, 0f), size.copy(width = width))
                    drawRect(colours.fill, Offset(x + width, 0f), size.copy(width = 2.dp.toPx()))
                    x += width + 2.dp.toPx()
                }
            },
        )
        Row(Modifier.padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp)) {
            for ((text, part) in listOf(R.string.size_downloads to sizes?.downloads, R.string.size_played to sizes?.played)) {
                val number = part?.let(::bytes).orEmpty()
                val words = stringResource(text, number)
                val bold = SpanStyle(colours.text, fontWeight = titleType.fontWeight)
                BasicText(buildAnnotatedString { append(words); addStyle(bold, words.indexOf(number), words.indexOf(number) + number.length) }, style = metaType.copy(colours.secondary))
            }
        }
    }
}

@Composable
private fun Value(value: String, colours: Colours) = BasicText(value, style = bodyType.copy(colours.secondary), overflow = TextOverflow.Ellipsis, maxLines = 1)

@Composable
fun Knob(on: Boolean, colours: Colours) {
    val way by animateFloatAsState(if (on) 1f else 0f, spring(stiffness = 700f))
    Spacer(
        Modifier.size(44.dp, 24.dp).drawBehind {
            val radius = size.height / 2
            drawRoundRect(lerp(colours.chosen, colours.text, way), cornerRadius = CornerRadius(radius))
            drawCircle(lerp(colours.secondary, colours.background, way), radius - 4.dp.toPx(), Offset(lerp(radius, size.width - radius, way), radius))
        },
    )
}
