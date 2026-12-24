package com.wfsproject.wetubemusic.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.BuildConfig
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.change
import com.wfsproject.wetubemusic.core.Account
import com.wfsproject.wetubemusic.core.AppJson
import com.wfsproject.wetubemusic.core.Backup
import com.wfsproject.wetubemusic.core.Settings
import com.wfsproject.wetubemusic.core.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SwitchRow(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
}

@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (k, l) -> FilterChip(k == selected, { onSelect(k) }, { Text(l) }) } }
    }
}

@Composable
private fun Action(title: String, detail: String? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 10.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Text(stringResource(title), Modifier.padding(top = 26.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Column(content = content)
}

@Composable
fun SettingsScreen() {
    val app = App.app
    val s by app.settings.state.collectAsState()
    fun set(f: (Settings) -> Settings) = app.settings.update(f)
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.settings))
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("settings-page"), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = LocalBottomSpace.current)) {
                AccountSection()
                Section(R.string.appearance) {
                    Choice(stringResource(R.string.theme), listOf("dark" to stringResource(R.string.dark), "light" to stringResource(R.string.light), "system" to stringResource(R.string.follow_system)), s.theme) { v -> set { it.copy(theme = v) } }
                    Text(stringResource(R.string.accent), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val names = listOf(R.string.red, R.string.coral, R.string.pink, R.string.purple, R.string.blue, R.string.teal, R.string.green, R.string.amber)
                        Accents.forEachIndexed { i, c ->
                            val name = stringResource(names[i])
                            Box(Modifier.size(48.dp).clip(CircleShape).selectable(s.accent == c, role = Role.RadioButton) { set { it.copy(accent = c) } }.semantics { contentDescription = name }.padding(6.dp).background(Color(c), CircleShape).then(if (s.accent == c) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                                if (s.accent == c) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = onColor(Color(c)))
                            }
                        }
                    }
                    SwitchRow(stringResource(R.string.oled), stringResource(R.string.oled_text), s.oled) { v -> set { it.copy(oled = v) } }
                    SwitchRow(stringResource(R.string.high_contrast), null, s.highContrast) { v -> set { it.copy(highContrast = v) } }
                    SwitchRow(stringResource(R.string.cover_colors), stringResource(R.string.cover_colors_text), s.coverColors) { v -> set { it.copy(coverColors = v) } }
                    SwitchRow(stringResource(R.string.reduce_motion), null, s.reduceMotion) { v -> set { it.copy(reduceMotion = v) } }
                    Choice(stringResource(R.string.layout), listOf("auto" to stringResource(R.string.automatic), "phone" to stringResource(R.string.phone), "tablet" to stringResource(R.string.tablet)), s.layout) { v -> set { it.copy(layout = v) } }
                    Choice(stringResource(R.string.navigation), listOf("auto" to stringResource(R.string.automatic), "bottom" to stringResource(R.string.at_bottom), "rail" to stringResource(R.string.at_side)), s.navigation) { v -> set { it.copy(navigation = v) } }
                    Choice(stringResource(R.string.language), listOf("system" to stringResource(R.string.follow_system), "en" to "English", "in" to "Bahasa Indonesia"), s.language) { v -> set { it.copy(language = v) } }
                }
                Section(R.string.playback) {
                    Choice(stringResource(R.string.quality), listOf("high" to stringResource(R.string.quality_high), "low" to stringResource(R.string.quality_low)), s.quality) { v -> set { it.copy(quality = v) } }
                    SwitchRow(stringResource(R.string.normalize), stringResource(R.string.normalize_text), s.normalize) { v -> set { it.copy(normalize = v) } }
                    SwitchRow(stringResource(R.string.autoplay), stringResource(R.string.autoplay_text), s.autoplay) { v -> set { it.copy(autoplay = v) } }
                    SwitchRow(stringResource(R.string.skip_silence), null, s.skipSilence) { v -> set { it.copy(skipSilence = v) } }
                    SwitchRow(stringResource(R.string.sponsorblock), stringResource(R.string.sponsorblock_text), s.sponsorBlock) { v -> set { it.copy(sponsorBlock = v) } }
                    SwitchRow(stringResource(R.string.stop_with_app), null, s.stopWithApp) { v -> set { it.copy(stopWithApp = v) } }
                    LabeledSlider(stringResource(R.string.crossfade), s.crossfade.toFloat(), 0f..12f, if (s.crossfade == 0) stringResource(R.string.off) else stringResource(R.string.seconds, s.crossfade), 11) { v -> set { it.copy(crossfade = v.roundToInt()) } }
                    EqualizerControls(Modifier.padding(top = 12.dp))
                }
                Section(R.string.content) {
                    SwitchRow(stringResource(R.string.show_videos), null, s.showVideos) { v -> set { it.copy(showVideos = v) } }
                    SwitchRow(stringResource(R.string.hide_explicit), null, s.hideExplicit) { v -> set { it.copy(hideExplicit = v) } }
                    SwitchRow(stringResource(R.string.restricted_mode), stringResource(R.string.restricted_mode_text), s.restrictedMode) { v -> set { it.copy(restrictedMode = v) } }
                    CountryPicker(s) { v -> set { it.copy(country = v) } }
                }
                Section(R.string.lyrics) {
                    LabeledSlider(stringResource(R.string.text_size), s.lyricsSize.toFloat(), 16f..40f, "${s.lyricsSize}", 11) { v -> set { it.copy(lyricsSize = v.roundToInt()) } }
                    SwitchRow(stringResource(R.string.translate_lyrics), stringResource(R.string.translate_lyrics_text), s.lyricsTranslate) { v -> set { it.copy(lyricsTranslate = v) } }
                    SwitchRow(stringResource(R.string.keep_screen_on), stringResource(R.string.keep_screen_on_text), s.keepScreenOn) { v -> set { it.copy(keepScreenOn = v) } }
                }
                Section(R.string.storage) {
                    SwitchRow(stringResource(R.string.wifi_only_downloads), null, s.wifiOnly) { v -> set { it.copy(wifiOnly = v) } }
                    Choice(stringResource(R.string.cache_size), listOf("256", "512", "1024", "4096").map { it to if (it.toInt() < 1024) "$it MB" else "${it.toInt() / 1024} GB" }, s.cacheMb.toString()) { v -> set { it.copy(cacheMb = v.toInt()) } }
                    Text(stringResource(R.string.cache_size_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Action(stringResource(R.string.clear_cache)) {
                        app.scope.launch(Dispatchers.IO) { app.player.sources.clear() }
                        say(R.string.cleared)
                    }
                    BackupRows()
                }
                Section(R.string.privacy) {
                    SwitchRow(stringResource(R.string.keep_history), stringResource(R.string.keep_history_text), s.keepHistory) { v -> set { it.copy(keepHistory = v) } }
                    SwitchRow(stringResource(R.string.report_history), stringResource(R.string.report_history_text), s.reportHistory) { v -> set { it.copy(reportHistory = v) } }
                    var asking by remember { mutableStateOf(false) }
                    Action(stringResource(R.string.clear_history)) { asking = true }
                    if (asking) AlertDialog(
                        { asking = false }, title = { Text(stringResource(R.string.clear_history_ask)) }, text = { Text(stringResource(R.string.clear_history_text)) },
                        confirmButton = { TextButton(onClick = { asking = false; app.store.forgetPlays(); app.store.forgetSearch(null); say(R.string.cleared) }) { Text(stringResource(R.string.clear)) } },
                        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
                Section(R.string.scrobbling) { Scrobbling(s) }
                Section(R.string.about) { About(s) }
            }
        }
    }
}

@Composable
private fun AccountSection() {
    val app = App.app
    val session by app.api.session.collectAsState()
    Section(R.string.account) {
        if (session == null) {
            Text(stringResource(R.string.sign_in_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { app.nav.open(Page.SignIn) }, Modifier.padding(top = 10.dp)) { Text(stringResource(R.string.sign_in)) }
        } else {
            val account = rememberLoad("account") { app.music.account() ?: Account("", null) }.value
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(account?.photo, Modifier.size(44.dp), CircleShape)
                Text(account?.name?.ifEmpty { null } ?: stringResource(R.string.signed_in), Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { app.api.signOut(); Load.cache.evictAll() }) { Text(stringResource(R.string.sign_out)) }
            }
        }
    }
}

@Composable
private fun CountryPicker(s: Settings, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val locale = Locale(s.contentLanguage())
    Action(stringResource(R.string.country), if (s.country.isEmpty()) stringResource(R.string.follow_system) else Locale("", s.country).getDisplayCountry(locale)) { open = true }
    if (!open) return
    var find by remember { mutableStateOf("") }
    val all = remember(locale) { Locale.getISOCountries().map { it to Locale("", it).getDisplayCountry(locale) }.sortedBy { it.second } }
    AlertDialog(
        { open = false }, title = { Text(stringResource(R.string.country)) },
        text = {
            Column {
                OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.search)) })
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                    if (find.isBlank()) Action(stringResource(R.string.follow_system)) { open = false; onSelect("") }
                    all.filter { it.second.contains(find.trim(), true) }.forEach { (c, n) -> Action(n) { open = false; onSelect(c) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BackupRows() {
    val app = App.app
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.change(R.string.backup_saved) {
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(AppJson.encodeToString(Backup.serializer(), Backup(settings = app.settings.value, library = app.store.value)).toByteArray()) } }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.change(R.string.backup_restored) {
            val b = withContext(Dispatchers.IO) { AppJson.decodeFromString(Backup.serializer(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }) }
            app.settings.update { b.settings }
            app.store.file.update { b.library }
        }
    }
    Action(stringResource(R.string.back_up), stringResource(R.string.back_up_text)) { save.launch("wetube-music-backup.json") }
    Action(stringResource(R.string.restore), stringResource(R.string.restore_text)) { open.launch(arrayOf("application/json", "application/octet-stream")) }
}

@Composable
private fun Scrobbling(s: Settings) {
    val app = App.app
    val uri = LocalUriHandler.current
    val brainz by app.scrobbler.listenBrainz.collectAsState()
    val last by app.scrobbler.lastFm.collectAsState()
    var token by remember { mutableStateOf("") }
    SwitchRow(stringResource(R.string.scrobble), stringResource(R.string.scrobble_text), s.scrobble) { v -> app.settings.update { it.copy(scrobble = v) } }
    if (brainz != null) Action("ListenBrainz: $brainz", stringResource(R.string.tap_to_disconnect), app.scrobbler::disconnectListenBrainz)
    else {
        OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.listenbrainz_token)) }, singleLine = true)
        Row {
            TextButton(onClick = { app.change(R.string.connected) { app.scrobbler.connectListenBrainz(token) } }, enabled = token.isNotBlank()) { Text(stringResource(R.string.connect)) }
            TextButton(onClick = { uri.openUri("https://listenbrainz.org/settings/") }) { Text(stringResource(R.string.get_token)) }
        }
    }
    if (app.scrobbler.lastFmAvailable) {
        if (last != null) Action("Last.fm: $last", stringResource(R.string.tap_to_disconnect), app.scrobbler::disconnectLastFm)
        else Action(stringResource(R.string.connect_lastfm), stringResource(R.string.connect_lastfm_text)) { app.change(R.string.connected) { app.scrobbler.connectLastFm(uri::openUri) } }
    }
}

@Composable
private fun About(s: Settings) {
    val app = App.app
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var progress by remember { mutableFloatStateOf(-1f) }
    Text("WeTube Music ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.about_text), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow(stringResource(R.string.check_updates), stringResource(R.string.check_updates_text), s.checkUpdates) { v -> app.settings.update { it.copy(checkUpdates = v) } }
    val u = update
    if (u == null) Action(stringResource(R.string.check_now)) {
        app.change(null) { update = Updater.check(BuildConfig.VERSION_NAME); if (update == null) say(R.string.up_to_date) }
    } else {
        Text(stringResource(R.string.version_available, u.version), style = MaterialTheme.typography.titleMedium)
        if (progress >= 0) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
        else Button(onClick = {
            if (!context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                return@Button
            }
            progress = 0f
            app.change(null) {
                try {
                    val apk = Updater.download(u, app.cacheDir.resolve("updates")) { progress = it }
                    val file = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                } finally {
                    progress = -1f
                }
            }
        }) { Text(stringResource(R.string.download_install)) }
    }
    Action(stringResource(R.string.source_code), "github.com/wawan-wfs/WeTube-Music") { uri.openUri("https://github.com/wawan-wfs/WeTube-Music") }
    Action(stringResource(R.string.licenses), stringResource(R.string.licenses_text)) { uri.openUri("https://github.com/wawan-wfs/WeTube-Music/blob/main/NOTICE.md") }
}
