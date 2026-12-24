package com.wfsproject.wetubemusic.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.MainActivity
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Comment
import com.wfsproject.wetubemusic.core.CommentPage
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.formatDuration
import com.wfsproject.wetubemusic.favorite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** The strongest color of a cover, or null while it loads. */
@Composable
private fun coverColor(url: String?): Color? {
    val context = LocalContext.current
    val c by produceState<Color?>(null, url) {
        if (url == null) return@produceState
        val r = context.imageLoader.execute(ImageRequest.Builder(context).data(url).allowHardware(false).size(128).build())
        val bitmap = (r.drawable as? BitmapDrawable)?.bitmap ?: return@produceState
        value = withContext(Dispatchers.Default) { Palette.from(bitmap).generate().let { p -> (p.vibrantSwatch ?: p.dominantSwatch)?.let { Color(it.rgb) } } }
    }
    return c
}

@Composable
fun rememberPosition(every: Long): Long {
    val player = App.app.player
    val playing by player.playing.collectAsState()
    val q by player.queue.collectAsState()
    var pos by remember { mutableLongStateOf(player.position) }
    LaunchedEffect(playing, q.current?.id, every) {
        while (true) {
            pos = player.position
            delay(if (playing) every else 400)
        }
    }
    return pos
}

/** The player, over everything. Dragged down, it follows the finger and closes. */
@Composable
fun NowPlaying(width: Dp, height: Dp) {
    val app = App.app
    val nav = app.nav
    val q by app.player.queue.collectAsState()
    val settings by app.settings.state.collectAsState()
    val t = q.current
    val still = LocalReduceMotion.current
    val full = with(LocalDensity.current) { height.toPx() }
    val y = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val open = nav.player && t != null
    LaunchedEffect(open) {
        val to = if (open) 0f else 1f
        if (still) y.animateTo(to, tween(120)) else y.animateTo(to, spring(dampingRatio = 0.95f, stiffness = 380f))
    }
    if (y.value >= 0.999f && !open || t == null) return
    val drag = rememberDraggableState { d -> scope.launch { y.snapTo((y.value + d / full).coerceIn(0f, 1f)) } }
    val dismiss = Modifier.draggable(drag, Orientation.Vertical, onDragStopped = { v ->
        // Where the finger was going decides, not only where it let go.
        if (y.value + v / full * 0.15f > 0.28f) nav.player = false
        else scope.launch { y.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 420f), v / full) }
    })
    val base = MaterialTheme.colorScheme.background
    val dark = base.luminance() < 0.5f
    val found = coverColor(t.cover(160)).takeIf { settings.coverColors && !settings.highContrast }
    val tint by animateColorAsState(found?.let { lerp(it, base, if (dark) 0.52f else 0.7f) } ?: MaterialTheme.colorScheme.surfaceContainer, tween(if (still) 0 else 500), label = "cover")
    Surface(
        Modifier.fillMaxSize().offset { IntOffset(0, (y.value * full).roundToInt()) }.testTag("now-playing").clickable(remember { MutableInteractionSource() }, null) {},
        color = base, contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tint, 0.72f to base)).safeDrawingPadding()) {
            val twoPane = width > height && width >= 640.dp || width >= 840.dp
            if (twoPane) TwoPane(t, dismiss, height) else OnePane(t, dismiss, height)
        }
    }
}

@Composable
private fun Header(t: Track, dismiss: Modifier) {
    val app = App.app
    val video by app.player.video.collectAsState()
    val room by app.room.state.collectAsState()
    Row(dismiss.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { app.nav.player = false }, Modifier.testTag("close-player")) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.close_player), Modifier.size(30.dp)) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (t.isLocal) Text(stringResource(R.string.on_this_device), style = MaterialTheme.typography.bodyMedium)
            else Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f)).padding(3.dp)) {
                listOf(false to R.string.song, true to R.string.video).forEach { (v, l) ->
                    val on = video == v
                    Text(
                        stringResource(l), Modifier.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f) else Color.Transparent).selectable(on, role = Role.Tab) { app.player.setVideo(v) }.widthIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
        if (room != null) Text(room!!.code, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        IconButton(onClick = { app.nav.sheet = Sheet.Song(t) }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_for, t.title)) }
    }
}

/** The cover, or the video. Swiped sideways, it changes the song. */
@Composable
private fun Art(t: Track, modifier: Modifier) {
    val app = App.app
    val video by app.player.video.collectAsState()
    val size by app.player.videoSize.collectAsState()
    val scope = rememberCoroutineScope()
    val x = remember { Animatable(0f) }
    val still = LocalReduceMotion.current
    val threshold = with(LocalDensity.current) { 84.dp.toPx() }
    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    val at = x.value
                    scope.launch {
                        if (abs(at) > threshold) if (at < 0) app.player.next() else app.player.previous()
                        x.animateTo(0f, spring(0.85f, 400f))
                    }
                },
                onDragCancel = { scope.launch { x.animateTo(0f) } },
            ) { _, d -> scope.launch { x.snapTo(x.value + d) } }
        },
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth, maxHeight, 520.dp)
        val move = Modifier.graphicsLayer { translationX = if (still) 0f else x.value * 0.8f; alpha = 1f - (abs(x.value) / this.size.width.coerceAtLeast(1f)).coerceIn(0f, 0.5f) }
        if (video) {
            val ratio = if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9
            Box(move.widthIn(max = maxWidth).aspectRatio(ratio.coerceIn(0.5f, 2.4f), matchHeightConstraintsFirst = maxWidth / maxHeight > ratio).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                VideoView(Modifier.fillMaxSize())
                val activity = LocalContext.current as? MainActivity
                Row(Modifier.align(Alignment.BottomEnd)) {
                    IconButton(onClick = { activity?.enterPip() }) { Icon(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.pip), tint = Color.White) }
                    IconButton(onClick = { activity?.showFullscreen(true) }) { Icon(Icons.Rounded.Fullscreen, stringResource(R.string.fullscreen), tint = Color.White) }
                }
            }
        } else Cover(t.cover(1080), move.size(side), RoundedCornerShape(16.dp))
    }
}

@Composable
fun VideoView(modifier: Modifier) {
    AndroidView({ context ->
        PlayerView(context).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(android.graphics.Color.BLACK)
        }
    }, modifier, update = { it.player = App.app.player.exo }, onRelease = { it.player = null })
}

@Composable
private fun TitleRow(t: Track, compact: Boolean = false) {
    val app = App.app
    val library by app.store.state.collectAsState()
    val liked = library.favorites.any { it.id == t.id }
    val still = LocalReduceMotion.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (compact) {
            Cover(t.cover(160), Modifier.size(52.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(t.title, Modifier.then(if (still) Modifier else Modifier.basicMarquee(iterations = 2, initialDelayMillis = 2500)), style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val artist = t.artists.firstOrNull { it.id != null }
            Text(
                t.artistLine, Modifier.clip(RoundedCornerShape(4.dp)).clickable(enabled = artist != null) { artist?.let { app.nav.open(Page.Artist(it.id!!, it.name)) } }.padding(vertical = 3.dp),
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.76f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val haptics = LocalHapticFeedback.current
        IconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            app.favorite(t, !liked)
        }, Modifier.testTag("like")) {
            Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, stringResource(if (liked) R.string.unlike else R.string.like), Modifier.size(27.dp), tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground)
        }
    }
}

@Composable
private fun SeekBar() {
    val player = App.app.player
    val pos = rememberPosition(250)
    val total = player.duration
    val loop by player.loop.collectAsState()
    var held by remember { mutableStateOf<Float?>(null) }
    val at = held?.toLong() ?: pos
    val label = stringResource(R.string.position)
    val text = "${formatDuration((at / 1000).toInt())} / ${formatDuration((total / 1000).toInt())}"
    Column(Modifier.fillMaxWidth()) {
        val colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onBackground, activeTrackColor = MaterialTheme.colorScheme.onBackground, inactiveTrackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f))
        val source = remember { MutableInteractionSource() }
        Slider(
            at.toFloat().coerceIn(0f, total.coerceAtLeast(1).toFloat()), { held = it }, Modifier.height(36.dp).semantics { contentDescription = label; stateDescription = text }.testTag("seek"),
            onValueChangeFinished = {
                held?.let { player.seek(it.toLong()); App.app.room.moved() }
                held = null
            },
            valueRange = 0f..total.coerceAtLeast(1).toFloat(), colors = colors, interactionSource = source,
            thumb = { Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.onBackground, CircleShape)) },
            track = { s -> SliderDefaults.Track(s, Modifier.height(4.dp), colors = colors, thumbTrackGapSize = 0.dp, trackInsideCornerSize = 0.dp, drawStopIndicator = null) },
        )
        Row(Modifier.fillMaxWidth()) {
            val style = MaterialTheme.typography.bodySmall
            val color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.76f)
            Text(formatDuration((at / 1000).toInt()), style = style, color = color)
            loop?.let { l -> Text("A ${formatDuration((l.from / 1000).toInt())}" + (l.to?.let { " – B ${formatDuration((it / 1000).toInt())}" } ?: " – …"), Modifier.weight(1f), style = style, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) } ?: Spacer(Modifier.weight(1f))
            Text(formatDuration((total / 1000).toInt()), style = style, color = color)
        }
    }
}

@Composable
private fun Controls(small: Boolean = false) {
    val player = App.app.player
    val playing by player.playing.collectAsState()
    val buffering by player.buffering.collectAsState()
    val shuffle by player.shuffle.collectAsState()
    val repeat by player.repeat.collectAsState()
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onBackground
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton(onClick = { player.setShuffle(!shuffle) }, Modifier.semantics { stateDescription = if (shuffle) on else off }) { Icon(Icons.Rounded.Shuffle, stringResource(R.string.shuffle), tint = if (shuffle) accent else ink) }
        IconButton(onClick = player::previous, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), Modifier.size(38.dp)) }
        Box(
            Modifier.size(if (small) 60.dp else 72.dp).clip(CircleShape).background(ink).clickable(role = Role.Button, onClick = player::toggle).testTag("play"),
            contentAlignment = Alignment.Center,
        ) {
            if (buffering) CircularProgressIndicator(Modifier.size(30.dp), color = MaterialTheme.colorScheme.background, strokeWidth = 3.dp)
            else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.pause else R.string.play), Modifier.size(38.dp), tint = MaterialTheme.colorScheme.background)
        }
        IconButton(onClick = player::next, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.next), Modifier.size(38.dp)) }
        val state = stringResource(if (repeat == Player.REPEAT_MODE_ONE) R.string.repeat_one else if (repeat == Player.REPEAT_MODE_ALL) R.string.repeat_all else R.string.off)
        IconButton(onClick = player::cycleRepeat, Modifier.semantics { stateDescription = state }) { Icon(if (repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, stringResource(R.string.repeat), tint = if (repeat != Player.REPEAT_MODE_OFF) accent else ink) }
    }
}

@Composable
private fun PanelTabs(selected: Panel?, onSelect: (Panel) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Panel.entries.forEach { p ->
            val on = p == selected
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).selectable(on, role = Role.Tab) { onSelect(p) }.heightIn(min = 48.dp).testTag("panel-${p.name}"), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(stringResource(p.label), style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (on) 1f else 0.76f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(22.dp).height(3.dp).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape))
            }
        }
    }
}

@Composable
private fun PanelContent(p: Panel, t: Track) {
    when (p) {
        Panel.Queue -> QueuePanel()
        Panel.Lyrics -> LyricsPanel(t)
        Panel.Related -> RelatedPanel(t)
        Panel.Comments -> CommentsPanel(t)
    }
}

@Composable
private fun OnePane(t: Track, dismiss: Modifier, height: Dp) {
    val nav = App.app.nav
    val panel = nav.panel
    val tight = height < 640.dp
    Column(Modifier.fillMaxSize()) {
        Header(t, dismiss)
        val side = Modifier.padding(horizontal = if (LocalTablet.current) 64.dp else 24.dp)
        if (panel == null) Art(t, Modifier.fillMaxWidth().weight(1f).then(side).padding(vertical = 12.dp))
        else {
            Box(side.then(dismiss).padding(vertical = 6.dp)) { TitleRow(t, compact = true) }
            Box(Modifier.fillMaxWidth().weight(1f)) { PanelContent(panel, t) }
        }
        Column(side) {
            if (panel == null) TitleRow(t)
            SeekBar()
            if (!tight || panel == null) Controls(small = tight || panel != null)
            Spacer(Modifier.height(if (tight) 2.dp else 8.dp))
        }
        Box(Modifier.padding(horizontal = 8.dp)) { PanelTabs(panel) { nav.panel = if (it == panel) null else it } }
    }
}

@Composable
private fun TwoPane(t: Track, dismiss: Modifier, height: Dp) {
    val nav = App.app.nav
    val panel = nav.panel ?: Panel.Queue
    val low = height < 480.dp
    Column(Modifier.fillMaxSize()) {
        Header(t, dismiss)
        Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 12.dp, bottom = 8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // On a phone on its side the cover gives way to the controls.
                if (!low) Art(t, Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp)) else Spacer(Modifier.weight(1f))
                Column(Modifier.widthIn(max = 560.dp)) {
                    TitleRow(t, compact = low)
                    SeekBar()
                    Controls(small = low)
                }
                if (low) Spacer(Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                PanelTabs(panel) { nav.panel = it }
                Box(Modifier.fillMaxSize()) { PanelContent(panel, t) }
            }
        }
    }
}

// -------------------------------------------------------------------- panels

@Composable
private fun QueuePanel() {
    val app = App.app
    val player = app.player
    val q by player.queue.collectAsState()
    val room by app.room.state.collectAsState()
    val list = rememberLazyListState((q.index - 1).coerceAtLeast(0))
    val row = with(LocalDensity.current) { 64.dp.toPx() }
    var held by remember { mutableStateOf<Long?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    LazyColumn(Modifier.fillMaxSize().testTag("queue"), list, PaddingValues(bottom = 16.dp)) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.queue_position, q.index + 1, q.entries.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (room?.hosting != false && q.upcoming.isNotEmpty()) TextButton(onClick = player::clearUpcoming) {
                    Icon(Icons.Rounded.ClearAll, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.clear_queue))
                }
            }
        }
        itemsIndexed(q.entries, key = { _, e -> e.uid }) { i, e ->
            val mine = held == e.uid
            val index = androidx.compose.runtime.rememberUpdatedState(i)
            TrackRow(
                e.track.let { t -> room?.by?.get(t.id)?.let { who -> t.copy(artists = t.artists + com.wfsproject.wetubemusic.core.Link(who)) } ?: t }, { player.jump(i) },
                (if (mine) Modifier.zIndex(1f).graphicsLayer { translationY = dy }.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier.animateItem()).graphicsLayer { alpha = if (i < q.index) 0.6f else 1f }.semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(up) { player.move(i, i - 1); true },
                        CustomAccessibilityAction(down) { player.move(i, i + 1); true },
                    )
                },
                uid = e.uid,
                trailing = {
                    if (room?.hosting != false) Box(
                        Modifier.size(44.dp).pointerInput(e.uid) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    held = e.uid
                                    dy = 0f
                                },
                                onDragEnd = { held = null; dy = 0f },
                                onDragCancel = { held = null; dy = 0f },
                            ) { change, d ->
                                change.consume()
                                dy += d
                                // One place at a time, as the finger passes the middle of a row.
                                if (dy > row / 2) { player.move(index.value, index.value + 1); dy -= row } else if (dy < -row / 2) { player.move(index.value, index.value - 1); dy += row }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                },
            )
        }
    }
}

@Composable
private fun RelatedPanel(t: Track) {
    if (t.isLocal) return Empty(Icons.Rounded.Close, stringResource(R.string.not_for_files), stringResource(R.string.not_for_files_text))
    Loaded(rememberLoad("related:${t.id}") { App.app.music.related(t.id) }) { shelves ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) { itemsIndexed(shelves) { _, s -> ShelfView(s) } }
    }
}

@Composable
private fun CommentsPanel(t: Track) {
    val app = App.app
    if (t.isLocal) return Empty(Icons.Rounded.Close, stringResource(R.string.not_for_files), stringResource(R.string.not_for_files_text))
    val load = rememberLoad("comments:${t.id}") { app.music.comments(t.id) ?: CommentPage(emptyList(), null) }
    val scope = rememberCoroutineScope()
    var replies by remember(t.id) { mutableStateOf(mapOf<String, List<Comment>>()) }
    Loaded(load, { RowsSkeleton() }) { p ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (p.comments.isEmpty()) item { Empty(Icons.Rounded.Forum, stringResource(R.string.no_comments), stringResource(R.string.no_comments_text)) }
            itemsIndexed(p.comments) { _, c ->
                CommentRow(c, 16.dp)
                replies[c.id]?.forEach { CommentRow(it, 56.dp) }
                if (c.repliesToken != null && c.id !in replies) TextButton(onClick = { scope.launch { runCatching { app.music.moreComments(c.repliesToken) }.onSuccess { replies = replies + (c.id to it.comments) } } }, Modifier.padding(start = 48.dp)) { Text(stringResource(R.string.show_replies, c.replies)) }
            }
            if (p.next != null) item { TextButton(onClick = { scope.launch { runCatching { app.music.moreComments(p.next) }.onSuccess { load.set(CommentPage(p.comments + it.comments, it.next)) } } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.more)) } }
        }
    }
}

@Composable
private fun CommentRow(c: Comment, start: Dp) {
    Row(Modifier.fillMaxWidth().padding(start = start, end = 16.dp, top = 10.dp, bottom = 4.dp)) {
        Cover(c.avatar.ifEmpty { null }, Modifier.size(34.dp), CircleShape)
        Column(Modifier.padding(start = 12.dp)) {
            Text("${c.author} · ${c.published}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(c.text, style = MaterialTheme.typography.bodyMedium)
            if (c.likes.isNotEmpty() && c.likes != "0") Text(stringResource(R.string.likes, c.likes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
        }
    }
}
