package io.github.redshark_dev.remora

import androidx.sqlite.SQLiteConnection
import java.io.InputStream
import java.util.zip.ZipInputStream

/** With the title of the import page, or null if it is no zip of these apps. A Takeout is not read, since it may hold GBs of videos. [database] opens one that lies in the zip. */
fun zipIn(zip: InputStream, now: Long, database: (InputStream, (SQLiteConnection) -> Stock) -> Stock): Pair<Int, Stock>? {
    val files = ZipInputStream(zip)
    val found = generateSequence(files::getNextEntry).takeWhile { !it.name.startsWith("Takeout/") }.mapNotNull {
        val name = it.name.substringAfterLast('/')
        when {
            name == "newpipe.db" -> R.string.import_from_newpipe to database(files) { newPipeIn(it, now) }
            name == "app_data.json" -> jsonIn(files, now)
            else -> null
        }
    }.filter { (_, stock) -> stock != Stock() }.toList()
    val stocks = found.map { it.second }
    return found.firstOrNull()?.first?.to(
        Stock(
            subscriptions = stocks.flatMap(Stock::subscriptions).distinctBy(Subscription::channel),
            history = stocks.flatMap(Stock::history).distinctBy(Opening::id),
            lists = stocks.flatMap(Stock::lists).distinctBy(OwnList::id),
            kept = stocks.flatMap(Stock::kept).distinctBy { it.video to it.list },
            playlists = stocks.flatMap(Stock::playlists).distinctBy(KeptPlaylist::id),
        ),
    )
}
