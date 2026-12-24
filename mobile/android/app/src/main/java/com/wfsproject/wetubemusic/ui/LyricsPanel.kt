package com.wfsproject.wetubemusic.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.LyricLine
import com.wfsproject.wetubemusic.core.Lyrics
import com.wfsproject.wetubemusic.core.LyricsParser
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.share
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Lyrics that were changed by hand are read again. */
private var version by mutableIntStateOf(0)

private val none = Lyrics(emptyList(), false, "")

@Composable
fun LyricsPanel(t: Track) {
    val app = App.app
    val load = rememberLoad("lyrics:${t.id}:$version") { app.lyrics.find(t) ?: none }
    Loaded(load, { RowsSkeleton(5) }) { l ->
        if (l.lines.isEmpty()) Empty(Icons.Rounded.Lyrics, stringResource(R.string.no_lyrics), stringResource(R.string.no_lyrics_text), action = stringResource(R.string.lyrics_options)) { app.nav.sheet = Sheet.LyricsTools }
        else LyricsList(t, l)
    }
}

@Composable
private fun LyricsList(t: Track, l: Lyrics) {
    val app = App.app
    val settings by app.settings.state.collectAsState()
    val library by app.store.state.collectAsState()
    val playing by app.player.playing.collectAsState()
    val offset = library.lyricOffsets[t.id] ?: 0
    val words = l.synced && l.lines.any { it.words.isNotEmpty() }
    val pos = rememberPosition(if (words) 50 else 150) + offset
    val at = l.lineAt(pos)
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var touched by remember { mutableLongStateOf(0L) }
    val still = LocalReduceMotion.current
    val lang = settings.contentLanguage()
    var translated by remember(t.id, lang) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(settings.lyricsTranslate, t.id, lang) {
        if (settings.lyricsTranslate && translated == null) translated = runCatching { app.lyrics.translate(l.lines.map { it.text }, lang) }.getOrNull()
    }
    LaunchedEffect(dragged) { if (dragged) touched = Long.MAX_VALUE else if (touched == Long.MAX_VALUE) touched = System.currentTimeMillis() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val middle = with(LocalDensity.current) { (maxHeight * 0.36f).toPx() }.roundToInt()
        LaunchedEffect(at, playing) {
            if (at < 0) return@LaunchedEffect
            // Someone reading ahead isn't pulled back right away.
            val wait = 3500 - (System.currentTimeMillis() - touched)
            if (touched == Long.MAX_VALUE) return@LaunchedEffect
            if (wait > 0) delay(wait)
            if (still) list.scrollToItem(at, -middle) else list.animateScrollToItem(at, -middle)
        }
        LazyColumn(Modifier.fillMaxSize().testTag("lyrics"), list, PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (l.synced) maxHeight * 0.5f else 24.dp)) {
            itemsIndexed(l.lines) { i, line -> Line(line, i, at, pos, l.synced, settings.lyricsSize, translated?.getOrNull(i).takeIf { settings.lyricsTranslate }) { app.player.seek((line.start - offset).coerceAtLeast(0)); app.room.moved() } }
            item { Text(stringResource(R.string.lyrics_from, l.source), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(Modifier.align(Alignment.TopEnd)) {
            IconButton(onClick = { app.settings.update { it.copy(lyricsTranslate = !it.lyricsTranslate) } }) { Icon(Icons.Rounded.Translate, stringResource(R.string.translate_lyrics), tint = if (settings.lyricsTranslate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = { app.nav.sheet = Sheet.LyricsTools }) { Icon(Icons.Rounded.Tune, stringResource(R.string.lyrics_options), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Line(line: LyricLine, i: Int, at: Int, pos: Long, synced: Boolean, size: Int, translation: String?, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    val dim = ink.copy(alpha = 0.5f)
    val current = i == at
    val color by animateColorAsState(if (!synced || current) ink else if (i < at) ink.copy(alpha = 0.6f) else dim, tween(200), label = "line")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = synced, onClick = onClick).padding(vertical = if (synced) 9.dp else 3.dp, horizontal = 4.dp).padding(end = if (i == 0) 96.dp else 0.dp)) {
        val text = if (current && line.words.isNotEmpty()) buildAnnotatedString {
            line.words.forEach { w ->
                // Each word lights up over the time it's sung.
                val sung = ((pos - w.start).toFloat() / (w.end - w.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                withStyle(SpanStyle(color = lerp(dim, ink, sung))) { append(w.text) }
            }
        } else buildAnnotatedString { append(line.text.ifEmpty { "♪" }) }
        Text(text, fontSize = (if (synced) size else size - 6).sp, lineHeight = ((if (synced) size else size - 6) * 1.32f).sp, fontWeight = if (synced) FontWeight.Bold else FontWeight.Medium, color = color)
        line.background?.let { Text(it, fontSize = (size * 0.68f).sp, fontWeight = FontWeight.SemiBold, color = color.copy(alpha = color.alpha * 0.8f)) }
        if (!translation.isNullOrEmpty() && !translation.equals(line.text, true)) Text(translation, fontSize = (size * 0.64f).sp, lineHeight = (size * 0.9f).sp, color = color.copy(alpha = color.alpha * 0.85f))
    }
}

@Composable
fun LyricsTools() {
    val app = App.app
    val context = LocalContext.current
    val q by app.player.queue.collectAsState()
    val t = q.current ?: return
    val settings by app.settings.state.collectAsState()
    val library by app.store.state.collectAsState()
    val offset = library.lyricOffsets[t.id] ?: 0
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val text = uri?.let { runCatching { context.contentResolver.openInputStream(it)!!.use { s -> s.readBytes().take(1 shl 20).toByteArray().decodeToString() } }.getOrNull() }
        val l = text?.let { LyricsParser.any(it.removePrefix("\uFEFF"), app.getString(R.string.your_file)) }
        if (l != null) {
            app.lyrics.keep(t.id, l)
            version++
            app.nav.sheet = null
        } else if (uri != null) say(R.string.unreadable_file)
    }
    SheetTitle(stringResource(R.string.lyrics_options))
    Column(Modifier.padding(horizontal = 22.dp)) {
        LabeledSlider(stringResource(R.string.text_size), settings.lyricsSize.toFloat(), 16f..40f, "${settings.lyricsSize}", 11) { x -> app.settings.update { it.copy(lyricsSize = x.roundToInt()) } }
        LabeledSlider(stringResource(R.string.lyrics_timing), offset / 1000f, -5f..5f, "%+.1f s".format(java.util.Locale.getDefault(), offset / 1000f), 49) { x -> app.store.setLyricOffset(t.id, (x * 5).roundToInt() * 200) }
    }
    SheetRow(Icons.Rounded.FileOpen, stringResource(R.string.open_lyrics_file)) { pick.launch(arrayOf("*/*")) }
    SheetRow(Icons.Rounded.Refresh, stringResource(R.string.search_lyrics_again)) {
        app.lyrics.forget(t.id)
        version++
        app.nav.sheet = null
    }
    SheetRow(Icons.Rounded.Share, stringResource(R.string.share_lyrics)) {
        app.lyrics.cached(t.id)?.let { l -> context.share("${t.title} – ${t.artistLine}\n\n" + l.lines.joinToString("\n") { it.text }) }
        app.nav.sheet = null
    }
    Spacer(Modifier.height(4.dp))
}
