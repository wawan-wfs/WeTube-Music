package com.wfsproject.wetubemusic.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.MainActivity
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.inLanguage
import com.wfsproject.wetubemusic.core.LocalStore
import com.wfsproject.wetubemusic.core.SearchFilter
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.favorite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** The notification, headset buttons, Bluetooth and Android Auto, for the player in [PlayerHub]. */
class PlaybackService : MediaLibraryService() {
    private val app get() = App.app
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaLibrarySession? = null

    /** Lists Android Auto was shown: picking a song plays the one it was in. */
    private val shown = ConcurrentHashMap<String, List<Track>>()

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.SHOW_PLAYER, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaLibrarySession.Builder(this, app.player.exo, Callback()).setSessionActivity(open).build()
        scope.launch {
            combine(app.player.queue, app.store.state) { q, l -> q.current?.let { t -> l.favorites.any { it.id == t.id } } }.collect { liked ->
                session?.setMediaButtonPreferences(if (liked == null) ImmutableList.of() else ImmutableList.of(likeButton(liked)))
            }
        }
    }

    private fun likeButton(on: Boolean) = CommandButton.Builder(if (on) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
        .setDisplayName(getString(if (on) R.string.unlike else R.string.like)).setSessionCommand(LIKE).build()

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(base.inLanguage(App.app.settings.value.language))

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (app.settings.value.stopWithApp || !app.player.exo.playWhenReady) {
            app.player.pause()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        app.player.save()
        // The player stays: it's the app's, and the next service takes it over.
        session?.release()
        session = null
        super.onDestroy()
    }

    private fun folder(id: String, title: String, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(type).build()).build()

    private fun songs(parent: String, tracks: List<Track>): List<MediaItem> {
        shown[parent] = tracks
        return tracks.mapIndexed { i, t -> MediaItem.Builder().setMediaId("$parent|$i").setMediaMetadata(PlayerHub.metadata(t)).build() }
    }

    private suspend fun children(id: String): List<MediaItem> = when {
        id == ROOT -> listOfNotNull(
            folder("home", getString(R.string.tab_home)),
            folder("favorites", getString(R.string.favorites), MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder("recent", getString(R.string.recently_played), MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder("playlists", getString(R.string.playlists), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder("downloads", getString(R.string.tab_downloads), MediaMetadata.MEDIA_TYPE_PLAYLIST),
        )
        id == "home" -> app.music.home(null).shelves.flatMap { s ->
            s.cards.mapNotNull { c -> c.target.let { t -> if (t is Target.Playlist) folder("list:${t.id}", c.title, MediaMetadata.MEDIA_TYPE_PLAYLIST) else if (t is Target.Album) folder("album:${t.id}", c.title, MediaMetadata.MEDIA_TYPE_ALBUM) else null } }
        }.distinctBy { it.mediaId }.take(40)
        id == "favorites" -> songs(id, app.store.value.favorites)
        id == "recent" -> songs(id, app.store.value.plays.map { it.track }.take(100))
        id == "downloads" -> songs(id, app.downloads.done.value.map { it.track })
        id == "playlists" -> app.store.value.playlists.map { folder("list:${it.id}", it.name, MediaMetadata.MEDIA_TYPE_PLAYLIST) } +
            if (app.api.signedIn) app.music.savedPlaylists().mapNotNull { c -> (c.target as? Target.Playlist)?.let { folder("list:${it.id}", c.title, MediaMetadata.MEDIA_TYPE_PLAYLIST) } } else emptyList()
        id.startsWith("list:${LocalStore.PREFIX}") -> songs(id, app.store.value.playlists.firstOrNull { "list:${it.id}" == id }?.tracks.orEmpty())
        id.startsWith("list:") -> songs(id, app.music.playlist(id.removePrefix("list:")).tracks)
        id.startsWith("album:") -> songs(id, app.music.album(id.removePrefix("album:")).tracks)
        else -> emptyList()
    }

    /** What a controller asked for: a song in a list it was shown, or a voice search. */
    private suspend fun resolve(items: List<MediaItem>): Pair<List<Track>, Int> {
        val first = items.firstOrNull() ?: return emptyList<Track>() to 0
        first.requestMetadata.searchQuery?.let { q ->
            return if (q.isBlank()) app.store.queue.value.let { it.tracks to it.index } else app.music.search(q, SearchFilter.Songs).tracks.take(1) to 0
        }
        val parent = first.mediaId.substringBeforeLast('|')
        val i = first.mediaId.substringAfterLast('|').toIntOrNull()
        if (i != null) {
            if (!shown.containsKey(parent)) runCatching { children(parent) }
            shown[parent]?.let { return it to i }
        }
        return items.mapNotNull { m -> app.player.queue.value.entries.firstOrNull { it.track.id == m.mediaId }?.track } to 0
    }

    private fun items(tracks: List<Track>) = tracks.map { t ->
        // The player reads the song from the item's tag, which only items made in this process have.
        MediaItem.Builder().setMediaId(t.id).setUri(t.localUri?.let(android.net.Uri::parse) ?: SongUri.audio(t.id)).setTag(Entry(t)).setMediaMetadata(PlayerHub.metadata(t)).build()
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(LIKE).build())
                .build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (customCommand.customAction == LIKE.customAction) app.player.queue.value.current?.let { app.favorite(it, !app.store.isFavorite(it.id)) }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, getString(R.string.app_name)), params))

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            try {
                val all = children(parentId)
                LibraryResult.ofItemList(all.drop((page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()).take(pageSize), params)
            } catch (e: java.io.IOException) {
                LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_IO)
            }
        }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val t = resolve(listOf(MediaItem.Builder().setMediaId(mediaId).build())).let { (l, i) -> l.getOrNull(i) }
            if (t == null) LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_BAD_VALUE)
            else LibraryResult.ofItem(MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(PlayerHub.metadata(t)).build(), null)
        }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = scope.future {
            val found = runCatching { app.music.search(query, SearchFilter.Songs).tracks }.getOrDefault(emptyList())
            songs("search:$query", found)
            session.notifySearchResultChanged(browser, query, found.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(LibraryResult.ofItemList(songs("search:$query", shown["search:$query"].orEmpty()).drop(page * pageSize).take(pageSize), params))

        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> = scope.future {
            val (tracks, i) = resolve(mediaItems)
            items(listOfNotNull(tracks.getOrNull(i))).toMutableList()
        }

        override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val (tracks, i) = resolve(mediaItems)
            MediaSession.MediaItemsWithStartPosition(items(tracks), i, 0)
        }

        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val q = app.store.queue.value
            if (q.tracks.isEmpty()) return Futures.immediateFailedFuture(IllegalStateException("nothing to resume"))
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items(q.tracks), q.index, q.positionMs))
        }
    }

    private companion object {
        const val ROOT = "root"
        val LIKE = SessionCommand("com.wfsproject.wetubemusic.LIKE", Bundle.EMPTY)
    }
}
