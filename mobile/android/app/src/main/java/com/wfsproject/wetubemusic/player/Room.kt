package com.wfsproject.wetubemusic.player

import android.os.Build
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.core.Jam
import com.wfsproject.wetubemusic.core.JamCmd
import com.wfsproject.wetubemusic.core.JamCode
import com.wfsproject.wetubemusic.core.JamEvent
import com.wfsproject.wetubemusic.core.JamMember
import com.wfsproject.wetubemusic.core.JamState
import com.wfsproject.wetubemusic.core.JamTick
import com.wfsproject.wetubemusic.core.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

data class RoomState(
    val code: String,
    val joined: Boolean = false,
    val you: String = "",
    val host: String = "",
    val members: List<JamMember> = emptyList(),
    val guestsControl: Boolean = false,
    val guestsAdd: Boolean = true,
    /** Who added which song. */
    val by: Map<String, String> = emptyMap(),
) {
    val hosting: Boolean get() = joined && you == host
}

/** Listen together: keeps this player with the room's, or the room's with this one. */
class Room(private val app: App) {
    private val _state = MutableStateFlow<RoomState?>(null)
    val state: StateFlow<RoomState?> = _state
    /** `lost`, `not_found`, `full`, `ended`, `denied`, `rate`… */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private var jam: Jam? = null
    private var sending: Job? = null
    private var owner = mutableMapOf<String, String>()
    private var corrected = 0L
    private val hub get() = app.player

    private val name get() = app.settings.value.jamName.ifBlank { Build.MODEL ?: "Android" }.take(24)

    fun create() = connect(JamCode.new(), true)
    fun join(code: String) = connect(code, false)

    private fun connect(code: String, create: Boolean) {
        leave()
        _state.value = RoomState(code)
        val mine = Jam(app.scope, code, create, name) { onEvent(it) }
        jam = mine
    }

    fun leave() {
        val s = _state.value ?: return
        if (s.hosting) jam?.end()
        jam?.leave()
        close()
    }

    private fun close() {
        jam = null
        sending?.cancel()
        sending = null
        owner.clear()
        hub.remote = null
        hub.following = false
        _state.value = null
    }

    fun allow(control: Boolean, add: Boolean) {
        jam?.control(control, add)
        _state.value = _state.value?.copy(guestsControl = control, guestsAdd = add)
    }

    private fun onEvent(e: JamEvent) {
        val s = _state.value ?: return
        when (e) {
            is JamEvent.Welcome -> {
                _state.value = s.copy(joined = true, you = e.you, host = e.host, members = e.members, guestsControl = e.control, guestsAdd = e.queue)
                role()
            }
            is JamEvent.Members -> {
                _state.value = s.copy(host = e.host, members = e.members)
                if ((e.host == s.you) != s.hosting) role()
            }
            is JamEvent.Control -> _state.value = s.copy(guestsControl = e.on, guestsAdd = e.queue)
            is JamEvent.State -> if (!s.hosting) follow(e.state, e.at)
            is JamEvent.Tick -> if (!s.hosting) align(e.tick, e.at)
            is JamEvent.Req -> if (s.hosting) apply(e)
            is JamEvent.Notice -> messages.tryEmit(e.code)
            is JamEvent.Closed -> {
                messages.tryEmit(e.code)
                close()
            }
            JamEvent.Reconnecting -> _state.value = s.copy(joined = false)
        }
    }

    private fun role() {
        val hosting = _state.value?.hosting == true
        hub.following = !hosting
        hub.remote = if (hosting) null else ::ask
        sending?.cancel()
        if (hosting) sending = app.scope.launch {
            launch {
                combine(hub.queue, hub.playing) { q, p -> q to p }.collectLatest {
                    // Several changes in a row go out as one.
                    delay(150)
                    jam?.state(snapshot())
                }
            }
            while (true) {
                delay(15_000)
                hub.queue.value.current?.takeIf { !it.isLocal }?.let { jam?.tick(JamTick(it.id, hub.position, hub.playing.value)) }
            }
        }
    }

    private fun ask(c: JamCmd): Boolean {
        val s = _state.value ?: return false
        if (if (c.isControl) s.guestsControl else s.guestsAdd) jam?.request(c) else messages.tryEmit("denied")
        return true
    }

    private fun snapshot(): JamState {
        val q = hub.queue.value
        val from = (q.index - 20).coerceAtLeast(0)
        val part = q.entries.drop(from).take(121).map { it.track }.filter { !it.isLocal }
        val now = q.current?.takeIf { !it.isLocal }
        return JamState(
            queue = part.map { it.copy(setId = null) },
            index = part.indexOfFirst { it.id == now?.id }.coerceAtLeast(0),
            by = _state.value?.by.orEmpty(), owner = owner,
            vid = now?.id.orEmpty(), pos = hub.position, playing = hub.playing.value,
        )
    }

    /** The host seeking changes neither the queue nor whether it plays. */
    fun moved() {
        if (_state.value?.hosting == true) jam?.state(snapshot())
    }

    private fun apply(e: JamEvent.Req) {
        val s = _state.value ?: return
        if (e.cmd.isControl && !s.guestsControl || !e.cmd.isControl && !s.guestsAdd) return
        fun add(t: Track, put: (List<Track>) -> Unit) {
            // No one guest fills the queue.
            if (hub.queue.value.upcoming.count { owner[it.track.id] == e.from } >= 5) return
            owner[t.id] = e.from
            _state.value = s.copy(by = s.by + (t.id to e.name))
            put(listOf(t))
        }
        when (val c = e.cmd) {
            is JamCmd.Add -> add(c.track, hub::enqueue)
            is JamCmd.Next -> add(c.track, hub::playNext)
            JamCmd.Toggle -> hub.toggle()
            JamCmd.Skip -> hub.next()
            JamCmd.Prev -> hub.previous()
            is JamCmd.Seek -> {
                hub.seek(c.pos)
                moved()
            }
            is JamCmd.Jump -> {
                // The guest counts from the start of the part that was sent.
                hub.jump(c.index + (hub.queue.value.index - 20).coerceAtLeast(0))
            }
        }
    }

    private fun follow(s: JamState, at: Long) {
        _state.value = _state.value?.copy(by = s.by)
        if (s.vid.isEmpty() || s.queue.isEmpty()) return hub.exo.pause()
        val mine = hub.queue.value
        if (mine.entries.map { it.track.id } != s.queue.map { it.id }) {
            val pos = s.pos + if (s.playing) System.currentTimeMillis() - at else 0
            hub.load(s.queue, s.index, pos, s.playing)
            corrected = System.currentTimeMillis()
        } else {
            if (mine.index != s.index) hub.exo.seekToDefaultPosition(s.index.coerceIn(s.queue.indices))
            align(JamTick(s.vid, s.pos, s.playing), at)
        }
    }

    private fun align(t: JamTick, at: Long) {
        val exo = hub.exo
        if (hub.queue.value.current?.id != t.vid) return
        if (exo.playWhenReady != t.playing) {
            exo.prepare()
            exo.playWhenReady = t.playing
        }
        val now = System.currentTimeMillis()
        val want = t.pos + if (t.playing) now - at else 0
        // A seek takes a moment to settle; another one right behind it would never let it.
        if (abs(hub.position - want) > 350 && now - corrected > 4000) {
            corrected = now
            exo.seekTo(want)
        }
    }
}
