package com.wfsproject.wetubemusic.core

import java.net.URI
import java.net.URLDecoder

/** Where a link opens the app. */
sealed interface Opens {
    data class Song(val id: String, val playlist: String? = null) : Opens
    data class Page(val target: Target) : Opens
    data class Search(val query: String) : Opens
    data class Room(val code: String) : Opens
}

object Links {
    private val VIDEO = Regex("[A-Za-z0-9_-]{11}")
    private val URL = Regex("(https?|wetubemusic|wetube-music)://\\S+")

    fun isVideoId(s: String) = VIDEO.matches(s)

    /** What a link, or a shared text with one in it, points at. */
    fun parse(text: String): Opens? {
        val raw = URL.find(text)?.value ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val q = uri.rawQuery.orEmpty().split('&').mapNotNull { kv -> kv.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to runCatching { URLDecoder.decode(it[1], "UTF-8") }.getOrDefault("") } }.toMap()
        val own = uri.scheme.startsWith("wetube")
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: ""
        // wetubemusic://watch?v=… has the page where a web address has its host.
        val path = ((if (own && '.' !in host) listOf(host) else emptyList()) + uri.path.orEmpty().split('/')).filter { it.isNotEmpty() }
        if (path.firstOrNull() == "jam" && (own || host == "aerimusic.app")) return (q["c"] ?: path.getOrNull(1))?.let(JamCode::normalize)?.let { Opens.Room(it) }
        if (host == "youtu.be") return path.firstOrNull()?.takeIf(::isVideoId)?.let { Opens.Song(it, q["list"]) }
        if (!own && host != "youtube.com" && !host.endsWith(".youtube.com")) return null
        val id = path.getOrNull(1)
        return when (path.firstOrNull()) {
            "watch" -> q["v"]?.takeIf(::isVideoId)?.let { Opens.Song(it, q["list"]) } ?: q["list"]?.let { Opens.Page(Target.Playlist(it)) }
            "playlist" -> q["list"]?.let { Opens.Page(Target.Playlist(it)) }
            "browse" -> when {
                id == null -> null
                id.startsWith("MPRE") -> Opens.Page(Target.Album(id))
                id.startsWith("VL") -> Opens.Page(Target.Playlist(id.removePrefix("VL")))
                id.startsWith("UC") -> Opens.Page(Target.Artist(id))
                else -> null
            }
            "channel" -> id?.let { Opens.Page(Target.Artist(it)) }
            "shorts", "live", "embed" -> id?.takeIf(::isVideoId)?.let { Opens.Song(it) }
            "search", "results" -> (q["q"] ?: q["search_query"])?.let { Opens.Search(it) }
            else -> null
        }
    }

    fun song(id: String) = "https://music.youtube.com/watch?v=$id"

    fun of(t: Target): String? = when (t) {
        is Target.Song -> song(t.track.id).takeIf { !t.track.isLocal }
        is Target.Album -> "https://music.youtube.com/browse/${t.id}"
        is Target.Playlist -> if (t.id.startsWith(LocalStore.PREFIX)) null else "https://music.youtube.com/playlist?list=${t.id}"
        is Target.Artist -> "https://music.youtube.com/channel/${t.id}"
    }
}
