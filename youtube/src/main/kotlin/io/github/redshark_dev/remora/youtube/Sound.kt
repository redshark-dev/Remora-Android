package io.github.redshark_dev.remora.youtube

import java.util.Locale

/** 1 of the languages a video can be heard in. The [id] is its language and what YouTube calls its kind: 4 is the original. */
class Sound(val id: String, val name: String, internal val default: Boolean = false) {
    val original get() = id.endsWith(".4")
    internal val locale: Locale get() = Locale.forLanguageTag(id.substringBeforeLast('.'))
}

/** The original, or the one that fits the [wish] best. What YouTube marks as default can be dubbed. */
fun List<Sound>.usual(wish: Locale?): Sound? {
    val original = find { it.original } ?: find { it.default } ?: firstOrNull()
    if (wish == null || original?.locale?.language == wish.language) return original
    return filter { it.locale.language == wish.language }.minWithOrNull(compareBy({ it.locale.script != wish.script }, { it.locale.country != wish.country })) ?: original
}
