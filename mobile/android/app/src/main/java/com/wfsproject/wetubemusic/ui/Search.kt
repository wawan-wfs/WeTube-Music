package com.wfsproject.wetubemusic.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Card
import com.wfsproject.wetubemusic.core.Links
import com.wfsproject.wetubemusic.core.SearchFilter
import com.wfsproject.wetubemusic.core.Shelf
import com.wfsproject.wetubemusic.core.Suggestion
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.sized
import com.wfsproject.wetubemusic.open
import kotlinx.coroutines.delay

private val Filters = listOf(
    null to R.string.all, SearchFilter.Songs to R.string.songs, SearchFilter.Videos to R.string.videos, SearchFilter.Albums to R.string.albums,
    SearchFilter.Artists to R.string.artists, SearchFilter.Playlists to R.string.featured_playlists, SearchFilter.Community to R.string.community_playlists,
    SearchFilter.Podcasts to R.string.podcasts, SearchFilter.Episodes to R.string.episodes,
)

@Composable
fun SearchScreen(p: Page.Search) {
    val app = App.app
    val nav = app.nav
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(p.query, TextRange(p.query.length))) }
    var query by rememberSaveable { mutableStateOf(p.query) }
    var editing by rememberSaveable { mutableStateOf(p.query.isEmpty()) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val library by app.store.state.collectAsState()

    fun search(q: String) {
        if (q.isBlank()) return
        // A pasted link opens what it links to.
        Links.parse(q)?.let { return app.open(it) }
        text = TextFieldValue(q, TextRange(q.length))
        query = q.trim()
        editing = false
        focusManager.clearFocus()
        if (app.settings.value.keepHistory) app.store.searched(q.trim())
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(::search)
    }
    val speak = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM) }
    val canSpeak = remember { speak.resolveActivity(context.packageManager) != null }

    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            TextField(
                text, { text = it; editing = true }, Modifier.weight(1f).focusRequester(focus).testTag("search-field"),
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (text.text.isNotEmpty()) IconButton(onClick = { text = TextFieldValue(); editing = true; focus.requestFocus() }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear)) }
                    else if (canSpeak) IconButton(onClick = { runCatching { voice.launch(speak) } }) { Icon(Icons.Rounded.Mic, stringResource(R.string.voice_search)) }
                },
                singleLine = true, shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search(text.text) }),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        if (editing) Suggestions(text.text, library.searches, ::search) { text = TextFieldValue(it, TextRange(it.length)) }
        else {
            Chips(Filters.map { stringResource(it.second) }, filter, { filter = it })
            val f = Filters[filter].first
            if (f == null) AllResults(query, ::search) else FilteredResults(query, f)
        }
    }
}

@Composable
private fun Suggestions(text: String, past: List<String>, search: (String) -> Unit, fill: (String) -> Unit) {
    val app = App.app
    var found by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    LaunchedEffect(text) {
        if (text.isBlank()) {
            found = emptyList()
            return@LaunchedEffect
        }
        delay(180)
        runCatching { app.music.suggestions(text) }.onSuccess { found = it }
    }
    val mine = past.filter { it.contains(text.trim(), true) }.take(if (text.isBlank()) 30 else 4)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
        if (text.isBlank() && past.isNotEmpty()) item { SectionHeader(stringResource(R.string.recent_searches)) { TextButton(onClick = { app.store.forgetSearch(null) }) { Text(stringResource(R.string.clear_all)) } } }
        items(mine) { s -> SuggestionRow(s, true, search, { app.store.forgetSearch(s) }, stringResource(R.string.remove)) }
        items(found.filter { f -> mine.none { it.equals(f.text, true) } }) { s -> SuggestionRow(s.text, s.past, search, { fill(s.text) }, null) }
    }
}

@Composable
private fun SuggestionRow(text: String, past: Boolean, search: (String) -> Unit, action: () -> Unit, remove: String?) {
    Row(Modifier.fillMaxWidth().clickable { search(text) }.heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (past) Icons.Rounded.History else Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, Modifier.weight(1f).padding(horizontal = 18.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = action) { Icon(if (remove != null) Icons.Rounded.Close else Icons.Rounded.NorthWest, remove ?: stringResource(R.string.use_suggestion), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** An album, playlist or artist as a row. */
@Composable
fun CardRow(c: Card, trailing: @Composable () -> Unit = {}) {
    val song = c.target as? Target.Song
    if (song != null) return TrackRow(song.track, { App.app.player.playRadio(song.track) })
    val url = c.thumbs.sized(160)
    Row(Modifier.fillMaxWidth().clickable { App.app.nav.open(c.target, c.title, c.thumbs.sized(544)) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(url, Modifier.size(52.dp), if (c.round) CircleShape else MaterialTheme.shapes.small)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

private fun LazyListScope.shelf(s: Shelf) {
    item { SectionHeader(s.title) }
    items(s.tracks) { t -> TrackRow(t, { App.app.player.playRadio(t) }) }
    items(s.cards) { CardRow(it) }
}

@Composable
private fun AllResults(query: String, search: (String) -> Unit) {
    val app = App.app
    Loaded(rememberLoad("lead:$query") { app.music.searchLead(query) }, { RowsSkeleton() }) { r ->
        LazyColumn(Modifier.fillMaxSize().testTag("results"), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
            r.corrected?.let { c -> item { TextButton(onClick = { search(c) }, Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.did_you_mean, c)) } } }
            r.top?.let { top ->
                item {
                    SectionHeader(stringResource(R.string.top_result))
                    Box(Modifier.padding(horizontal = 12.dp).background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.large).padding(vertical = 6.dp)) { CardRow(top) }
                }
            }
            r.shelves.forEach { shelf(it) }
            if (r.top == null && r.shelves.isEmpty()) item { Empty(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.no_results_text)) }
        }
    }
}

@Composable
private fun FilteredResults(query: String, f: SearchFilter) {
    val app = App.app
    val load = rememberLoad("search:$f:$query") { app.music.search(query, f) }
    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 5 } }
    LaunchedEffect(atEnd, load.value?.continuation) {
        val page = load.value ?: return@LaunchedEffect
        val token = page.continuation ?: return@LaunchedEffect
        if (atEnd) runCatching { app.music.searchMore(token) }.onSuccess { load.set(page.copy(tracks = page.tracks + it.tracks, cards = page.cards + it.cards, continuation = it.continuation)) }
    }
    Loaded(load, { RowsSkeleton() }) { r ->
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = LocalBottomSpace.current)) {
            itemsIndexed(r.tracks) { _, t: Track -> TrackRow(t, { app.player.playRadio(t) }) }
            items(r.cards) { CardRow(it) }
            if (r.tracks.isEmpty() && r.cards.isEmpty()) item { Empty(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.no_results_text)) }
            if (r.continuation != null) item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        }
    }
}
