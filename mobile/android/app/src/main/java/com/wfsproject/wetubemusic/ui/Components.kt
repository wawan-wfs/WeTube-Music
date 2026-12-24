package com.wfsproject.wetubemusic.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.Card
import com.wfsproject.wetubemusic.core.HttpError
import com.wfsproject.wetubemusic.core.Shelf
import com.wfsproject.wetubemusic.core.Target
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.formatDuration
import com.wfsproject.wetubemusic.core.sized

/** Space at the bottom that the player bar and the navigation cover. */
val LocalBottomSpace = androidx.compose.runtime.compositionLocalOf { 0.dp }

@Composable
fun Cover(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), icon: ImageVector = Icons.Rounded.MusicNote) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (url == null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxSize(0.4f))
        else AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Three bars that move while the song plays, and stand still when it doesn't. */
@Composable
fun Bars(playing: Boolean, modifier: Modifier = Modifier) {
    val moving = playing && !LocalReduceMotion.current
    val t = rememberInfiniteTransition(label = "bars")
    Row(modifier.size(18.dp), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
        for (i in 0..2) {
            val h by if (moving) t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(420 + i * 130, easing = LinearEasing), RepeatMode.Reverse), label = "bar") else remember { androidx.compose.runtime.mutableFloatStateOf(0.35f + 0.25f * (i % 2)) }
            Box(Modifier.width(3.dp).fillMaxHeight().graphicsLayer { scaleY = h; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    list: String? = null,
    uid: Long? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val app = App.app
    val queue by app.player.queue.collectAsState()
    val playing by app.player.playing.collectAsState()
    val saved by app.downloads.done.collectAsState()
    val current = if (uid != null) queue.entries.getOrNull(queue.index)?.uid == uid else queue.current?.id == track.id
    val haptics = LocalHapticFeedback.current
    val open = { app.nav.sheet = Sheet.Song(track, list, uid) }
    Row(
        modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            open()
        }).heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) {
                if (current) Bars(playing) else Text("$number", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                Cover(track.cover(160), Modifier.size(48.dp), RoundedCornerShape(6.dp))
                if (current) Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) { Bars(playing) }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (saved.any { it.track.id == track.id }) Icon(Icons.Rounded.DownloadDone, stringResource(R.string.downloaded), Modifier.padding(end = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
                if (track.explicit) Icon(Icons.Rounded.Explicit, stringResource(R.string.explicit), Modifier.padding(end = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                val line = listOfNotNull(track.artistLine.ifEmpty { null }, track.duration?.let(::formatDuration)).joinToString(" · ")
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
        IconButton(onClick = open) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_for, track.title), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun CardItem(card: Card, width: Dp?, modifier: Modifier = Modifier) {
    val nav = App.app.nav
    val haptics = LocalHapticFeedback.current
    // Music videos are wide; everything else is square.
    val wide = (card.target as? Target.Song)?.track?.let { it.video || it.musicVideo } == true && card.thumbs.any { it.width > it.height * 1.3 }
    val w = if (width != null && wide) width * 1.5f else width
    val shape = if (card.round) CircleShape else RoundedCornerShape(10.dp)
    val url = card.thumbs.sized(if (wide) 640 else 400)
    Column(
        modifier.then(if (w != null) Modifier.width(w) else Modifier.fillMaxWidth()).clip(RoundedCornerShape(12.dp)).combinedClickable(
            onClick = { nav.open(card.target, card.title, url) },
            onLongClick = {
                (card.target as? Target.Song)?.let {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    nav.sheet = Sheet.Song(it.track)
                }
            },
        ).padding(4.dp),
        horizontalAlignment = if (card.round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Cover(url, Modifier.fillMaxWidth().aspectRatio(if (wide && width != null) 1.5f else 1f), shape, if (card.round) Icons.Rounded.Person else Icons.Rounded.MusicNote)
        Spacer(Modifier.height(8.dp))
        Text(card.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (card.round) TextAlign.Center else TextAlign.Start)
        if (card.subtitle.isNotEmpty()) Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (card.round) TextAlign.Center else TextAlign.Start)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, strapline: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 6.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (strapline != null) Text(strapline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        }
        action?.invoke()
    }
}

@Composable
fun ShelfView(shelf: Shelf) {
    val app = App.app
    val tablet = LocalTablet.current
    Column {
        SectionHeader(shelf.title, strapline = shelf.strapline) {
            if (shelf.more != null) TextButton(onClick = { app.nav.open(Page.Browse(shelf.more, shelf.title)) }) { Text(stringResource(R.string.more)) }
            else if (shelf.tracks.size > 1) TextButton(onClick = { app.player.play(shelf.tracks) }) { Text(stringResource(R.string.play_all)) }
        }
        if (shelf.tracks.isNotEmpty()) {
            val rows = minOf(4, shelf.tracks.size)
            LazyHorizontalGrid(GridCells.Fixed(rows), Modifier.fillMaxWidth().height(64.dp * rows)) {
                itemsIndexed(shelf.tracks) { _, t -> TrackRow(t, { app.player.playRadio(t) }, Modifier.width(if (tablet) 380.dp else 320.dp)) }
            }
        }
        if (shelf.cards.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(shelf.cards) { _, c -> CardItem(c, if (tablet) 172.dp else 148.dp) }
        }
    }
}

@Composable
fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(options) { i, o ->
            FilterChip(
                selected = i == selected, onClick = { onSelect(i) }, label = { Text(o) },
                colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, selectedContainerColor = MaterialTheme.colorScheme.onSurface, selectedLabelColor = MaterialTheme.colorScheme.surface),
                border = null,
            )
        }
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 380.dp))
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun Failure(e: Throwable, retry: () -> Unit, modifier: Modifier = Modifier) {
    val offline = e is java.io.IOException && e !is HttpError
    Empty(Icons.Rounded.CloudOff, stringResource(if (offline) R.string.offline_title else R.string.error_title), if (offline) stringResource(R.string.offline_text) else e.message ?: stringResource(R.string.error_text), modifier, stringResource(R.string.retry), retry)
}

@Composable
fun shimmer(): Float {
    if (LocalReduceMotion.current) return 0.7f
    val t = rememberInfiniteTransition(label = "loading")
    val a by t.animateFloat(0.45f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "loading")
    return a
}

/** The shape of rows to come, while they load. */
@Composable
fun RowsSkeleton(count: Int = 8) {
    val a = shimmer()
    val c = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.graphicsLayer { alpha = a }) {
        repeat(count) { i ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(c, RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Box(Modifier.width((150 + i * 37 % 110).dp).height(13.dp).background(c, RoundedCornerShape(4.dp)))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width((90 + i * 23 % 60).dp).height(11.dp).background(c, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
fun ShelvesSkeleton() {
    val a = shimmer()
    val c = MaterialTheme.colorScheme.surfaceContainerHigh
    val w = if (LocalTablet.current) 172.dp else 148.dp
    Column(Modifier.graphicsLayer { alpha = a }.padding(horizontal = 16.dp)) {
        repeat(3) {
            Spacer(Modifier.height(26.dp))
            Box(Modifier.width(170.dp).height(20.dp).background(c, RoundedCornerShape(5.dp)))
            Spacer(Modifier.height(16.dp))
            Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(8) { Box(Modifier.size(w).background(c, RoundedCornerShape(10.dp))) }
            }
        }
    }
}


/** A page's own bar: back, its title, and what it can do. */
@Composable
fun PageBar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { App.app.nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() })
        actions()
    }
}
