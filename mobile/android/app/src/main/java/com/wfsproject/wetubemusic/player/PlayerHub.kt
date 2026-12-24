package com.wfsproject.wetubemusic.player

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.core.AudioStream
import com.wfsproject.wetubemusic.core.JamCmd
import com.wfsproject.wetubemusic.core.Listen
import com.wfsproject.wetubemusic.core.Refused
import com.wfsproject.wetubemusic.core.SavedQueue
import com.wfsproject.wetubemusic.core.Segment
import com.wfsproject.wetubemusic.core.SponsorBlock
import com.wfsproject.wetubemusic.core.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.pow

/** A place in the queue; the same song can hold two. */
class Entry(val track: Track, val uid: Long = next()) {
    private companion object {
        private var last = 0L
        fun next() = ++last
    }
}

data class QueueState(val entries: List<Entry> = emptyList(), val index: Int = -1) {
    val current: Track? get() = entries.getOrNull(index)?.track
    val upcoming: List<Entry> get() = entries.drop(index + 1)
}

data class Loop(val from: Long, val to: Long?)

sealed interface Sleep {
    data class At(val time: Long) : Sleep
    data object EndOfSong : Sleep
}

sealed interface Notice {
    data class Unplayable(val title: String, val reason: String) : Notice
    data object Offline : Notice
    data class Skipped(val seconds: Int) : Notice
}

/**
 * The player and its queue. It belongs to the process rather than to the service or a
 * screen, so both can come and go while a song plays. Main thread only.
 */
class PlayerHub(private val app: App) {
    val sources = Sources(app)
    private val karaoke = KaraokeAudioProcessor()
    private val sessionId = app.getSystemService(AudioManager::class.java).generateAudioSessionId()
    val effects by lazy { Effects(sessionId) }
    val exo: ExoPlayer = build(main = true)
    private var tail: ExoPlayer? = null

    private val _queue = MutableStateFlow(QueueState())
    val queue: StateFlow<QueueState> = _queue
    private val _playing = MutableStateFlow(false)
    /** Whether it plays or will as soon as it can, which is what the play button shows. */
    val playing: StateFlow<Boolean> = _playing
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering
    private val _repeat = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeat: StateFlow<Int> = _repeat
    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle
    private val _video = MutableStateFlow(false)
    val video: StateFlow<Boolean> = _video
    val videoSize = MutableStateFlow(VideoSize.UNKNOWN)
    private val _speed = MutableStateFlow(PlaybackParameters.DEFAULT)
    val speed: StateFlow<PlaybackParameters> = _speed
    val loop = MutableStateFlow<Loop?>(null)
    val sleep = MutableStateFlow<Sleep?>(null)
    val segments = MutableStateFlow<List<Segment>>(emptyList())
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 4)
    val notices: SharedFlow<Notice> = _notices

    /** In someone else's room, controls go to the host instead. True when it took the command. */
    var remote: ((JamCmd) -> Boolean)? = null

    /** Following a host, who decides what plays next. */
    var following = false

    private val gains = app.getSharedPreferences("gains", Context.MODE_PRIVATE)
    private var fade = 1f
    private var order: List<Long> = emptyList()
    private var failures = 0
    private var radio: Job? = null
    private var listenedMs = 0L
    private var counted: Long? = null
    private var announced: Long? = null
    private var pendingSeconds = 0L
    private var scrobbled: Long? = null
    private var last: Long? = null
    /** Songs whose plain file YouTube cuts short here. */
    private val cut = mutableSetOf<String>()

    private fun build(main: Boolean): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).apply { if (main) setAudioProcessors(arrayOf(karaoke)) }.build()
        }
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 700, 1500).build()
        return ExoPlayer.Builder(app, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app).setDataSourceFactory(sources.factory))
            .setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), main)
            .setHandleAudioBecomingNoisy(main)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { if (main) it.setAudioSessionId(sessionId) }
    }

    init {
        exo.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) = sync()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = state()
            override fun onPlaybackStateChanged(playbackState: Int) {
                state()
                if (playbackState == Player.STATE_READY) failures = 0
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) = moved(reason)
            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize.value = size
            }

            override fun onPlayerError(error: PlaybackException) = failed(error)
        })
        val s = app.settings.state
        app.scope.launch {
            s.map { listOf(it.equalizer, it.bands, it.bass, it.loudness) }.distinctUntilChanged().collect { effects.apply(s.value) }
        }
        app.scope.launch { s.map { it.vocals }.distinctUntilChanged().collect { karaoke.setMode(it) } }
        app.scope.launch { s.map { it.skipSilence }.distinctUntilChanged().collect { exo.skipSilenceEnabled = it } }
        app.scope.launch { s.map { it.normalize }.distinctUntilChanged().collect { volume() } }
        app.scope.launch {
            s.map { it.quality }.distinctUntilChanged().drop(1).collect { reload() }
        }
        app.scope.launch { tick() }
        restore()
    }

    // ---------------------------------------------------------------- the queue

    private fun item(e: Entry, video: Boolean = false): MediaItem {
        val t = e.track
        val local = t.localUri ?: app.downloads.uri(t.id).takeIf { !video }
        val hls = local == null && (video || t.id in cut)
        return MediaItem.Builder()
            .setMediaId(t.id)
            .setUri(if (local != null) Uri.parse(local) else if (hls) SongUri.video(t.id) else SongUri.audio(t.id))
            .apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setTag(e)
            .setMediaMetadata(metadata(t))
            .build()
    }

    private fun sync() {
        val entries = (0 until exo.mediaItemCount).mapNotNull { exo.getMediaItemAt(it).localConfiguration?.tag as? Entry }
        _queue.value = QueueState(entries, if (entries.isEmpty()) -1 else exo.currentMediaItemIndex)
    }

    private fun state() {
        _playing.value = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE
        _buffering.value = exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING
        if (!_playing.value) save()
    }

    /** Plays [tracks] from [index], in place of what was queued. */
    fun play(tracks: List<Track>, index: Int = 0, positionMs: Long = 0, start: Boolean = true) {
        if (tracks.isEmpty()) return
        // In someone's room, picking a song asks for it.
        remote?.let { ask -> if (ask(JamCmd.Next(tracks[index.coerceIn(tracks.indices)]))) return }
        load(tracks, index, positionMs, start)
        if (_shuffle.value) arrange(true)
    }

    fun load(tracks: List<Track>, index: Int, positionMs: Long, start: Boolean) {
        val at = index.coerceIn(tracks.indices)
        stopTail()
        radio?.cancel()
        order = emptyList()
        val entries = tracks.map { Entry(it) }
        exo.setMediaItems(entries.mapIndexed { i, e -> item(e, _video.value && i == at) }, at, positionMs)
        exo.prepare()
        exo.playWhenReady = start
    }

    /** The song, and its radio after it. */
    fun playRadio(t: Track) {
        play(listOf(t))
        extend(asked = true)
    }

    fun shuffled(tracks: List<Track>) {
        _shuffle.value = true
        play(tracks, tracks.indices.random())
    }

    fun playNext(tracks: List<Track>) {
        if (remote?.let { ask -> tracks.map { ask(JamCmd.Next(it)) }.any { it } } == true) return
        if (exo.mediaItemCount == 0) return play(tracks)
        exo.addMediaItems(exo.currentMediaItemIndex + 1, tracks.map { item(Entry(it)) })
        exo.prepare()
    }

    fun enqueue(tracks: List<Track>) {
        if (remote?.let { ask -> tracks.map { ask(JamCmd.Add(it)) }.any { it } } == true) return
        if (exo.mediaItemCount == 0) return play(tracks)
        exo.addMediaItems(tracks.map { item(Entry(it)) })
        exo.prepare()
    }

    fun remove(uid: Long) {
        if (following) return
        val i = _queue.value.entries.indexOfFirst { it.uid == uid }
        if (i >= 0) exo.removeMediaItem(i)
    }

    /** Puts a removed place back. */
    fun insert(at: Int, e: Entry) {
        exo.addMediaItem(at.coerceIn(0, exo.mediaItemCount), item(e))
    }

    fun move(from: Int, to: Int) {
        if (!following && from != to && from in 0 until exo.mediaItemCount && to in 0 until exo.mediaItemCount) exo.moveMediaItem(from, to)
    }

    fun clearUpcoming() {
        if (!following && exo.mediaItemCount > 0) exo.removeMediaItems(exo.currentMediaItemIndex + 1, exo.mediaItemCount)
    }

    fun jump(index: Int) {
        if (remote?.invoke(JamCmd.Jump(index)) == true) return
        stopTail()
        exo.seekToDefaultPosition(index)
        exo.prepare()
        exo.play()
    }

    /** Shuffling really reorders what's coming, so Up next shows what will play. */
    fun setShuffle(on: Boolean) {
        if (following) return
        _shuffle.value = on
        arrange(on)
    }

    private fun arrange(on: Boolean) {
        val q = _queue.value
        val rest = q.upcoming
        if (on) {
            order = q.entries.map { it.uid }
            if (rest.size > 1) replaceUpcoming(rest.shuffled())
            // What came before the song started is part of the list too.
            if (q.index > 0 && order.isNotEmpty() && exo.currentPosition < 1000) {
                val all = (q.entries - q.entries[q.index]).shuffled()
                exo.removeMediaItems(0, q.index)
                replaceUpcoming(all)
            }
        } else if (order.isNotEmpty()) {
            val place = order.withIndex().associate { it.value to it.index }
            val now = place[q.entries.getOrNull(q.index)?.uid] ?: -1
            val all = q.entries.filterIndexed { i, _ -> i != q.index }.sortedBy { place[it.uid] ?: Int.MAX_VALUE }
            val (before, after) = all.partition { (place[it.uid] ?: Int.MAX_VALUE) < now }
            if (q.index > 0) exo.removeMediaItems(0, q.index)
            replaceUpcoming(after)
            exo.addMediaItems(0, before.map { item(it) })
            order = emptyList()
        }
    }

    private fun replaceUpcoming(entries: List<Entry>) = exo.replaceMediaItems(exo.currentMediaItemIndex + 1, exo.mediaItemCount, entries.map { item(it) })

    fun cycleRepeat() {
        _repeat.value = when (_repeat.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        exo.repeatMode = _repeat.value
    }

    private fun restore() {
        val q = app.store.queue.value
        if (q.tracks.isEmpty()) return
        val at = q.index.coerceIn(q.tracks.indices)
        _repeat.value = q.repeat
        _shuffle.value = q.shuffle
        exo.repeatMode = q.repeat
        exo.setMediaItems(q.tracks.map { item(Entry(it)) }, at, q.positionMs)
    }

    fun save() {
        if (following) return
        val q = _queue.value
        // A long queue is kept from a little before the song on.
        val from = (q.index - 50).coerceAtLeast(0)
        val part = q.entries.drop(from).take(500).map { it.track }
        app.store.queue.update { SavedQueue(part, (q.index - from).coerceAtLeast(0), exo.currentPosition, _repeat.value, _shuffle.value) }
    }

    // ---------------------------------------------------------------- controls

    val position: Long get() = exo.currentPosition.coerceAtLeast(0)
    val duration: Long get() = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: ((queue.value.current?.duration ?: 0) * 1000L)
    val buffered: Long get() = exo.bufferedPosition

    fun toggle() {
        if (remote?.invoke(JamCmd.Toggle) == true) return
        if (_playing.value) pause() else resume()
    }

    fun resume() {
        if (exo.playbackState == Player.STATE_ENDED) exo.seekToDefaultPosition(exo.currentMediaItemIndex)
        exo.prepare()
        exo.play()
    }

    fun pause() {
        stopTail()
        exo.pause()
    }

    fun next() {
        if (remote?.invoke(JamCmd.Skip) == true) return
        stopTail()
        if (exo.hasNextMediaItem()) exo.seekToNextMediaItem() else if (exo.repeatMode == Player.REPEAT_MODE_ONE) exo.seekTo(0)
        exo.prepare()
    }

    fun previous() {
        if (remote?.invoke(JamCmd.Prev) == true) return
        stopTail()
        if (position > 4000 || !exo.hasPreviousMediaItem()) exo.seekTo(0) else exo.seekToPreviousMediaItem()
        exo.prepare()
    }

    fun seek(ms: Long) {
        if (remote?.invoke(JamCmd.Seek(ms)) == true) return
        stopTail()
        exo.seekTo(ms.coerceIn(0, duration.coerceAtLeast(0)))
    }

    fun setSpeed(speed: Float, pitch: Float) {
        _speed.value = PlaybackParameters(speed.coerceIn(0.25f, 3f), pitch.coerceIn(0.5f, 2f))
        exo.playbackParameters = _speed.value
    }

    /** Sets the start, then the end, then neither. */
    fun cycleLoop() {
        val l = loop.value
        loop.value = when {
            l == null -> Loop(position, null)
            l.to == null && position > l.from + 500 -> l.copy(to = position)
            else -> null
        }
    }

    /** The video in place of the audio alone, from the same moment. */
    fun setVideo(on: Boolean) {
        if (_video.value == on) return
        _video.value = on
        swap()
    }

    /** Loads the current song again, as the settings now want it. */
    private fun swap() {
        val i = exo.currentMediaItemIndex
        val e = _queue.value.entries.getOrNull(i) ?: return
        val at = position
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !_video.value).build()
        exo.replaceMediaItem(i, item(e, _video.value))
        exo.seekTo(i, at)
        exo.prepare()
    }

    private fun reload() {
        app.resolver.forget()
        if (_queue.value.current != null && !_video.value) swap()
    }

    // ---------------------------------------------------------------- while it plays

    /** Called from the loader's thread, with how loud a song was mastered. */
    fun heard(id: String, s: AudioStream) {
        val db = s.loudnessDb ?: return
        gains.edit().putFloat(id, db).apply()
        app.scope.launch { if (_queue.value.current?.id == id) volume() }
    }

    private fun gain(id: String?): Float {
        if (!app.settings.value.normalize || id == null) return 1f
        // Turned down only: turning a quiet song up would clip it.
        return 10f.pow(-gains.getFloat(id, 0f).coerceIn(0f, 20f) / 20f)
    }

    private fun volume() {
        exo.volume = gain(_queue.value.current?.id) * fade
    }

    private fun moved(reason: Int) {
        sync()
        volume()
        // The same song in another form: its video, or its audio by another way.
        val e = _queue.value.entries.getOrNull(_queue.value.index)
        if (e?.uid == last && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        last = e?.uid
        listenedMs = 0
        counted = null
        announced = null
        scrobbled = null
        loop.value = null
        segments.value = emptyList()
        videoSize.value = VideoSize.UNKNOWN
        if (sleep.value is Sleep.EndOfSong && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            sleep.value = null
            exo.pause()
        }
        val q = _queue.value
        val t = q.current ?: return
        if (_video.value && exo.currentMediaItem?.localConfiguration?.uri?.host != "hls" && !t.isLocal) swap()
        save()
        if (app.settings.value.sponsorBlock && !t.isLocal && !following) app.scope.launch {
            val found = runCatching { SponsorBlock.segments(t.id, (t.duration ?: 0) * 1000L) }.getOrDefault(emptyList())
            if (_queue.value.current?.id == t.id) segments.value = found
        }
        extend()
    }

    /** Keeps music coming: the last song's radio, before the queue runs out. */
    private fun extend(asked: Boolean = false) {
        val q = _queue.value
        val t = q.entries.lastOrNull()?.track ?: return
        if (!asked && !app.settings.value.autoplay || following || t.isLocal || q.upcoming.size > 1 || _repeat.value != Player.REPEAT_MODE_OFF || radio?.isActive == true) return
        radio = app.scope.launch {
            val more = runCatching { app.music.radio(t.id) }.getOrDefault(emptyList())
            val have = _queue.value.entries.map { it.track.id }.toSet()
            if (more.isNotEmpty() && _queue.value.entries.lastOrNull()?.track?.id == t.id) {
                exo.addMediaItems(more.filter { it.id !in have }.map { item(Entry(it)) })
                if (exo.playbackState == Player.STATE_ENDED && exo.playWhenReady && exo.hasNextMediaItem()) exo.seekToNextMediaItem()
            }
        }
    }

    private suspend fun tick() {
        val step = 200L
        while (true) {
            delay(step)
            sleepTimer()
            if (!exo.isPlaying) continue
            val e = _queue.value.entries.getOrNull(_queue.value.index) ?: continue
            val t = e.track
            val pos = position
            val total = duration
            loop.value?.let { l -> if (l.to != null && pos >= l.to) exo.seekTo(l.from) }
            segments.value.firstOrNull { pos in it.startMs until it.endMs - 400 }?.let {
                exo.seekTo(it.endMs.coerceAtMost(total))
                _notices.tryEmit(Notice.Skipped(((it.endMs - pos) / 1000).toInt()))
            }
            crossfade(pos, total)
            listenedMs += step
            pendingSeconds += step
            if (pendingSeconds >= 30_000) {
                if (app.settings.value.keepHistory) app.store.listened(pendingSeconds / 1000)
                pendingSeconds = 0
                save()
            }
            if (announced != e.uid && listenedMs > 2000) {
                announced = e.uid
                app.scope.launch { app.scrobbler.nowPlaying(listen(t)) }
            }
            if (counted != e.uid && listenedMs >= minOf(if (total > 0) total / 2 else 30_000, 30_000)) {
                counted = e.uid
                if (app.settings.value.keepHistory) app.store.played(t)
                if (app.settings.value.reportHistory && !t.isLocal) app.scope.launch { runCatching { app.music.reportPlay(t.id) } }
            }
            // Both services count a song over 30 s, after half of it or 4 minutes.
            if (total > 30_000 && scrobbled != e.uid && listenedMs >= minOf(total / 2, 240_000)) {
                scrobbled = e.uid
                app.scope.launch { app.scrobbler.listened(listen(t)) }
            }
        }
    }

    private fun listen(t: Track) = Listen(t.artistLine, t.title, t.album?.name, t.duration, System.currentTimeMillis() / 1000 - listenedMs / 1000)

    private fun sleepTimer() {
        val at = (sleep.value as? Sleep.At)?.time ?: return
        val left = at - System.currentTimeMillis()
        if (left <= 0) {
            sleep.value = null
            exo.pause()
            fade = 1f
            volume()
        } else if (left < 10_000 && tail == null) {
            fade = left / 10_000f
            volume()
        }
    }

    fun setSleep(s: Sleep?) {
        sleep.value = s
        fade = 1f
        volume()
    }

    /**
     * Crossfade: a second player takes over the end of the song while this one starts the
     * next, so the queue and the system's controls move on at the moment the fade starts.
     */
    private fun crossfade(pos: Long, total: Long) {
        val length = app.settings.value.crossfade * 1000L
        if (length == 0L || following || _video.value || total < 30_000 || !exo.hasNextMediaItem() || exo.repeatMode == Player.REPEAT_MODE_ONE || sleep.value is Sleep.EndOfSong) return
        val left = total - pos
        val now = exo.currentMediaItem ?: return
        if (tail == null && left in length + 1..length + 4000) {
            tail = build(main = false).apply {
                setMediaItem(now, total - length)
                volume = 0f
                playbackParameters = _speed.value
                prepare()
            }
        } else if (left <= length && left > 500) {
            val old = tail ?: return
            if (old.isPlaying || old.playbackState != Player.STATE_READY) return
            val loud = exo.volume
            old.volume = loud
            old.seekTo(pos)
            old.play()
            fade = 0f
            exo.seekToNextMediaItem()
            app.scope.launch {
                val steps = 40
                for (i in 1..steps) {
                    delay(length / steps)
                    if (tail !== old) break
                    val x = i / steps.toFloat()
                    // Equal power, so the middle isn't quieter than the ends.
                    old.volume = loud * kotlin.math.cos(x * Math.PI / 2).toFloat()
                    fade = kotlin.math.sin(x * Math.PI / 2).toFloat()
                    volume()
                }
                if (tail === old) stopTail()
            }
        }
    }

    private fun stopTail() {
        tail?.release()
        tail = null
        if (sleep.value !is Sleep.At) fade = 1f
        volume()
    }

    private fun failed(error: PlaybackException) {
        val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
        val q = _queue.value
        val e = q.entries.getOrNull(q.index) ?: return
        if (causes.any { it is CutShort } && e.track.id !in cut) {
            cut += e.track.id
            return swap()
        }
        val refused = causes.firstOrNull { it is Refused } as? Refused
        if (refused == null) {
            state()
            _notices.tryEmit(Notice.Offline)
            return
        }
        _notices.tryEmit(Notice.Unplayable(e.track.title, refused.reason))
        // One song may be blocked here; three in a row is something else.
        if (++failures < 3 && exo.hasNextMediaItem() && !following) {
            exo.seekToNextMediaItem()
            exo.prepare()
        } else {
            state()
        }
    }

    companion object {
        fun metadata(t: Track): MediaMetadata = MediaMetadata.Builder()
            .setTitle(t.title).setArtist(t.artistLine).setAlbumTitle(t.album?.name)
            .setArtworkUri(t.cover(544)?.let(Uri::parse))
            .setIsPlayable(true).setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
    }
}
