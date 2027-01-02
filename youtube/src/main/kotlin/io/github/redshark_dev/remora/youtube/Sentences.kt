package io.github.redshark_dev.remora.youtube

/** Starts at [from] in ms. */
data class Sentence(val from: Long, val text: String)

/**
 * The lines joined up to where a sentence ends. A track without punctuation would become 1 endless sentence,
 * so what takes longer than somebody speaks without a stop is split at its pauses.
 */
fun List<Line>.sentences(): List<Sentence> {
    val parts = flatMap { it.parts() }
    val pauses = pauses(parts)
    val sentences = mutableListOf<Sentence>()
    fun keep(from: Int, until: Int) {
        sentences += Sentence(parts[from].from, parts.subList(from, until).joinToString("") { it.text }.trim())
    }
    fun split(from: Int, until: Int) {
        val start = parts[from].from
        val end = parts[until - 1].until
        if (until - from == 1 || end - start <= PIECE_MS) return keep(from, until)
        // The longest pause, but not one that leaves a single word behind.
        val cut = (from + 1 until until).maxBy { (pauses[it] + 50) * minOf(parts[it].from - start, end - parts[it].from) }
        split(from, cut)
        split(cut, until)
    }
    var from = 0
    for (next in 1..parts.size) {
        val last = parts[next - 1]
        val follows = parts.getOrNull(next)
        if (follows != null && !last.alone && !follows.alone && pauses[next] < BREAK_MS && !last.ends(follows)) continue
        if (last.until - parts[from].from > SENTENCE_MS) split(from, next) else keep(from, next)
        from = next
    }
    return sentences
}

private const val SENTENCE_MS = 30_000
private const val PIECE_MS = 10_000
private const val BREAK_MS = 3_000

/** A word with the space before it. */
private class Piece(val from: Long, val until: Long, val text: String, val alone: Boolean, val timed: Boolean) {
    fun ends(next: Piece) = end.containsMatchIn(text) && text.trim() !in titles && !next.text.trim().first().isLowerCase()
}

private val end = Regex("""[.!?…。！？؟۔।]["'”’»)\]」』]*$""")
private val titles = setOf("Mr.", "Mrs.", "Ms.", "Dr.", "Prof.", "St.")

/** Chinese and Japanese have no space after the end of a sentence. */
private val word = Regex("""\S+?(?:[。！？]+[」』]*|(?=\s|$))""")

/** What somebody sings or a sound such as "(Laughter)". */
private val sound = Regex("""[\[(（].*[])）]|♪.*♪""", RegexOption.DOT_MATCHES_ALL)

private fun Line.parts(): List<Piece> {
    val timed = words.isNotEmpty()
    // Without the times of the words each takes its share of the line.
    fun time(at: Int) = if (timed) (words.findLast { it.at <= at } ?: words.first()).from else from + (until - from) * at / text.length
    if (sound.matches(text)) return listOf(Piece(from, if (timed) words.last().from else until, " " + text.replace(blanks, " "), true, timed))
    return word.findAll(text).map {
        val start = time(it.range.first)
        val spaced = it.range.first == 0 || text[it.range.first - 1].isWhitespace()
        Piece(start, if (timed) start else time(it.range.last + 1), if (spaced) " ${it.value}" else it.value, false, timed)
    }.toList()
}

private val blanks = Regex("""\s+""")

/** In ms before each part. YouTube times the last word before a pause too late and lets the next one start exactly 1 s after it, so the pause lies between those 2. */
private fun pauses(parts: List<Piece>): LongArray {
    val pauses = LongArray(parts.size)
    for (at in 1 until parts.size) {
        pauses[at] = (parts[at].from - parts[at - 1].until).coerceAtLeast(0)
        if (parts[at].timed && parts[at - 1].timed && pauses[at] == 1_000L) {
            pauses[at] += pauses[at - 1]
            pauses[at - 1] = 0
        }
    }
    return pauses
}
