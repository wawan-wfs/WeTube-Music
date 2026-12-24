package com.wfsproject.wetubemusic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.change
import com.wfsproject.wetubemusic.core.Links
import com.wfsproject.wetubemusic.core.LocalStore
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.favorite
import com.wfsproject.wetubemusic.player.Effects
import com.wfsproject.wetubemusic.player.Sleep
import com.wfsproject.wetubemusic.share
import java.util.Locale
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun Sheets() {
    val nav = App.app.nav
    val s = nav.sheet ?: return
    ModalBottomSheet({ nav.sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            when (s) {
                is Sheet.Song -> SongSheet(s)
                is Sheet.AddTo -> AddToSheet(s.tracks)
                Sheet.SleepTimer -> SleepSheet()
                Sheet.Speed -> SpeedSheet()
                Sheet.Equalizer -> EqualizerControls(Modifier.padding(horizontal = 20.dp))
                Sheet.LyricsTools -> LyricsTools()
            }
        }
    }
}

@Composable
fun SheetRow(icon: ImageVector, text: String, detail: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SheetTitle(text: String) = Text(text, Modifier.padding(horizontal = 22.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)

@Composable
private fun SongSheet(s: Sheet.Song) {
    val app = App.app
    val nav = app.nav
    val t = s.track
    val context = LocalContext.current
    val library by app.store.state.collectAsState()
    val saved by app.downloads.done.collectAsState()
    val sleep by app.player.sleep.collectAsState()
    val liked = library.favorites.any { it.id == t.id }
    fun close(f: () -> Unit) {
        nav.sheet = null
        f()
    }
    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.cover(160), Modifier.size(54.dp))
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(t.artistLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    SheetRow(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(R.string.play_next)) { close { app.player.playNext(listOf(t)); say(R.string.plays_next) } }
    SheetRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.add_to_queue)) { close { app.player.enqueue(listOf(t)); say(R.string.added_to_queue) } }
    if (!t.isLocal) SheetRow(Icons.Rounded.Radio, stringResource(R.string.start_radio)) { close { app.player.playRadio(t) } }
    SheetRow(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, stringResource(if (liked) R.string.unlike else R.string.like)) { close { app.favorite(t, !liked) } }
    SheetRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.add_to_playlist)) { nav.sheet = Sheet.AddTo(listOf(t)) }
    if (!t.isLocal) {
        val file = saved.firstOrNull { it.track.id == t.id }
        if (file == null) SheetRow(Icons.Rounded.Download, stringResource(R.string.download)) { close { app.downloads.add(listOf(t)); say(R.string.added_to_downloads) } }
        else SheetRow(Icons.Rounded.DownloadDone, stringResource(R.string.delete_download)) { close { app.downloads.delete(file) } }
    }
    t.artists.filter { it.id != null }.forEach { a -> SheetRow(Icons.Rounded.Person, stringResource(R.string.go_to_artist, a.name)) { nav.open(Page.Artist(a.id!!, a.name)) } }
    t.album?.id?.let { id -> SheetRow(Icons.Rounded.Album, stringResource(R.string.go_to_album)) { nav.open(Target.Album(id), t.album.name) } }
    if (!t.isLocal) SheetRow(Icons.Rounded.Share, stringResource(R.string.share)) { close { context.share(Links.song(t.id)) } }
    if (s.uid != null) SheetRow(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.remove_from_queue)) { close { app.player.remove(s.uid) } }
    if (s.list != null) SheetRow(Icons.Rounded.DeleteOutline, stringResource(R.string.remove_from_playlist)) {
        close {
            if (s.list.startsWith(LocalStore.PREFIX)) app.store.remove(s.list, t.id)
            else app.change(R.string.removed_from_playlist) {
                app.music.removeFromPlaylist(s.list, t)
                Load.cache.evictAll()
            }
        }
    }
    if (nav.player) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SheetRow(Icons.Rounded.Timer, stringResource(R.string.sleep_timer), sleep?.let { stringResource(R.string.on) }) { nav.sheet = Sheet.SleepTimer }
        SheetRow(Icons.Rounded.Speed, stringResource(R.string.speed_pitch)) { nav.sheet = Sheet.Speed }
        SheetRow(Icons.Rounded.GraphicEq, stringResource(R.string.equalizer)) { nav.sheet = Sheet.Equalizer }
        val loop by app.player.loop.collectAsState()
        SheetRow(Icons.Rounded.Repeat, stringResource(if (loop == null) R.string.loop_start else if (loop?.to == null) R.string.loop_end else R.string.loop_clear)) { close(app.player::cycleLoop) }
    }
}

@Composable
private fun AddToSheet(tracks: List<Track>) {
    val app = App.app
    val nav = app.nav
    val library by app.store.state.collectAsState()
    val session by app.api.session.collectAsState()
    var naming by remember { mutableStateOf<Boolean?>(null) }
    SheetTitle(stringResource(R.string.add_to_playlist))
    val online = tracks.filter { !it.isLocal }.map { it.id }
    if (session != null) SheetRow(Icons.Rounded.Add, stringResource(R.string.new_account_playlist)) { naming = true }
    SheetRow(Icons.Rounded.Add, stringResource(R.string.new_device_playlist)) { naming = false }
    library.playlists.forEach { p ->
        SheetRow(Icons.AutoMirrored.Rounded.PlaylistPlay, p.name, p.tracks.size.toString()) {
            app.store.add(p.id, tracks)
            nav.sheet = null
            say(R.string.added_to, p.name)
        }
    }
    if (session != null && online.isNotEmpty()) {
        val load = rememberLoad("library:playlists") { app.music.savedPlaylists() }
        load.value?.forEach { c ->
            val id = (c.target as? Target.Playlist)?.id ?: return@forEach
            if (id == "LM" || id.startsWith("RD") || id == "SE") return@forEach
            SheetRow(Icons.AutoMirrored.Rounded.PlaylistPlay, c.title) {
                nav.sheet = null
                app.change(null) {
                    app.music.addToPlaylist(id, online)
                    Load.cache.remove(Page.Songs(Target.Playlist(id)).key)
                    say(R.string.added_to, c.title)
                }
            }
        }
    }
    naming?.let { account ->
        NameDialog(stringResource(R.string.new_playlist), "", { naming = null }) { name ->
            nav.sheet = null
            if (account) app.change(null) {
                app.music.createPlaylist(name, online)
                Load.cache.remove("library:playlists")
                say(R.string.added_to, name)
            } else {
                app.store.createPlaylist(name, tracks)
                say(R.string.added_to, name)
            }
        }
    }
}

@Composable
private fun SleepSheet() {
    val app = App.app
    val sleep by app.player.sleep.collectAsState()
    fun set(s: Sleep?) {
        app.player.setSleep(s)
        app.nav.sheet = null
    }
    SheetTitle(stringResource(R.string.sleep_timer))
    (sleep as? Sleep.At)?.let { s -> Text(stringResource(R.string.minutes_left, ((s.time - System.currentTimeMillis()) / 60_000 + 1).toInt()), Modifier.padding(horizontal = 22.dp), color = MaterialTheme.colorScheme.primary) }
    FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(5, 10, 15, 30, 45, 60, 90, 120).forEach { m -> FilterChip(false, { set(Sleep.At(System.currentTimeMillis() + m * 60_000L)) }, { Text(stringResource(R.string.minutes, m)) }) }
        FilterChip(sleep == Sleep.EndOfSong, { set(Sleep.EndOfSong) }, { Text(stringResource(R.string.end_of_song)) })
    }
    if (sleep != null) TextButton(onClick = { set(null) }, Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.turn_off)) }
}

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, steps: Int = 0, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value, onChange, Modifier.semantics { contentDescription = "$label, $text" }, valueRange = range, steps = steps)
    }
}

@Composable
private fun SpeedSheet() {
    val app = App.app
    val p by app.player.speed.collectAsState()
    SheetTitle(stringResource(R.string.speed_pitch))
    Column(Modifier.padding(horizontal = 22.dp)) {
        LabeledSlider(stringResource(R.string.speed), p.speed, 0.5f..2f, "%.2f×".format(Locale.getDefault(), p.speed), 29) { app.player.setSpeed((it * 20).roundToInt() / 20f, p.pitch) }
        val semitones = (12 * log2(p.pitch)).roundToInt()
        LabeledSlider(stringResource(R.string.pitch), semitones.toFloat(), -12f..12f, stringResource(R.string.semitones, if (semitones > 0) "+$semitones" else "$semitones"), 23) { app.player.setSpeed(p.speed, 2f.pow(it.roundToInt() / 12f)) }
        TextButton(onClick = { app.player.setSpeed(1f, 1f) }) { Text(stringResource(R.string.reset)) }
    }
}

@Composable
fun EqualizerControls(modifier: Modifier = Modifier) {
    val app = App.app
    val s by app.settings.state.collectAsState()
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.equalizer), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            val label = stringResource(R.string.equalizer)
            Switch(s.equalizer, { on -> app.settings.update { it.copy(equalizer = on) } }, Modifier.semantics { contentDescription = label })
        }
        if (!app.player.effects.available) Text(stringResource(R.string.no_equalizer), color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val names = listOf(R.string.eq_flat, R.string.eq_bass, R.string.eq_vocal, R.string.eq_treble, R.string.eq_rock, R.string.eq_pop, R.string.eq_dance, R.string.eq_acoustic)
            Effects.PRESETS.values.forEachIndexed { i, bands -> FilterChip(s.equalizer && s.bands == bands, { app.settings.update { it.copy(equalizer = true, bands = bands) } }, { Text(stringResource(names[i])) }) }
        }
        Effects.FREQUENCIES.forEachIndexed { i, hz ->
            val v = s.bands.getOrElse(i) { 0 }
            LabeledSlider(if (hz >= 1000) "%.1f kHz".format(Locale.getDefault(), hz / 1000f) else "$hz Hz", v.toFloat(), -12f..12f, "%+d dB".format(Locale.getDefault(), v), 23) { x ->
                app.settings.update { it.copy(equalizer = true, bands = List(5) { b -> if (b == i) x.roundToInt() else it.bands.getOrElse(b) { 0 } }) }
            }
        }
        LabeledSlider(stringResource(R.string.bass_boost), s.bass.toFloat(), 0f..100f, "${s.bass}%") { x -> app.settings.update { it.copy(equalizer = true, bass = x.roundToInt()) } }
        LabeledSlider(stringResource(R.string.loudness), s.loudness.toFloat(), 0f..12f, "+${s.loudness} dB", 11) { x -> app.settings.update { it.copy(equalizer = true, loudness = x.roundToInt()) } }
        Text(stringResource(R.string.vocals), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("off" to R.string.vocals_off, "soft" to R.string.vocals_soft, "remove" to R.string.vocals_remove).forEach { (k, l) -> FilterChip(s.vocals == k, { app.settings.update { it.copy(vocals = k) } }, { Text(stringResource(l)) }) }
        }
    }
}
