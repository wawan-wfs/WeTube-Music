package com.wfsproject.wetubemusic.core

import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

@Serializable
data class Play(val track: Track, val at: Long)

@Serializable
data class LocalPlaylist(val id: String, val name: String, val tracks: List<Track>)

@Serializable
data class SavedQueue(val tracks: List<Track> = emptyList(), val index: Int = 0, val positionMs: Long = 0, val repeat: Int = 0, val shuffle: Boolean = false)

@Serializable
data class Library(
    val plays: List<Play> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val playlists: List<LocalPlaylist> = emptyList(),
    val searches: List<String> = emptyList(),
    /** Milliseconds each song's lyrics are shifted by. */
    val lyricOffsets: Map<String, Int> = emptyMap(),
    /** How often each song was played, which outlives [plays]. */
    val counts: Map<String, Int> = emptyMap(),
    val listenedSeconds: Long = 0,
)

@Serializable
data class Backup(val app: String = "WeTube Music", val version: Int = 1, val settings: Settings, val library: Library)

/** What the app remembers on the device, account or not. */
class LocalStore(dir: File) {
    val file = JsonFile(File(dir, "library.json"), Library.serializer(), Library())
    val queue = JsonFile(File(dir, "queue.json"), SavedQueue.serializer(), SavedQueue())
    val state get() = file.state
    val value: Library get() = file.value

    fun played(t: Track) = file.update { l ->
        l.copy(
            plays = (listOf(Play(t, System.currentTimeMillis())) + l.plays.filterNot { it.track.id == t.id }).take(500),
            counts = l.counts + (t.id to (l.counts[t.id] ?: 0) + 1),
        )
    }

    fun listened(seconds: Long) = file.update { it.copy(listenedSeconds = it.listenedSeconds + seconds) }

    fun forgetPlays() = file.update { it.copy(plays = emptyList(), counts = emptyMap(), listenedSeconds = 0) }

    fun isFavorite(id: String) = value.favorites.any { it.id == id }

    fun setFavorite(t: Track, on: Boolean) = file.update { l ->
        l.copy(favorites = l.favorites.filterNot { it.id == t.id }.let { if (on) listOf(t.copy(setId = null)) + it else it })
    }

    fun createPlaylist(name: String, tracks: List<Track> = emptyList()): LocalPlaylist {
        val p = LocalPlaylist(PREFIX + UUID.randomUUID(), name, tracks.distinctBy { it.id })
        file.update { it.copy(playlists = listOf(p) + it.playlists) }
        return p
    }

    private fun edit(id: String, f: (LocalPlaylist) -> LocalPlaylist) = file.update { l -> l.copy(playlists = l.playlists.map { if (it.id == id) f(it) else it }) }

    fun rename(id: String, name: String) = edit(id) { it.copy(name = name) }
    fun add(id: String, tracks: List<Track>) = edit(id) { p -> p.copy(tracks = (p.tracks + tracks.map { it.copy(setId = null) }).distinctBy { it.id }) }
    fun remove(id: String, trackId: String) = edit(id) { p -> p.copy(tracks = p.tracks.filterNot { it.id == trackId }) }
    fun delete(id: String) = file.update { l -> l.copy(playlists = l.playlists.filterNot { it.id == id }) }

    fun searched(q: String) = file.update { l -> l.copy(searches = (listOf(q) + l.searches.filterNot { it.equals(q, true) }).take(30)) }
    fun forgetSearch(q: String?) = file.update { l -> l.copy(searches = if (q == null) emptyList() else l.searches - q) }

    fun setLyricOffset(id: String, ms: Int) = file.update { l -> l.copy(lyricOffsets = if (ms == 0) l.lyricOffsets - id else l.lyricOffsets + (id to ms)) }

    /** The songs played most, for the library's "Most played". */
    fun mostPlayed(limit: Int = 100): List<Track> = value.let { l -> l.plays.map { it.track }.filter { (l.counts[it.id] ?: 0) > 1 }.sortedByDescending { l.counts[it.id] ?: 0 }.take(limit) }

    companion object {
        const val PREFIX = "local-"
    }
}
