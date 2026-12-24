package com.wfsproject.wetubemusic.core

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** What the app asks YouTube Music for, and the changes it makes to the account's library. */
class YouTubeMusic(val api: YtApi, private val settings: () -> Settings) {
    private suspend fun browse(id: String, params: String? = null, auth: Boolean = true) = api.call("browse", auth) {
        put("browseId", id)
        if (params != null) put("params", params)
    }

    private suspend fun more(token: String, auth: Boolean = true) = api.call("browse", auth) { put("continuation", token) }

    private fun <T> T?.orEmptyPage(): T = this ?: throw IOException("YouTube Music returned a page the app can't read")

    /** Without explicit songs, when they're hidden. */
    private fun List<Track>.clean() = if (settings().hideExplicit) filter { !it.explicit } else this
    private fun List<Card>.cleanCards() = if (settings().hideExplicit) filter { (it.target as? Target.Song)?.track?.explicit != true } else this
    private fun List<Shelf>.cleanShelves() =
        if (!settings().hideExplicit) this else map { it.copy(cards = it.cards.cleanCards(), tracks = it.tracks.clean()) }.filter { it.cards.isNotEmpty() || it.tracks.isNotEmpty() }

    suspend fun home(params: String?): HomePage = YtParser.home(browse("FEmusic_home", params), settings().showVideos).let { it.copy(shelves = it.shelves.cleanShelves()) }
    suspend fun homeMore(token: String): HomePage = YtParser.homeMore(more(token), settings().showVideos).let { it.copy(shelves = it.shelves.cleanShelves()) }
    suspend fun moods(): List<MoodGroup> = YtParser.moods(browse("FEmusic_moods_and_genres"))
    suspend fun mood(params: String): BrowsePage = page(BrowseLink("FEmusic_moods_and_genres_category", params))
    suspend fun page(link: BrowseLink): BrowsePage = YtParser.browse(browse(link.id, link.params)).let { it.copy(shelves = it.shelves.cleanShelves()) }
    suspend fun newReleases(): List<Card> = YtParser.browse(browse("FEmusic_new_releases_albums")).shelves.flatMap { it.cards }

    suspend fun charts(country: String): Charts = YtParser.charts(api.call("browse", false) {
        put("browseId", "FEmusic_charts")
        put("params", "sgYPRkVtdXNpY19leHBsb3Jl")
        putJsonObject("formData") { putJsonArray("selectedValues") { add(country) } }
    }).let { it.copy(top = it.top.clean()) }

    suspend fun searchLead(q: String): SearchLead = YtParser.searchLead(api.call("search") { put("query", q) }).let { it.copy(shelves = it.shelves.cleanShelves()) }
    suspend fun search(q: String, f: SearchFilter): SearchPage = YtParser.search(api.call("search") { put("query", q); put("params", f.params) }).let { it.copy(tracks = it.tracks.clean()) }
    suspend fun searchMore(token: String): SearchPage = YtParser.search(api.call("search") { put("continuation", token) }).let { it.copy(tracks = it.tracks.clean()) }
    suspend fun suggestions(q: String): List<Suggestion> = YtParser.suggestions(api.call("music/get_search_suggestions") { put("input", q) })

    /** Albums are asked for signed out, as anyone sees them. */
    suspend fun album(id: String): Collection = YtParser.album(browse(id, auth = id.startsWith("FEmusic")), id).orEmptyPage()

    /** The first page of a playlist: about a hundred songs. */
    suspend fun playlist(id: String): Collection {
        if (id == LIBRARY_SONGS) {
            val (tracks, next) = YtParser.librarySongs(api.callSignedIn("browse") { put("browseId", id) })
            return Collection(id, false, "", "", emptyList(), null, emptyList(), tracks, null, null, false, next)
        }
        return YtParser.playlist(browse(if (id.startsWith("MPSP")) id else "VL$id"), id).orEmptyPage()
    }

    suspend fun playlistMore(token: String): Pair<List<Track>, String?> = YtParser.playlistMore(more(token))

    /** Every song of a playlist, up to [limit]: a mix (`RD…`) goes on without end. */
    suspend fun allTracks(c: Collection, limit: Int = if (c.id.startsWith("RD")) 200 else 5000): List<Track> {
        val out = c.tracks.toMutableList()
        var token = c.continuation
        while (token != null && out.size < limit) {
            val (tracks, next) = playlistMore(token)
            if (tracks.isEmpty()) break
            out += tracks
            token = next
        }
        return out.take(limit)
    }

    suspend fun collection(t: Target): Collection = when (t) {
        is Target.Album -> album(t.id)
        is Target.Playlist -> playlist(t.id)
        else -> throw IllegalArgumentException("not a list of songs")
    }

    suspend fun artist(id: String): ArtistPage = YtParser.artist(browse(id), id).orEmptyPage()

    // ---------------------------------------------------------------- the song playing

    private fun JsonObjectBuilder.panel() {
        put("enablePersistentPlaylistPanel", true)
        put("isAudioOnly", true)
    }

    /** A song's radio, or with [mix] a list's own. Songs only, unless it's nothing but videos. */
    suspend fun radio(videoId: String?, mix: String? = null, limit: Int = 25): List<Track> {
        val first = api.call("next") {
            put("playlistId", mix ?: "RDAMVM$videoId")
            put("params", if (mix != null) "wAEB" else "wAEB8gECeAE%3D")
            if (mix == null) put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
            panel()
        }
        var (items, token) = YtParser.radio(first)
        while (items.size < limit && token != null) {
            val t = token
            val (next, after) = YtParser.radio(api.call("next") { put("continuation", t); panel() })
            if (next.isEmpty()) break
            items = items + next
            token = after
        }
        val songs = items.filter { !it.second }.ifEmpty { items }
        return songs.map { it.first }.distinctBy { it.id }.clean()
    }

    private suspend fun next(videoId: String, auth: Boolean = true) = api.call("next", auth) { put("videoId", videoId); panel() }

    /** One song by its id, as a shared link gives it. */
    suspend fun song(videoId: String): Track? = YtParser.radio(next(videoId)).first.firstOrNull { it.first.id == videoId }?.first

    suspend fun plainLyrics(videoId: String): String? {
        val id = YtParser.tabId(next(videoId, false), "MPLY") ?: return null
        return YtParser.plainLyrics(browse(id, auth = false))
    }

    suspend fun related(videoId: String): List<Shelf> {
        val id = YtParser.tabId(next(videoId), "MPTR") ?: return emptyList()
        return YtParser.related(browse(id)).cleanShelves()
    }

    suspend fun comments(videoId: String): CommentPage? = YtParser.commentsToken(next(videoId))?.let { moreComments(it) }
    suspend fun moreComments(token: String): CommentPage = YtParser.comments(api.call("next") { put("continuation", token) })

    /** Puts a play in the account's YouTube Music history, as the web player does. */
    suspend fun reportPlay(videoId: String) {
        if (!api.signedIn) return
        val sts = api.signatureTimestamp()
        val p = api.callSignedIn("player") {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            if (sts != null) putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("signatureTimestamp", sts) } }
        }
        val url = p["playbackTracking"]["videostatsPlaybackUrl"]["baseUrl"].str ?: return
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val cpn = (1..16).map { alphabet.random() }.joinToString("")
        api.ping("$url&ver=2&c=WEB_REMIX&cpn=$cpn")
    }

    // ---------------------------------------------------------------- the account

    suspend fun account(): Account? = YtParser.account(api.callSignedIn("account/account_menu") {})

    private suspend fun library(first: J): List<Card> {
        var (cards, token) = YtParser.library(first)
        var pages = 0
        while (token != null && pages++ < 40) {
            val (next, after) = YtParser.library(more(token))
            if (next.isEmpty()) break
            cards = cards + next
            token = after
        }
        return cards.filter { it.target !is Target.Song }
    }

    suspend fun savedPlaylists() = library(api.callSignedIn("browse") { put("continuation", "4qmFsgIrEhdGRW11c2ljX2xpa2VkX3BsYXlsaXN0cxoQZ2dNR0tnUUlBQkFCb0FZQg%3D%3D") })
    suspend fun savedAlbums() = library(api.callSignedIn("browse") { put("continuation", "4qmFsgIoEhRGRW11c2ljX2xpa2VkX2FsYnVtcxoQZ2dNR0tnUUlBQkFCb0FZQg%3D%3D") })
    suspend fun savedArtists() = library(api.callSignedIn("browse") { put("browseId", "FEmusic_library_corpus_artists") })
    suspend fun history(): List<Track> = YtParser.history(api.callSignedIn("browse") {
        put("browseId", "FEmusic_history")
        put("params", "oggECgIIAQ%3D%3D")
    })

    private suspend fun write(endpoint: String, body: JsonObjectBuilder.() -> Unit): J {
        val v = api.callSignedIn(endpoint, body)
        if (v["status"].str?.contains("SUCCEEDED") == false) throw IOException("YouTube Music rejected the change")
        return v
    }

    suspend fun setLike(videoId: String, like: Boolean) = write(if (like) "like/like" else "like/removelike") { putJsonObject("target") { put("videoId", videoId) } }
    suspend fun saveCollection(playlistId: String, save: Boolean) =
        write(if (save) "like/like" else "like/removelike") { putJsonObject("target") { put("playlistId", playlistId.removePrefix("MPSP")) } }

    suspend fun setSubscribed(channelId: String, on: Boolean) = write(if (on) "subscription/subscribe" else "subscription/unsubscribe") { putJsonArray("channelIds") { add(channelId) } }

    suspend fun createPlaylist(title: String, videoIds: List<String>): String = write("playlist/create") {
        // YouTube Music errors out on titles containing these.
        put("title", title.filter { it != '<' && it != '>' })
        put("description", "")
        put("privacyStatus", "PRIVATE")
        putJsonArray("videoIds") { videoIds.forEach { add(it) } }
    }["playlistId"].str ?: throw IOException("YouTube Music did not return a playlist")

    private suspend fun edit(id: String, action: JsonObjectBuilder.() -> Unit) = write("browse/edit_playlist") {
        put("playlistId", id)
        putJsonArray("actions") { addJsonObject(action) }
    }

    /** Songs the playlist has already are left out. */
    suspend fun addToPlaylist(id: String, videoIds: List<String>) = write("browse/edit_playlist") {
        put("playlistId", id)
        putJsonArray("actions") {
            videoIds.forEach { v ->
                addJsonObject {
                    put("action", "ACTION_ADD_VIDEO")
                    put("addedVideoId", v)
                    put("dedupeOption", "DEDUPE_OPTION_DROP_DUPLICATE")
                }
            }
        }
    }

    suspend fun removeFromPlaylist(id: String, t: Track) = edit(id) {
        put("action", if (t.setId == null) "ACTION_REMOVE_VIDEO_BY_VIDEO_ID" else "ACTION_REMOVE_VIDEO")
        put("removedVideoId", t.id)
        if (t.setId != null) put("setVideoId", t.setId)
    }

    suspend fun renamePlaylist(id: String, title: String) = edit(id) {
        put("action", "ACTION_SET_PLAYLIST_NAME")
        put("playlistName", title)
    }

    suspend fun deletePlaylist(id: String) = write("playlist/delete") { put("playlistId", id) }

    companion object {
        const val LIBRARY_SONGS = "FEmusic_liked_videos"
        const val LIKED = "LM"
    }
}
