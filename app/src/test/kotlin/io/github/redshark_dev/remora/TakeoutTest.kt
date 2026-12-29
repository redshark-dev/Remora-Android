package io.github.redshark_dev.remora

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The files follow the parsers of Flow, with invented names. */
class TakeoutTest {
    private val a = "UC" + "a".repeat(22)
    private val b = "UC" + "b".repeat(22)

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    private fun read(vararg zips: ByteArray, languages: List<Locale> = listOf(Locale.US), zone: String = "Europe/Vienna") =
        Takeout(NOW, ZoneId.of(zone), languages).also { takeout -> zips.forEach { takeout.read(it.inputStream()) } }.stock()

    private fun millis(time: String) = Instant.parse(time).toEpochMilli()

    @Test
    fun `reads quoted fields`() = assertEquals(
        listOf(listOf("a", "b, c", "say \"hi\"\r\nyou"), listOf("", "\"", "")),
        rowsIn("\uFEFF\"a\",\"b, c\",\"say \"\"hi\"\"\r\nyou\"\r\n,\"\"\"\",".reader()).toList(),
    )

    @Test
    fun `finds subscriptions and playlists in the language of the account and in several zips`() {
        val stock = read(
            zip(
                "Takeout/YouTube und YouTube Music/Abos/Abos.csv" to "Kanal-ID,Kanal-URL,Kanaltitel\n$a,http://www.youtube.com/channel/$a,\"Koch, Backe\"\n$b,http://www.youtube.com/channel/$b,\n",
                "Takeout/YouTube und YouTube Music/Playlists/Musik_ laut_-Videos.csv" to "Video-ID,Zeitstempel\nvideo-aaaaa,2024-05-01T10:00:00+00:00\nvideo-bbbbb,2024-05-02T10:00:00+00:00\n",
            ),
            zip(
                "Takeout/YouTube und YouTube Music/Playlists/Playlists.csv" to "ID,1,2,3,4,5,6,7,8,9,Titel,11,12\nPLmusic,,,,,,,,,,Musik: laut?,2024-06-01T00:00:00+00:00,2024-04-01T00:00:00+00:00\nPLroad,,,,,,,,,,Road,2023-01-01T00:00:00+00:00,\n",
                "Takeout/YouTube und YouTube Music/Playlists/Road-Videos.csv" to "Video-ID,Zeitstempel\nvideo-aaaaa,\n",
                "Takeout/YouTube und YouTube Music/Playlists/Später ansehen-Videos.csv" to "Video-ID,Zeitstempel\nvideo-ccccc,2024-05-03T10:00:00+00:00\n",
                "Takeout/YouTube und YouTube Music/Playlists/Leer-Videos.csv" to "Video-ID,Zeitstempel\n",
                "Takeout/Andere/Abos.csv" to "$b,http://www.youtube.com/channel/$b,Nein\n",
            ),
        )!!
        assertEquals(listOf(Triple(a, "Koch, Backe", NOW)), stock.subscriptions.map { Triple(it.channel, it.name, it.since) })
        assertEquals(
            mapOf("takeout:PLmusic" to "Musik: laut?", "takeout:PLroad" to "Road"),
            stock.lists.associate { it.id to it.name },
        )
        assertEquals(
            listOf(
                Triple("video-aaaaa", "takeout:PLmusic", millis("2024-05-01T10:00:00Z")),
                Triple("video-bbbbb", "takeout:PLmusic", millis("2024-05-02T10:00:00Z")),
                Triple("video-aaaaa", "takeout:PLroad", millis("2023-01-01T00:00:00Z")),
                Triple("video-ccccc", "Saved", millis("2024-05-03T10:00:00Z")),
            ),
            stock.kept.map { Triple(it.video, it.list, it.since) },
        )
        assertEquals(listOf(0L, 1L), stock.kept.filter { it.list == "takeout:PLmusic" }.map { it.position })
    }

    @Test
    fun `finds the names of playlists between translated words`() {
        fun names(files: List<String>, vararg titles: String) = namesOf(files, titles.toList()).values.toList()
        assertEquals(listOf("My List", "Cyber"), names(listOf("p/My List-videos.csv", "p/Cyber videos(1).csv")))
        assertEquals(listOf("Videos", "Road"), names(listOf("p/Videos-videos.csv", "p/Road-videos.csv"), "Road", "Videos"))
        assertEquals(listOf("Japan's, best"), names(listOf("p/فيديوهات _Japan_s, best_.csv"), "Japan's, best"))
        assertEquals(listOf("A very long name that Google cuts"), names(listOf("p/A very long name that Goo-videos.csv"), "A very long name that Google cuts"))
        assertEquals(listOf("Road", "Music", "Später"), names(listOf("p/Vidéos de Road.csv", "p/Vidéos de Music.csv", "p/Vidéos de Später.csv"), "Road", "Music"))
    }

    @Test
    fun `an own playlist called Watch later is not the one of YouTube`() {
        val row = "ID,Time\nvideo-aaaaa,\n"
        val stock = read(
            zip(
                "Takeout/YouTube/playlists/Watch later-videos.csv" to row,
                "Takeout/YouTube/playlists/Watch later-videos(1).csv" to row,
                "Takeout/YouTube/playlists/playlists.csv" to "PLown,,,,,,,,,,Watch later\n",
            ),
        )!!
        assertEquals(listOf("takeout:PLown"), stock.lists.map { it.id })
        assertEquals(setOf("Saved", "takeout:PLown"), stock.kept.map { it.list }.toSet())
    }

    private fun json(title: String, video: String, channel: String?, time: String, more: String = "") =
        """{"header":"YouTube","title":"$title","titleUrl":"https://www.youtube.com/watch?v\u003d$video",""" +
            (if (channel == null) "" else """"subtitles":[{"name":"Of $channel","url":"https://www.youtube.com/channel/$channel"}],""") + """$more"time":"$time"}"""

    private fun html(title: String, video: String, channel: String, time: String, details: String = "") =
        """<div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp"><div class="mdl-grid"><div class="header-cell mdl-cell mdl-cell--12-col"><p class="mdl-typography--title">YouTube<br></p></div>""" +
            """<div class="content-cell mdl-cell mdl-cell--6-col mdl-typography--body-1">Watched <a href="https://www.youtube.com/watch?v=$video">$title</a><br><a href="https://www.youtube.com/channel/$channel">Of $channel</a><br>$time<br></div>""" +
            """<div class="content-cell mdl-cell mdl-cell--6-col mdl-typography--body-1 mdl-typography--text-right"></div><div class="content-cell mdl-cell mdl-cell--12-col mdl-typography--caption"><b>Products:</b><br>&emsp;YouTube<br>$details""" +
            """<b>Why is this here?</b><br>&emsp;See <a href="https://myaccount.google.com/activitycontrols">here</a>.</div></div></div>"""

    @Test
    fun `reads the same history from both formats`() {
        val fromJson = read(
            zip(
                "Takeout/YouTube and YouTube Music/history/watch-history.json" to listOf(
                    json("Watched Tea & Cake", "video-aaaaa", a, "2026-10-04T19:56:07.123Z"),
                    json("Watched An ad", "video-ddddd", a, "2026-10-04T19:00:00Z", """"details":[{"name":"From Google Ads"}],"""),
                    json("Watched Gone", "video-eeeee", null, "2026-10-04T18:00:00Z"),
                    json("Watched Walk", "video-bbbbb", b, "2026-01-02T08:00:00Z"),
                ).joinToString(",", "[", "]"),
                "Takeout/My Activity/YouTube/MyActivity.json" to "[${json("Watched Twice", "video-aaaaa", a, "2026-10-04T19:56:07Z")}]",
            ),
        )!!.history
        val fromHtml = read(
            zip(
                "Takeout/YouTube and YouTube Music/history/watch-history.html" to "<html><style>.outer-cell{}</style><body>" +
                    html("Tea &amp; Cake", "video-aaaaa", a, "Oct 4, 2026, 9:56:07\u202FPM CEST") +
                    html("An ad", "video-ddddd", a, "Oct 4, 2026, 9:00:00\u202FPM CEST", "<b>Details:</b><br>&emsp;From Google Ads<br>") +
                    html("Walk", "video-bbbbb", b, "Jan 2, 2026, 9:00:00\u202FAM CET") + "</body></html>",
            ),
        )!!.history
        assertEquals(listOf("Tea & Cake" to a, "Walk" to b), fromJson.map { it.title to it.channel })
        assertEquals(listOf(millis("2026-10-04T19:56:07.123Z"), millis("2026-01-02T08:00:00Z")), fromJson.map { it.opened })
        assertEquals(fromJson.map { listOf(it.id, it.title, it.name) }, fromHtml.map { listOf(it.id, it.title, it.name) })
    }

    @Test
    fun `finds the words around a title`() {
        fun titles(vararg all: String) = read(
            zip("Takeout/YouTube/h.json" to all.mapIndexed { index, it -> json(it, "video-aaaa$index", "UC" + "$index".repeat(22), "2026-01-02T08:00:0${index}Z") }.joinToString(",", "[", "]")),
        )!!.history.map { it.title }
        assertEquals(listOf("The Walk", "Tea"), titles("The Walk angesehen", "Tea angesehen"))
        assertEquals(listOf("The Walk", "Tea"), titles("Hai guardato The Walk", "Hai guardato Tea"))
        assertEquals(listOf("Watched Tea"), titles("Watched Tea"))
    }

    @Test
    fun `reads the dates of any language`() {
        fun opened(vararg times: String, languages: List<Locale> = listOf(Locale.US)) = read(
            zip("Takeout/YouTube/h.html" to times.mapIndexed { index, it -> html("Tea", "video-aaaa$index", a, it) }.joinToString("")),
            languages = languages,
        )?.history?.map { Instant.ofEpochMilli(it.opened).toString() }
        assertEquals(listOf("2026-10-04T20:56:07Z", "2026-02-13T09:01:02Z"), opened("04.10.2026, 22:56:07 MESZ", "13.02.2026, 10:01:02 MEZ", languages = listOf(Locale.US, Locale.GERMANY)))
        assertEquals(listOf("2026-10-04T20:56:07Z", "2026-02-13T09:01:02Z"), opened("4 paź 2026, 22:56:07 CEST", "13 lut 2026, 10:01:02 CET"))
        assertEquals(listOf("2026-10-04T17:56:07Z"), opened("Oct 4, 2026, 10:56:07 PM GMT+05:00"))
        assertNull(opened("yesterday"))
    }

    @Test
    fun `other zips hold nothing`() = assertNull(read(zip("notes/readme.csv" to "$a,http://www.youtube.com/channel/$a,No\n", "Takeout/YouTube/x.json" to "{\"a\":1}")))

    private companion object {
        const val NOW = 1_800_000_000_000
    }
}
