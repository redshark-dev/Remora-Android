package io.github.redshark_dev.remora

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** When a video starts: [short] reads "Today 20:00", "Fri 18:30" or "14 Jan", [day] reads "today", "Friday" or "14 January". */
data class Announced(val short: String, val day: String, val time: String)

/** Null if YouTube does not tell [start], or if it has passed and the video still does not run. */
fun announced(start: Long?, now: Long, zone: ZoneId, wholeDay: Boolean): Announced? {
    if (start == null || start <= now) return null
    val at = Instant.ofEpochMilli(start).atZone(zone)
    fun read(pattern: String) = DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).format(at)
    val time = read(if (wholeDay) "HH:mm" else "h:mm a")
    val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), at.toLocalDate())
    val year = if (days < 365) "" else " yyyy"
    return when {
        days == 0L -> Announced("Today $time", "today", time)
        days < 7 -> Announced("${read("EEE")} $time", read("EEEE"), time)
        else -> Announced(read("d MMM$year"), read("d MMMM$year"), time)
    }
}

@Composable
fun announced(start: Long?) = announced(start, System.currentTimeMillis(), ZoneId.systemDefault(), DateFormat.is24HourFormat(LocalContext.current))
