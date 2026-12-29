package io.github.redshark_dev.remora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEPT = 100
private const val OFFERED = 3

/** Something that was searched for. The latest stands at [place] 0. */
@Entity(tableName = "searched")
data class Searched(@PrimaryKey val place: Int, val text: String)

@Dao
interface StoredSearches {
    @Query("SELECT text FROM searched ORDER BY place")
    fun all(): List<String>

    @Query("DELETE FROM searched")
    fun clear()

    @Insert
    fun add(searches: List<Searched>)

    @Transaction
    fun replace(texts: List<String>) {
        clear()
        add(texts.mapIndexed(::Searched))
    }
}

val LocalSearches = staticCompositionLocalOf<Searches> { error("No searches") }

/** The last searches on YouTube, the latest first. */
class Searches(private val settings: LiveSettings, private val table: () -> StoredSearches) {
    private val scope = MainScope()

    /** Until the settings close it can be undone. */
    var clearing by mutableStateOf(false)

    suspend fun all() = if (settings[Switch.RememberSearches]) withContext(storage) { table().all() } else emptyList()

    fun keep(texts: List<String>) {
        scope.launch(storage) { table().replace(texts) }
    }

    fun remember(text: String) {
        if (!settings[Switch.RememberSearches] || settings[Switch.PauseHistory]) return
        scope.launch(storage) { table().run { replace(all().led(text)) } }
    }

    fun clear() {
        if (!clearing) return
        clearing = false
        keep(emptyList())
    }
}

/** With [text] at the front, once in any case of its letters. */
fun List<String>.led(text: String) = (listOf(text) + filterNot { it.equals(text, true) }).take(KEPT)

data class Offer(val text: String, val mine: Boolean)

/** What the field offers, the first one next to it: [mine] on their own, or a few that match before [theirs]. */
fun offers(typed: String, mine: List<String>, theirs: List<String>): List<Offer> {
    if (typed.isEmpty()) return mine.map { Offer(it, true) }
    val near = mine.matching(typed) { it }.filterNot { it.equals(typed, true) }.take(OFFERED)
    val known = near + typed
    return near.map { Offer(it, true) } + theirs.filter { their -> known.none { it.equals(their, true) } }.map { Offer(it, false) }
}
