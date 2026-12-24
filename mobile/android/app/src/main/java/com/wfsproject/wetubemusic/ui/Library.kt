package com.wfsproject.wetubemusic.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Card
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.YouTubeMusic
import com.wfsproject.wetubemusic.downloads.Stage
import java.text.NumberFormat

@Composable
private fun FolderRow(icon: ImageVector, title: String, detail: String, cover: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (cover != null) Cover(cover, Modifier.size(52.dp))
        else Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun songs(n: Int) = pluralStringResource(R.plurals.songs, n, n)

@Composable
fun LibraryScreen() {
    val app = App.app
    val session by app.api.session.collectAsState()
    val library by app.store.state.collectAsState()
    var part by rememberSaveable { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf(false) }
    val parts = listOf(R.string.playlists, R.string.favorites, R.string.history, R.string.on_this_device) + if (session != null) listOf(R.string.albums, R.string.artists) else emptyList()
    Column(Modifier.fillMaxSize()) {
        Chips(parts.map { stringResource(it) }, part.coerceAtMost(parts.lastIndex), { part = it }, Modifier.padding(vertical = 4.dp))
        when (parts.getOrElse(part) { R.string.playlists }) {
            R.string.playlists -> {
                val saved = if (session != null) rememberLoad("library:playlists") { app.music.savedPlaylists() } else null
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
                    if (session == null) item {
                        Row(Modifier.padding(16.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.sign_in_text), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { app.nav.open(Page.SignIn) }) { Text(stringResource(R.string.sign_in)) }
                        }
                    }
                    item { FolderRow(Icons.Rounded.BarChart, stringResource(R.string.stats), stringResource(R.string.stats_text)) { app.nav.open(Page.Stats) } }
                    item { SectionHeader(stringResource(R.string.on_this_device)) { TextButton(onClick = { naming = true }) { Icon(Icons.Rounded.Add, null); Text(stringResource(R.string.new_playlist)) } } }
                    if (library.playlists.isEmpty()) item { Text(stringResource(R.string.no_playlists), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(library.playlists, key = { it.id }) { p -> FolderRow(Icons.AutoMirrored.Rounded.PlaylistPlay, p.name, songs(p.tracks.size), p.tracks.firstOrNull()?.cover(160)) { app.nav.open(Target.Playlist(p.id), p.name) } }
                    if (saved != null) {
                        item { SectionHeader(stringResource(R.string.from_account)) { IconButton(onClick = saved::reload) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) } } }
                        item { FolderRow(Icons.Rounded.Favorite, stringResource(R.string.liked_music), "YouTube Music") { app.nav.open(Target.Playlist(YouTubeMusic.LIKED)) } }
                        item { FolderRow(Icons.Rounded.LibraryMusic, stringResource(R.string.library_songs), "YouTube Music") { app.nav.open(Page.Songs(Target.Playlist(YouTubeMusic.LIBRARY_SONGS), app.getString(R.string.library_songs))) } }
                        saved.value?.let { cards -> items(cards.filter { (it.target as? Target.Playlist)?.id != YouTubeMusic.LIKED }) { CardRow(it) } }
                        saved.error?.let { e -> item { Failure(e, saved::reload) } }
                        if (saved.value == null && saved.error == null) item { RowsSkeleton(4) }
                    }
                }
            }
            R.string.favorites -> TrackList(library.favorites, Icons.Rounded.Favorite, R.string.no_favorites, R.string.no_favorites_text)
            R.string.history -> {
                val remote = if (session != null) rememberLoad("history") { app.music.history() } else null
                var account by rememberSaveable { mutableStateOf(false) }
                Column {
                    if (remote != null) Chips(listOf(stringResource(R.string.on_this_device), stringResource(R.string.from_account)), if (account) 1 else 0, { account = it == 1; if (account) remote.reload() })
                    if (account && remote != null) Loaded(remote, { RowsSkeleton() }) { TrackList(it, Icons.Rounded.History, R.string.no_history, R.string.no_history_text) }
                    else TrackList(library.plays.map { it.track }, Icons.Rounded.History, R.string.no_history, R.string.no_history_text)
                }
            }
            R.string.on_this_device -> DeviceMusic()
            R.string.albums -> Cards(rememberLoad("library:albums") { app.music.savedAlbums() })
            else -> Cards(rememberLoad("library:artists") { app.music.savedArtists() })
        }
    }
    if (naming) NameDialog(stringResource(R.string.new_playlist), "", { naming = false }) { app.store.createPlaylist(it) }
}

@Composable
private fun Cards(load: Load<List<Card>>) = Loaded(load, { RowsSkeleton() }) { cards ->
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
        if (cards.isEmpty()) item { Empty(Icons.Rounded.LibraryMusic, stringResource(R.string.empty_library), stringResource(R.string.empty_library_text)) }
        items(cards) { CardRow(it) }
    }
}

private fun LazyListScope.playBar(tracks: List<Track>) = item {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(songs(tracks.size), Modifier.weight(1f).padding(start = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { App.app.player.shuffled(tracks) }) { Text(stringResource(R.string.shuffle)) }
        TextButton(onClick = { App.app.player.play(tracks) }) { Text(stringResource(R.string.play_all)) }
    }
}

@Composable
private fun TrackList(tracks: List<Track>, icon: ImageVector, title: Int, text: Int) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
        if (tracks.isEmpty()) item { Empty(icon, stringResource(title), stringResource(text)) }
        else playBar(tracks)
        itemsIndexed(tracks) { i, t -> TrackRow(t, { App.app.player.play(tracks, i) }) }
    }
}

@Composable
private fun DeviceMusic() {
    val app = App.app
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (!allowed) return Empty(Icons.Rounded.FolderOpen, stringResource(R.string.device_music), stringResource(R.string.device_music_text), action = stringResource(R.string.allow)) { ask.launch(permission) }
    Loaded(rememberLoad("device") { app.downloads.device() }, { RowsSkeleton() }) { TrackList(it, Icons.Rounded.FolderOpen, R.string.no_device_music, R.string.no_device_music_text) }
}

@Composable
fun StatsScreen() {
    val app = App.app
    val library by app.store.state.collectAsState()
    val top = remember(library.counts) { app.store.mostPlayed(50) }
    val artists = remember(library.counts) {
        library.plays.flatMap { p -> p.track.artists.map { it to (library.counts[p.track.id] ?: 1) } }.groupBy { it.first.name }.map { (_, l) -> l.first().first to l.sumOf { it.second } }.sortedByDescending { it.second }.take(10)
    }
    val number = NumberFormat.getInstance()
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.stats))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    listOf(
                        number.format(library.listenedSeconds / 60) to R.string.minutes_listened,
                        number.format(library.counts.values.sum()) to R.string.plays,
                        number.format(library.counts.size) to R.string.different_songs,
                    ).forEach { (v, l) ->
                        Column(Modifier.weight(1f)) {
                            Text(v, style = MaterialTheme.typography.headlineMedium)
                            Text(stringResource(l), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (library.plays.isEmpty()) item { Empty(Icons.Rounded.BarChart, stringResource(R.string.no_history), stringResource(R.string.no_history_text)) }
            if (artists.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.top_artists)) }
                val most = artists.first().second
                items(artists) { (a, n) ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = a.id != null) { app.nav.open(Page.Artist(a.id!!, a.name)) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.padding(top = 4.dp).fillMaxWidth(n.toFloat() / most).height(4.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                        }
                        Text(number.format(n), Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (top.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.most_played)) { TextButton(onClick = { app.player.play(top) }) { Text(stringResource(R.string.play_all)) } } }
                itemsIndexed(top) { i, t -> TrackRow(t, { app.player.play(top, i) }, number = i + 1) }
            }
        }
    }
}

@Composable
fun DownloadsScreen() {
    val app = App.app
    val queue by app.downloads.queue.collectAsState()
    val done by app.downloads.done.collectAsState()
    val settings by app.settings.state.collectAsState()
    LaunchedEffect(Unit) { app.downloads.prune() }
    val tracks = done.map { it.track }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
        if (queue.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.saving)) { TextButton(onClick = app.downloads::cancelAll) { Text(stringResource(R.string.cancel_all)) } } }
            items(queue, key = { it.track.id }) { d ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(d.track.cover(160), Modifier.size(48.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(d.track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (d.stage == Stage.Running) LinearProgressIndicator({ d.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            if (d.stage == Stage.Failed) Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(16.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.error)
                            Text(stringResource(if (d.stage == Stage.Failed) R.string.download_failed else if (d.stage == Stage.WaitingForWifi) R.string.waiting_wifi else R.string.waiting), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (d.stage == Stage.Failed) IconButton(onClick = { app.downloads.add(listOf(d.track)) }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.retry)) }
                    if (d.stage == Stage.WaitingForWifi) IconButton(onClick = app.downloads::start) { Icon(Icons.Rounded.Refresh, stringResource(R.string.retry)) }
                    IconButton(onClick = { app.downloads.cancel(d.track.id) }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                }
            }
        }
        if (done.isEmpty() && queue.isEmpty()) item { Empty(Icons.Rounded.Download, stringResource(R.string.no_downloads), stringResource(R.string.no_downloads_text)) }
        if (done.isNotEmpty()) {
            item { Text(stringResource(R.string.downloads_size, android.text.format.Formatter.formatShortFileSize(app, done.sumOf { it.size }), if (settings.wifiOnly) stringResource(R.string.wifi_only) else stringResource(R.string.any_network)), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            playBar(tracks)
            itemsIndexed(tracks) { i, t -> TrackRow(t, { app.player.play(tracks, i) }) }
        }
    }
}
