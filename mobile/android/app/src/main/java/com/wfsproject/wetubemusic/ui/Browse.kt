package com.wfsproject.wetubemusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.BrowseLink
import com.wfsproject.wetubemusic.core.Mood
import com.wfsproject.wetubemusic.core.Shelf
import java.util.Calendar
import java.util.Locale

/** Shows a page's value, its loading shape, or what went wrong. */
@Composable
fun <T : Any> Loaded(load: Load<T>, skeleton: @Composable () -> Unit = { ShelvesSkeleton() }, content: @Composable (T) -> Unit) {
    val v = load.value
    val e = load.error
    when {
        v != null -> content(v)
        e != null -> Failure(e, load::reload)
        else -> skeleton()
    }
}

@Composable
fun HomeScreen() {
    val app = App.app
    val settings by app.settings.state.collectAsState()
    val session by app.api.session.collectAsState()
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = "home:$chip:${session != null}:${settings.contentLanguage()}:${settings.contentCountry()}:${settings.hideExplicit}:${settings.showVideos}"
    val load = rememberLoad(scope) { app.music.home(chip) }
    val library by app.store.state.collectAsState()
    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 3 } }
    LaunchedEffect(atEnd, load.value?.continuation) {
        val page = load.value ?: return@LaunchedEffect
        val token = page.continuation ?: return@LaunchedEffect
        if (atEnd) runCatching { app.music.homeMore(token) }.onSuccess { load.set(page.copy(shelves = page.shelves + it.shelves, continuation = it.continuation)) }
    }
    // Chips stay while another one's page loads.
    var chips by remember { mutableStateOf(load.value?.chips.orEmpty()) }
    LaunchedEffect(load.value) { load.value?.chips?.takeIf { it.isNotEmpty() }?.let { chips = it } }

    PullToRefreshBox(load.loading && load.value != null, load::reload, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("home"), list, PaddingValues(bottom = LocalBottomSpace.current)) {
            if (chips.isNotEmpty()) item(key = "chips") {
                Chips(chips.map { it.title }, chips.indexOfFirst { it.params == chip && chip != null }, { i -> chip = chips[i].params.takeIf { it != chip } })
            }
            if (chip == null) {
                item(key = "greeting") {
                    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    Text(
                        stringResource(if (h in 4..10) R.string.good_morning else if (h in 11..14) R.string.good_afternoon else if (h in 15..17) R.string.good_late_afternoon else R.string.good_evening),
                        style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp),
                    )
                }
                if (library.plays.isNotEmpty()) item(key = "again") { ShelfView(Shelf(stringResource(R.string.recently_played), tracks = library.plays.take(24).map { it.track })) }
            }
            val v = load.value
            val e = load.error
            if (v == null) item(key = "state") { if (e != null) Failure(e, load::reload) else ShelvesSkeleton() }
            else {
                itemsIndexed(v.shelves) { _, s -> ShelfView(s) }
                if (v.continuation != null) item(key = "more") { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            }
        }
    }
}

@Composable
private fun MoodTile(m: Mood) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .drawBehind { drawRect(Color(m.color), size = Size(5.dp.toPx(), size.height)) }
            .clickable { App.app.nav.open(Page.Browse(BrowseLink("FEmusic_moods_and_genres_category", m.params), m.title)) }.padding(start = 18.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun ExploreScreen() {
    val app = App.app
    val settings by app.settings.state.collectAsState()
    var part by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Chips(listOf(stringResource(R.string.new_releases), stringResource(R.string.charts), stringResource(R.string.moods)), part, { part = it }, Modifier.padding(vertical = 4.dp))
        val lang = settings.contentLanguage() + settings.contentCountry()
        when (part) {
            0 -> Loaded(rememberLoad("new:$lang") { app.music.newReleases() }) { cards ->
                LazyVerticalGrid(GridCells.Adaptive(if (LocalTablet.current) 172.dp else 150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, LocalBottomSpace.current), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(cards) { CardItem(it, null) }
                }
            }
            1 -> ChartsPart()
            else -> Loaded(rememberLoad("moods:$lang") { app.music.moods() }) { groups ->
                LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, LocalBottomSpace.current), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    groups.forEach { g ->
                        item(span = { GridItemSpan(maxLineSpan) }) { Text(g.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)) }
                        items(g.moods) { MoodTile(it) }
                    }
                }
            }
        }
    }
}

private fun countryName(code: String, locale: Locale, world: String) = if (code == "ZZ") world else Locale("", code).getDisplayCountry(locale).ifEmpty { code }

@Composable
private fun ChartsPart() {
    val app = App.app
    val settings by app.settings.state.collectAsState()
    var country by rememberSaveable { mutableStateOf(settings.contentCountry()) }
    var picking by remember { mutableStateOf(false) }
    val world = stringResource(R.string.worldwide)
    val locale = Locale(settings.contentLanguage())
    val load = rememberLoad("charts:$country:${settings.contentLanguage()}") { app.music.charts(country) }
    Loaded(load, { RowsSkeleton() }) { c ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
            item {
                Box(Modifier.padding(start = 8.dp)) {
                    TextButton(onClick = { picking = true }) {
                        Text(countryName(country, locale, world))
                        Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.country))
                    }
                    DropdownMenu(picking, { picking = false }, Modifier.heightIn(max = 420.dp)) {
                        (c.countries.ifEmpty { listOf("ZZ") }).map { it to countryName(it, locale, world) }.sortedBy { if (it.first == "ZZ") "" else it.second }.forEach { (code, name) ->
                            DropdownMenuItem({ Text(name) }, { country = code; picking = false })
                        }
                    }
                }
            }
            if (c.top.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.top_songs)) { TextButton(onClick = { app.player.play(c.top) }) { Text(stringResource(R.string.play_all)) } } }
                itemsIndexed(c.top) { i, t -> TrackRow(t, { app.player.play(c.top, i) }, number = i + 1) }
            }
            if (c.artists.isNotEmpty()) item { ShelfView(Shelf(stringResource(R.string.top_artists), cards = c.artists)) }
            if (c.playlists.isNotEmpty()) item { ShelfView(Shelf(stringResource(R.string.charts), cards = c.playlists)) }
        }
    }
}

@Composable
fun BrowseScreen(p: Page.Browse) {
    val app = App.app
    val load = rememberLoad(p.key) { app.music.page(p.link) }
    Column(Modifier.fillMaxSize()) {
        PageBar(load.value?.title?.ifEmpty { null } ?: p.title)
        Loaded(load) { page ->
            val only = page.shelves.singleOrNull()
            if (only != null && only.cards.isNotEmpty()) {
                LazyVerticalGrid(GridCells.Adaptive(if (LocalTablet.current) 172.dp else 150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, LocalBottomSpace.current), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(only.cards) { CardItem(it, null) }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomSpace.current)) {
                    if (only != null) itemsIndexed(only.tracks) { i, t -> TrackRow(t, { app.player.play(only.tracks, i) }) }
                    else itemsIndexed(page.shelves) { _, s -> ShelfView(s) }
                }
            }
        }
    }
}
