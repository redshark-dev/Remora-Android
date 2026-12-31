package io.github.redshark_dev.remora.youtube

sealed interface Link {
    /** [place] is the time in the link, in milliseconds. */
    data class Video(val id: String, val place: Long?) : Link

    data class Playlist(val id: String) : Link

    data class Post(val id: String) : Link

    data class Channel(val address: String) : Link

    data class Other(val address: String) : Link
}

private val site = Regex("""https?://(?:(?:www\.|m\.|music\.)?youtube\.com|[\w.-]*piped[\w.-]*)(?=[/?#]|$)""", RegexOption.IGNORE_CASE)
private val address = Regex("""https?://\S*[^\s.,;:!?)>"']""")
private val time = Regex("""[?&#](?:t|start)=(?=\d)(?:(\d{1,3})h)?(?:(\d{1,4})m)?(?:(\d{1,6})s?)?(?!\w)""")
private val list = Regex("""/playlist\?(?:.*&)?list=([\w-]+)""")
private val post = Regex("""youtube\.com/(?:post/|channel/[^/]+/community\?(?:.*&)?lb=)([\w-]+)""")
private val channel = Regex("""/channel/UC[\w-]{22}(?![\w-]).*""")

/** The first link in the text. Piped keeps the paths of YouTube, but only some of its addresses can be told by their name. */
fun linkIn(text: String): Link? {
    val links = address.findAll(text).map { it.value.replace(site, "https://www.youtube.com") }.toList()
    links.firstNotNullOfOrNull { link -> videoId(link)?.let { Link.Video(it, placeIn(link)) } }?.let { return it }
    val link = links.firstOrNull() ?: return null
    list.find(link)?.let { return Link.Playlist(it.groupValues[1]) }
    post.find(link)?.let { return Link.Post(it.groupValues[1]) }
    channel.find(link)?.let { return Link.Channel("https://www.youtube.com${it.value}") }
    return if (mayLeadToChannel(link)) Link.Channel(link) else Link.Other(link)
}

private fun placeIn(link: String) = time.find(link)?.destructured?.let { (hours, minutes, seconds) ->
    fun number(digits: String) = digits.toLongOrNull() ?: 0
    (number(hours) * 3600 + number(minutes) * 60 + number(seconds)) * 1000
}
