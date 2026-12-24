package com.wfsproject.wetubemusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.change
import com.wfsproject.wetubemusic.collection
import com.wfsproject.wetubemusic.core.Collection
import com.wfsproject.wetubemusic.core.Links
import com.wfsproject.wetubemusic.core.LocalStore
import com.wfsproject.wetubemusic.core.Shelf
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.YouTubeMusic
import com.wfsproject.wetubemusic.core.sized
import com.wfsproject.wetubemusic.share
import kotlinx.coroutines.launch

@Composable
fun SongsScreen(p: Page.Songs) {
    val app = App.app
    val id = (p.target as? Target.Playlist)?.id
    val local = id?.startsWith(LocalStore.PREFIX) == true
    val library by app.store.state.collectAsState()
    // A playlist on the device changes under the page: its load is keyed by what it holds.
    val version = if (local) library.playlists.firstOrNull { it.id == id }.let { "${it?.name}${it?.tracks?.size}" } else ""
    val load = rememberLoad(p.key + version) { app.collection(p.target) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var find by rememberSaveable { mutableStateOf("") }
    val wide = LocalTablet.current

    Column(Modifier.fillMaxSize()) {
        PageBar(if (wide) "" else load.value?.title ?: p.title) {
            IconButton(onClick = { finding = !finding; find = "" }) { Icon(Icons.Rounded.Search, stringResource(R.string.find_in_list)) }
            load.value?.let { ListMenu(p.target, it, load) }
        }
        if (finding) OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), placeholder = { Text(stringResource(R.string.find_in_list)) }, singleLine = true)
        Loaded(load, { RowsSkeleton() }) { c ->
            val list = rememberLazyListState()
            val atEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 8 } }
            LaunchedEffect(atEnd, c.continuation) {
                if (atEnd && c.continuation != null) runCatching { app.music.playlistMore(c.continuation) }.onSuccess { (t, next) -> load.set(c.copy(tracks = c.tracks + t, continuation = next)) }
            }
            val shown = c.tracks.withIndex().filter { find.isBlank() || it.value.title.contains(find, true) || it.value.artistLine.contains(find, true) }
            val owned = id?.takeIf { c.owned || local }
            val rows: @Composable (Modifier, Boolean) -> Unit = { m, header ->
                LazyColumn(m, list, PaddingValues(bottom = LocalBottomSpace.current)) {
                    if (header && find.isBlank()) item(key = "header") { ListHeader(p, c, 208.dp) }
                    itemsIndexed(shown) { _, (i, t) ->
                        TrackRow(t, { app.player.play(c.tracks, i); more(app, c) }, number = if (c.isAlbum) i + 1 else null, list = owned)
                    }
                    if (c.continuation != null) item(key = "more") { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                    if (c.tracks.isEmpty()) item { Empty(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.empty_list), stringResource(R.string.empty_list_text)) }
                }
            }
            if (wide) Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current)) { ListHeader(p, c, 248.dp) }
                rows(Modifier.weight(1f).fillMaxHeight(), false)
            } else rows(Modifier.fillMaxSize(), true)
        }
    }
}

/** Queues the rest of a list whose later pages aren't read yet. */
private fun more(app: App, c: Collection) {
    if (c.continuation == null) return
    app.scope.launch {
        val all = runCatching { app.music.allTracks(c) }.getOrNull() ?: return@launch
        if (app.player.queue.value.entries.any { it.track.id == c.tracks.last().id }) app.player.enqueue(all.drop(c.tracks.size))
    }
}

@Composable
private fun ListHeader(p: Page.Songs, c: Collection, cover: Dp) {
    val app = App.app
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(c.thumbs.sized(544) ?: p.cover, Modifier.size(cover), RoundedCornerShape(14.dp), Icons.AutoMirrored.Rounded.PlaylistPlay)
        Spacer(Modifier.height(16.dp))
        Text(c.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (c.artists.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.Center) {
            c.artists.forEach { a -> TextButton(onClick = { a.id?.let { app.nav.open(Page.Artist(it, a.name)) } }, enabled = a.id != null) { Text(a.name) } }
        }
        val count = pluralStringResource(R.plurals.songs, c.tracks.size, c.tracks.size) + if (c.continuation != null) "+" else ""
        Text(listOfNotNull(c.subtitle.ifEmpty { null }, count.takeIf { !c.subtitle.any(Char::isDigit) || !c.isAlbum }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { app.player.play(c.tracks); more(app, c) }, Modifier.height(48.dp).weight(1f, false).widthIn(min = 132.dp), enabled = c.tracks.isNotEmpty()) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play), maxLines = 1)
            }
            FilledTonalButton(onClick = { app.player.shuffled(c.tracks); more(app, c) }, Modifier.height(48.dp).weight(1f, false).widthIn(min = 132.dp), enabled = c.tracks.isNotEmpty()) {
                Icon(Icons.Rounded.Shuffle, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.shuffle), maxLines = 1)
            }
        }
        if (!c.description.isNullOrBlank()) Description(c.description)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Description(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text(text, Modifier.padding(top = 14.dp).clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ListMenu(target: Target, c: Collection, load: Load<Collection>) {
    val app = App.app
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val session by app.api.session.collectAsState()
    var saved by remember { mutableStateOf(false) }
    val local = c.id.startsWith(LocalStore.PREFIX)
    val fixed = c.id == YouTubeMusic.LIKED || c.id == YouTubeMusic.LIBRARY_SONGS

    /** Every song, reading the rest of a long list first. */
    fun all(f: (List<Track>) -> Unit) {
        open = false
        app.scope.launch { f(runCatching { app.music.allTracks(c) }.getOrDefault(c.tracks)) }
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options)) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.download_all)) }, { all { app.downloads.add(it); say(R.string.added_to_downloads) } }, leadingIcon = { Icon(Icons.Rounded.Download, null) })
            DropdownMenuItem({ Text(stringResource(R.string.play_next)) }, { all { app.player.playNext(it); say(R.string.added_to_queue) } }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) })
            DropdownMenuItem({ Text(stringResource(R.string.add_to_queue)) }, { all { app.player.enqueue(it); say(R.string.added_to_queue) } }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) })
            DropdownMenuItem({ Text(stringResource(R.string.add_to_playlist)) }, { all { app.nav.sheet = Sheet.AddTo(it) } }, leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, null) })
            if (c.mix != null) DropdownMenuItem({ Text(stringResource(R.string.start_radio)) }, {
                open = false
                app.change(null) { app.player.play(app.music.radio(null, c.mix)) }
            }, leadingIcon = { Icon(Icons.Rounded.Radio, null) })
            if (c.saveId != null && session != null && !c.owned && !fixed) DropdownMenuItem({ Text(stringResource(if (saved) R.string.remove_from_library else R.string.save_to_library)) }, {
                open = false
                val on = !saved
                saved = on
                app.change(if (on) R.string.saved_to_library else R.string.removed_from_library) { app.music.saveCollection(c.saveId, on) }
            }, leadingIcon = { Icon(if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, null) })
            Links.of(target)?.let { url -> DropdownMenuItem({ Text(stringResource(R.string.share)) }, { open = false; context.share(url) }, leadingIcon = { Icon(Icons.Rounded.Share, null) }) }
            if ((c.owned || local) && !fixed) {
                DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { open = false; renaming = true }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                DropdownMenuItem({ Text(stringResource(R.string.delete_playlist)) }, { open = false; deleting = true }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) })
            }
        }
    }
    if (renaming) NameDialog(stringResource(R.string.rename), c.title, { renaming = false }) { name ->
        if (local) app.store.rename(c.id, name) else app.change(null) {
            app.music.renamePlaylist(c.id, name)
            load.set(c.copy(title = name))
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.delete_playlist_ask, c.title)) },
        text = { Text(stringResource(R.string.delete_playlist_text)) },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                app.nav.back()
                if (local) app.store.delete(c.id) else app.change(R.string.playlist_deleted) {
                    app.music.deletePlaylist(c.id)
                    Load.cache.remove("library:playlists")
                }
            }) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun NameDialog(title: String, initial: String, dismiss: () -> Unit, done: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(150) }, singleLine = true, label = { Text(stringResource(R.string.name)) }) },
        confirmButton = { TextButton(onClick = { dismiss(); done(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ArtistScreen(p: Page.Artist) {
    val app = App.app
    val context = LocalContext.current
    val session by app.api.session.collectAsState()
    val load = rememberLoad(p.key + (session != null)) { app.music.artist(p.id) }
    Column(Modifier.fillMaxSize()) {
        PageBar(load.value?.name ?: p.name) {
            IconButton(onClick = { Links.of(Target.Artist(p.id))?.let { context.share(it) } }) { Icon(Icons.Rounded.Share, stringResource(R.string.share)) }
        }
        Loaded(load) { a ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(a.thumbs.sized(544), Modifier.size(if (LocalTablet.current) 200.dp else 156.dp), CircleShape)
                        Spacer(Modifier.height(14.dp))
                        Text(a.name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                        a.subscribers?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Spacer(Modifier.height(14.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (a.top.isNotEmpty()) Button(onClick = { app.player.shuffled(a.top) }, Modifier.height(48.dp)) {
                                Icon(Icons.Rounded.Shuffle, null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.shuffle))
                            }
                            if (a.mix != null) FilledTonalButton(onClick = { app.change(null) { app.player.play(app.music.radio(null, a.mix)) } }, Modifier.height(48.dp)) {
                                Icon(Icons.Rounded.Radio, null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.radio))
                            }
                            if (a.channelId != null && session != null) FilledTonalButton(onClick = {
                                val on = !a.subscribed
                                load.set(a.copy(subscribed = on))
                                app.change(null) { app.music.setSubscribed(a.channelId, on) }
                            }, Modifier.height(48.dp)) { Text(stringResource(if (a.subscribed) R.string.subscribed else R.string.subscribe)) }
                        }
                        if (!a.description.isNullOrBlank()) Description(a.description)
                    }
                }
                if (a.top.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.top_songs)) { a.topPlaylist?.let { id -> TextButton(onClick = { app.nav.open(Page.Songs(Target.Playlist(id), a.name)) }) { Text(stringResource(R.string.more)) } } } }
                    itemsIndexed(a.top) { i, t -> TrackRow(t, { app.player.play(a.top, i) }) }
                }
                itemsIndexed(a.shelves) { _, s: Shelf -> ShelfView(s) }
            }
        }
    }
}
