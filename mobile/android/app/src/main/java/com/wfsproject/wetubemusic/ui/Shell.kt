package com.wfsproject.wetubemusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Account
import com.wfsproject.wetubemusic.localized
import com.wfsproject.wetubemusic.player.Notice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Room for a tablet's layout: wide cards, two columns, the player in two panes. */
val LocalTablet = compositionLocalOf { false }

/** Short messages from anywhere in the app. */
val toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)

fun say(res: Int, vararg args: Any) {
    toasts.tryEmit(App.app.localized().getString(res, *args))
}

@Composable
fun Shell() {
    val app = App.app
    val nav = app.nav
    val settings by app.settings.state.collectAsState()
    val queue by app.player.queue.collectAsState()
    val snackbars = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        launch { toasts.collect { snackbars.currentSnackbarData?.dismiss(); launch { snackbars.showSnackbar(it) } } }
        launch {
            app.player.notices.collect {
                toasts.emit(
                    when (it) {
                        is Notice.Unplayable -> context.getString(R.string.unplayable, it.title, it.reason)
                        Notice.Offline -> context.getString(R.string.offline_title)
                        is Notice.Skipped -> context.getString(R.string.skipped_seconds, it.seconds)
                    }
                )
            }
        }
        launch {
            app.room.messages.collect {
                toasts.emit(
                    context.getString(
                        when (it) {
                            "not_found" -> R.string.jam_not_found
                            "full" -> R.string.jam_full
                            "ended" -> R.string.jam_ended
                            "denied" -> R.string.jam_denied
                            "rate" -> R.string.jam_rate
                            else -> R.string.jam_lost
                        }
                    )
                )
            }
        }
    }

    BackHandler(nav.canGoBack) { nav.back() }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val landscape = maxWidth > maxHeight
        val tall = maxHeight >= 480.dp
        val tablet = when (settings.layout) {
            "tablet" -> true
            "phone" -> false
            else -> minOf(maxWidth, maxHeight) >= 580.dp
        }
        // A phone on its side has no height for a bar at the bottom either.
        val rail = when (settings.navigation) {
            "bottom" -> false
            "rail" -> true
            else -> landscape && (tablet || !tall)
        }
        val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val mini = queue.current != null
        val bottom = system + 12.dp + (if (mini) 72.dp else 0.dp) + (if (rail) 0.dp else 72.dp)
        CompositionLocalProvider(LocalTablet provides tablet, LocalBottomSpace provides bottom) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                if (rail) Rail(nav.tab, tall = tall, onSelect = nav::select)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        if (nav.page == null) TopBar(searchPill = tablet && landscape, wordmark = !rail || tablet)
                        Pages(nav, Modifier.weight(1f))
                    }
                    // What scrolls under the bars fades out before them.
                    val bg = MaterialTheme.colorScheme.background
                    if (nav.page != Page.SignIn) {
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom).background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to bg.copy(alpha = 0.86f), 1f to bg)))
                        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = system + 10.dp).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (mini) MiniPlayer(Modifier.widthIn(max = if (tablet) 720.dp else 560.dp))
                            if (!rail) PillNav(nav.tab, nav::select, Modifier.widthIn(max = 560.dp))
                        }
                    }
                }
            }
            NowPlaying(maxWidth, maxHeight)
            Sheets()
            SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = if (nav.player) system + 12.dp else bottom))
        }
    }
}

@Composable
private fun Pages(nav: Nav, modifier: Modifier) {
    val states = rememberSaveableStateHolder()
    val page = nav.page
    val still = LocalReduceMotion.current
    // The key says where a page is, so the same album opened twice keeps two places.
    AnimatedContent(
        Triple(nav.tab, nav.stack.size, page), modifier,
        transitionSpec = { if (still) EnterTransition.None togetherWith ExitTransition.None else fadeIn(tween(160, 40)) togetherWith fadeOut(tween(90)) },
        contentKey = { "${it.first}/${it.second}/${it.third?.key}" }, label = "page",
    ) { (tab, depth, p) ->
        states.SaveableStateProvider("$tab/$depth/${p?.key}") {
            Box(Modifier.fillMaxSize()) {
                when (p) {
                    null -> when (tab) {
                        Tab.Home -> HomeScreen()
                        Tab.Explore -> ExploreScreen()
                        Tab.Together -> RoomScreen()
                        Tab.Library -> LibraryScreen()
                        Tab.Downloads -> DownloadsScreen()
                    }
                    is Page.Songs -> SongsScreen(p)
                    is Page.Artist -> ArtistScreen(p)
                    is Page.Browse -> BrowseScreen(p)
                    is Page.Search -> SearchScreen(p)
                    Page.Settings -> SettingsScreen()
                    Page.SignIn -> SignInScreen()
                    Page.Stats -> StatsScreen()
                    Page.Recognize -> RecognizeScreen()
                }
            }
        }
    }
}

@Composable
fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(34.dp))
        Spacer(Modifier.width(9.dp))
        Column {
            Text(
                buildAnnotatedString {
                    append("WeTube ")
                    withStyle(SpanStyle(brush = BrandBrush)) { append("Music") }
                },
                fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1,
            )
            Text("by WFS Project", fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun TopBar(searchPill: Boolean, wordmark: Boolean) {
    val app = App.app
    val nav = app.nav
    val session by app.api.session.collectAsState()
    Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (wordmark) Wordmark()
        if (searchPill) {
            Spacer(Modifier.width(24.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().height(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).clickable(role = Role.Button) { nav.open(Page.Search()) }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(24.dp))
        } else {
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { nav.open(Page.Search()) }, Modifier.testTag("search")) { Icon(Icons.Rounded.Search, stringResource(R.string.search)) }
        }
        IconButton(onClick = { nav.open(Page.Recognize) }) { Icon(Icons.Rounded.GraphicEq, stringResource(R.string.recognize)) }
        val account = if (session != null) rememberLoad("account") { app.music.account() ?: Account("", null) }.value else null
        IconButton(onClick = { nav.open(if (session == null) Page.SignIn else Page.Settings) }) {
            if (account?.photo != null) Cover(account.photo, Modifier.size(28.dp), CircleShape) else Icon(Icons.Rounded.AccountCircle, null)
            Box(Modifier.semantics { contentDescription = account?.name?.ifEmpty { null } ?: app.localized().getString(if (session == null) R.string.sign_in else R.string.account) })
        }
        IconButton(onClick = { nav.open(Page.Settings) }, Modifier.testTag("settings")) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
    }
}

@Composable
private fun neon() = Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, Color(0xFFF0307E), Color(0xFF9B5CFF), Color(0xFF3B82F6)))

@Composable
private fun NavItem(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier, label: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 56.dp).testTag("tab-${tab.name}"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.width(48.dp).height(28.dp).clip(RoundedCornerShape(14.dp)).then(if (selected) Modifier.background(scheme.primary) else Modifier), contentAlignment = Alignment.Center) {
            Icon(if (selected) tab.selected else tab.icon, if (label) null else stringResource(tab.label), Modifier.size(20.dp), tint = if (selected) scheme.onPrimary else scheme.onSurface)
        }
        if (label) Text(stringResource(tab.label), Modifier.padding(top = 3.dp), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) scheme.onSurface else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** WeTube Stream's navigation: a pill over the page, lit under the open tab. */
@Composable
private fun PillNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(32.dp)
    val at = (selected.ordinal + 0.5f) / Tab.entries.size
    Row(
        modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind {
                val c = Offset(size.width * at, size.height * 0.4f)
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = if (dark) 0.26f else 0.12f), Color.Transparent), c, size.height), size.height, c)
            }
            .border(1.25.dp, neon(), shape).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { NavItem(it, it == selected, { onSelect(it) }, Modifier.weight(1f)) }
    }
}

@Composable
private fun Rail(selected: Tab, tall: Boolean, onSelect: (Tab) -> Unit) {
    Box(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).padding(start = 10.dp, top = 10.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.width(if (tall) 88.dp else 64.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.25.dp, neon(), shape).padding(vertical = if (tall) 14.dp else 4.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(if (tall) 12.dp else 0.dp),
        ) {
            Tab.entries.forEach { NavItem(it, it == selected, { onSelect(it) }, Modifier.fillMaxWidth(), label = tall) }
        }
    }
}

@Composable
private fun MiniPlayer(modifier: Modifier) {
    val app = App.app
    val q by app.player.queue.collectAsState()
    val playing by app.player.playing.collectAsState()
    val buffering by app.player.buffering.collectAsState()
    val t = q.current ?: return
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, t.id) {
        while (true) {
            progress = if (app.player.duration > 0) app.player.position.toFloat() / app.player.duration else 0f
            if (!playing) break
            delay(500)
        }
    }
    val bar = MaterialTheme.colorScheme.primary
    val open = stringResource(R.string.open_player)
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .drawBehind { drawRect(bar, Offset(0f, size.height - 2.dp.toPx()), Size(size.width * progress.coerceIn(0f, 1f), 2.dp.toPx())) }
            .clickable(onClickLabel = open) { app.nav.player = true }.testTag("mini-player")
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (drag < -threshold) app.player.next() else if (drag > threshold) app.player.previous()
                        scope.launch { androidx.compose.animation.core.animate(drag, 0f) { v, _ -> drag = v } }
                    },
                    onDragCancel = { drag = 0f },
                ) { _, d -> drag += d }
            }.padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).graphicsLayer { translationX = drag * 0.6f }, verticalAlignment = Alignment.CenterVertically) {
            Cover(t.cover(160), Modifier.size(46.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artistLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = app.player::toggle, Modifier.testTag("mini-play")) {
            if (buffering) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurface)
            else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.pause else R.string.play), Modifier.size(28.dp))
        }
        IconButton(onClick = app.player::next) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.next), Modifier.size(28.dp)) }
    }
}
