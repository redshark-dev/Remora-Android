package io.github.redshark_dev.remora

import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/** With the settings and the storage already read. */
@OptIn(ExperimentalCoroutinesApi::class)
fun shorts(hide: Boolean = false, known: MutableStateFlow<List<String>> = MutableStateFlow(emptyList()), asked: () -> Unit = {}): Pair<Shorts, LiveSettings> {
    val settings = LiveSettings { NoSettings }
    settings[Switch.HideShorts] = hide
    val scope = CoroutineScope(UnconfinedTestDispatcher())
    return Shorts(settings, scope) { flow { asked(); emitAll(known) } }.apply { load() } to settings
}

object NoSettings : Settings {
    override fun all() = emptyList<Setting>()
    override fun value(name: String) = null
    override fun put(setting: Setting) = Unit
    override fun clear() = Unit
}

class ShortsTest {
    @Test
    fun `those marked or known hide while the setting is on, and only then the storage is asked`() {
        val known = MutableStateFlow(listOf("known"))
        var asked = 0
        val (shorts, settings) = shorts(known = known) { asked++ }
        fun hidden() = listOf("marked" to true, "known" to false, "played" to false, "other" to false).filter { shorts.hides(it.first, it.second) }.map { it.first }
        assertEquals(emptyList<String>() to 0, hidden() to asked)
        settings[Switch.HideShorts] = true
        Snapshot.sendApplyNotifications()
        assertEquals(listOf("marked", "known") to 1, hidden() to asked)
        known.value += "played"
        assertEquals(listOf("marked", "known", "played"), hidden())
        settings[Switch.HideShorts] = false
        Snapshot.sendApplyNotifications()
        assertEquals(emptyList(), hidden())
        assertEquals(emptySet(), shorts.hidden)
    }
}
