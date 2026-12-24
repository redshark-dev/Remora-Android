package io.github.redshark_dev.remora.youtube

import kotlinx.serialization.json.decodeFromJsonElement

/** The lists of a channel in the order they show: only who makes music has releases. The tabs are a protobuf in Base64. */
enum class Kind(internal val tab: String) {
    Releases("EghyZWxlYXNlc_IGBQoDsgEA"),
    Courses("Egdjb3Vyc2Vz8gYFCgPCAQA="),
    Playlists("EglwbGF5bGlzdHPyBgoKCEIGCgIQaCIA"),
    Podcasts("Eghwb2RjYXN0c_IGBQoDugEA"),
}

/** `count` names what is in it, such as "8 lessons". */
class Playlist(override val id: String, val title: String, val count: String?, val thumbnail: String?) : Entry

private const val LIST =
    "lockupViewModel(contentId,metadata.lockupMetadataViewModel.title.content,contentImage.collectionThumbnailViewModel.primaryThumbnail.thumbnailViewModel" +
        "(image.sources,overlays.thumbnailOverlayBadgeViewModel.thumbnailBadges.thumbnailBadgeViewModel.text))"

private const val ITEM =
    "richItemRenderer.content($LIST,playlistRenderer(playlistId,title(simpleText,runs.text)," +
        "thumbnailRenderer(playlistCustomThumbnailRenderer.thumbnail.thumbnails,playlistVideoThumbnailRenderer.thumbnail.thumbnails)," +
        "thumbnailOverlays.thumbnailOverlayBottomPanelRenderer.text(simpleText,runs.text)))"

internal const val LISTS_FIELDS =
    "contents.twoColumnBrowseResultsRenderer.tabs.tabRenderer.content(richGridRenderer.contents($NEXT,$ITEM)," +
        "sectionListRenderer.contents.itemSectionRenderer.contents.gridRenderer.items($NEXT,$LIST))," +
        "onResponseReceivedActions.appendContinuationItemsAction.continuationItems($NEXT,$ITEM,$LIST)"

internal fun playlistsIn(response: String): Batch<Playlist> {
    val answer = json.parseToJsonElement(response)
    val lists = answer.all("lockupViewModel").mapNotNull { list ->
        Playlist(
            list.text("contentId") ?: return@mapNotNull null,
            list.find("title")?.text("content") ?: return@mapNotNull null,
            list.find("thumbnailBadgeViewModel")?.text("text"),
            list.image,
        )
    }
    val others = answer.all("playlistRenderer").mapNotNull { list ->
        Playlist(
            list.text("playlistId") ?: return@mapNotNull null,
            list.words("title") ?: return@mapNotNull null,
            list.find("thumbnailOverlayBottomPanelRenderer")?.words("text"),
            list.find("thumbnail")?.let { json.decodeFromJsonElement<Thumbnails>(it) }?.atLeast(240),
        )
    }
    return Batch((lists + others).toList(), answer.next)
}
