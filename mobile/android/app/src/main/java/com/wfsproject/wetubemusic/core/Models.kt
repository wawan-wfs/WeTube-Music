package com.wfsproject.wetubemusic.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Thumb(val url: String, val width: Int = 0, val height: Int = 0)

@Serializable
data class Link(val name: String, val id: String? = null)

/** Field names match the desktop app's, since Listen together sends songs between the two. */
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: List<Link> = emptyList(),
    val album: Link? = null,
    val duration: Int? = null,
    val thumbs: List<Thumb> = emptyList(),
    val plays: Long? = null,
    @SerialName("music_video") val musicVideo: Boolean = false,
    val video: Boolean = false,
    val explicit: Boolean = false,
    /** What removing this entry from its playlist takes. */
    val setId: String? = null,
    /** Set for a file on the device, which plays from here. */
    val localUri: String? = null,
) {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
    val isLocal: Boolean get() = localUri != null

    fun cover(px: Int): String? = thumbs.sized(px)
}

/** The picture closest to [px] wide. Google's image servers resize one to any size asked for. */
fun List<Thumb>.sized(px: Int): String? {
    val best = filter { it.width >= px }.minByOrNull { it.width } ?: maxByOrNull { it.width } ?: return null
    return resizeThumb(best.url, px)
}

private val SIZE_WH = Regex("=w\\d+-h\\d+")
private val SIZE_S = Regex("=s\\d+")

fun resizeThumb(url: String, px: Int): String = when {
    "googleusercontent.com" !in url && "ggpht.com" !in url -> url
    SIZE_WH.containsMatchIn(url) -> SIZE_WH.replace(url, "=w$px-h$px")
    SIZE_S.containsMatchIn(url) -> SIZE_S.replace(url, "=s$px")
    else -> url
}

sealed interface Target {
    data class Song(val track: Track) : Target
    data class Album(val id: String) : Target
    data class Playlist(val id: String) : Target
    data class Artist(val id: String) : Target
}

data class Card(
    val title: String,
    val subtitle: String,
    val thumbs: List<Thumb>,
    val target: Target,
    val links: List<Link> = emptyList(),
) {
    val round: Boolean get() = target is Target.Artist
}

data class BrowseLink(val id: String, val params: String? = null)

data class Shelf(
    val title: String,
    val strapline: String? = null,
    val more: BrowseLink? = null,
    val cards: List<Card> = emptyList(),
    val tracks: List<Track> = emptyList(),
)

data class Chip(val title: String, val params: String?, val selected: Boolean)

data class HomePage(val chips: List<Chip>, val shelves: List<Shelf>, val continuation: String?)

data class BrowsePage(val title: String, val shelves: List<Shelf>)

data class Mood(val title: String, val params: String, val color: Long)

data class MoodGroup(val title: String, val moods: List<Mood>)

data class Charts(val top: List<Track>, val playlists: List<Card>, val artists: List<Card>, val countries: List<String>)

enum class SearchFilter(val params: String) {
    Songs("EgWKAQIIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
    Videos("EgWKAQIQAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
    Albums("EgWKAQIYAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
    Artists("EgWKAQIgAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
    Playlists("EgeKAQQoADgBahIQAxAEEAkQDhAKEAUQERAQEBU%3D"),
    Community("EgeKAQQoAEABahIQAxAEEAkQDhAKEAUQERAQEBU%3D"),
    Podcasts("EgWKAQJQAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
    Episodes("EgWKAQJIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D"),
}

data class SearchPage(val tracks: List<Track>, val cards: List<Card>, val continuation: String?)

data class SearchLead(val top: Card?, val corrected: String?, val shelves: List<Shelf>)

data class Suggestion(val text: String, val past: Boolean)

/** An album or a playlist. */
data class Collection(
    val id: String,
    val isAlbum: Boolean,
    val title: String,
    val subtitle: String,
    val artists: List<Link>,
    val description: String?,
    val thumbs: List<Thumb>,
    val tracks: List<Track>,
    /** What saving it to the library takes: an album's own playlist. */
    val saveId: String?,
    val mix: String?,
    val owned: Boolean,
    val continuation: String?,
)

data class ArtistPage(
    val id: String,
    val name: String,
    val thumbs: List<Thumb>,
    val subscribers: String?,
    val subscribed: Boolean,
    val channelId: String?,
    val mix: String?,
    val description: String?,
    val top: List<Track>,
    val topPlaylist: String?,
    val shelves: List<Shelf>,
)

data class Account(val name: String, val photo: String?)

data class Comment(
    val id: String,
    val author: String,
    val avatar: String,
    val published: String,
    val text: String,
    val likes: String,
    val replies: String,
    val repliesToken: String?,
)

data class CommentPage(val comments: List<Comment>, val next: String?)

fun formatDuration(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val (h, m) = s / 3600 to s % 3600 / 60
    return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s % 60) else "%d:%02d".format(java.util.Locale.ROOT, m, s % 60)
}
