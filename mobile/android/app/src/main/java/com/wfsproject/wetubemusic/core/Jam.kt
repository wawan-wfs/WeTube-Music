package com.wfsproject.wetubemusic.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Room codes: no 0/O, 1/I/L, so they survive being read out loud. */
object JamCode {
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 6

    fun new(): String = java.security.SecureRandom().let { r -> (1..LENGTH).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("") }

    /** [code] cleaned up, if it's a room's: 6 characters, or the 8 some apps write with `JM` in front. */
    fun normalize(code: String): String? {
        val c = code.filter { !it.isWhitespace() && it != '-' }.uppercase(java.util.Locale.ROOT)
        val key = if (c.length == LENGTH + 2) c.takeIf { it.startsWith("JM") }?.drop(2) ?: return null else c
        return key.takeIf { it.length == LENGTH && it.all { ch -> ch in ALPHABET } }
    }

    /** Opens the room in the desktop app too, through the relay's own site. */
    fun link(code: String) = "https://aerimusic.app/jam/?c=$code"
}

@Serializable
data class JamMember(val id: String, val name: String)

@Serializable
data class JamState(
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    /** Who added which song. */
    val by: Map<String, String> = emptyMap(),
    val owner: Map<String, String> = emptyMap(),
    val vid: String = "",
    val pos: Long = 0,
    val playing: Boolean = false,
    @SerialName("play_now") val playNow: Boolean = false,
    @SerialName("guest_waiting") val guestWaiting: Int? = 5,
)

@Serializable
data class JamTick(val vid: String, val pos: Long, val playing: Boolean)

sealed interface JamCmd {
    data class Add(val track: Track) : JamCmd
    data class Next(val track: Track) : JamCmd
    data object Toggle : JamCmd
    data object Skip : JamCmd
    data object Prev : JamCmd
    data class Seek(val pos: Long) : JamCmd
    data class Jump(val index: Int) : JamCmd

    val isControl: Boolean get() = this !is Add && this !is Next
}

sealed interface JamEvent {
    data class Welcome(val you: String, val host: String, val control: Boolean, val queue: Boolean, val members: List<JamMember>) : JamEvent
    data class Members(val host: String, val members: List<JamMember>) : JamEvent
    data class Control(val on: Boolean, val queue: Boolean) : JamEvent
    /** [at]: when, by this device's clock, playback was at the position given. */
    data class State(val state: JamState, val at: Long) : JamEvent
    data class Tick(val tick: JamTick, val at: Long) : JamEvent
    data class Req(val from: String, val name: String, val cmd: JamCmd) : JamEvent
    data class Notice(val code: String) : JamEvent
    data class Closed(val code: String) : JamEvent
    data object Reconnecting : JamEvent
}

/**
 * The connection to a Listen together room, on the relay the desktop app uses, so the two
 * can share one. No audio goes through it: everyone streams the song themselves.
 */
class Jam(private val scope: CoroutineScope, val code: String, private val create: Boolean, private val name: String, private val onEvent: suspend (JamEvent) -> Unit) {
    private val out = Channel<String>(Channel.UNLIMITED)
    private var offset = 0L
    private var bestRtt = Long.MAX_VALUE
    private val job: Job = scope.launch { run() }

    private fun send(type: String, body: JsonObject = JsonObject(emptyMap())) {
        out.trySend(body.with("t", JsonPrimitive(type)).toString())
    }

    fun state(s: JamState) = send("state", AppJson.encodeToJsonElement(s).jsonObject)
    fun tick(t: JamTick) = send("tick", AppJson.encodeToJsonElement(t).jsonObject)
    fun control(on: Boolean, queue: Boolean) = send("control", buildJsonObject { put("on", on); put("queue", queue) })
    fun request(cmd: JamCmd) = send("req", buildJsonObject { put("cmd", encode(cmd)) })

    /** As the host: closes the room for everyone. */
    fun end() = send("end")

    fun leave() {
        send("bye")
        scope.launch {
            delay(300)
            job.cancel()
        }
    }

    private suspend fun run() {
        var first = create
        var retries = 0
        while (scope.isActive) {
            val started = System.currentTimeMillis()
            val welcomed = booleanArrayOf(false)
            when (val end = session(first, welcomed)) {
                null -> return
                "dropped" -> {}
                else -> return onEvent(JamEvent.Closed(end))
            }
            if (welcomed[0]) first = false
            if (System.currentTimeMillis() - started > 120_000) retries = 0
            if (++retries > 6) return onEvent(JamEvent.Closed("lost"))
            onEvent(JamEvent.Reconnecting)
            delay(2000L * retries)
        }
    }

    /** Null once left, `dropped` to try again, otherwise why it's over. */
    private suspend fun session(create: Boolean, welcomed: BooleanArray): String? {
        val incoming = Channel<String?>(Channel.UNLIMITED)
        val url = "https://jam.aerimusic.app/jam/$code".toHttpUrl().newBuilder()
            .addQueryParameter("create", if (create) "1" else "0").addQueryParameter("name", name).addQueryParameter("v", "1").build()
        val ws = Http.client.newWebSocket(Request.Builder().url(url).header("User-Agent", Http.APP_UA).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                incoming.trySend(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                incoming.trySend(null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                incoming.trySend(null)
            }
        })
        val writer = scope.launch {
            for (m in out) ws.send(m)
        }
        val keepalive = scope.launch {
            while (true) {
                delay(25_000)
                ws.send("ping")
            }
        }
        try {
            for (text in incoming) {
                if (text == null) return "dropped"
                if (text == "pong") continue
                val v = runCatching { J.parse(text) }.getOrNull() ?: continue
                when (v["t"].str) {
                    "welcome" -> {
                        welcomed[0] = true
                        offset = (v["now"].long ?: 0) - System.currentTimeMillis()
                        bestRtt = Long.MAX_VALUE
                        onEvent(JamEvent.Welcome(v["you"].str.orEmpty(), v["host"].str.orEmpty(), v["control"].bool == true, v["queue"].bool != false, members(v)))
                        state(v["state"])?.let { onEvent(it) }
                        tick(v["tick"])?.let { onEvent(it) }
                        scope.launch {
                            repeat(5) {
                                ws.send("""{"t":"ping","c":${System.currentTimeMillis()}}""")
                                delay(200)
                            }
                        }
                    }
                    "members" -> onEvent(JamEvent.Members(v["host"].str.orEmpty(), members(v)))
                    "control" -> onEvent(JamEvent.Control(v["on"].bool == true, v["queue"].bool != false))
                    "state" -> state(v)?.let { onEvent(it) }
                    "tick" -> tick(v)?.let { onEvent(it) }
                    "req" -> decode(v["cmd"])?.let { onEvent(JamEvent.Req(v["from"].str.orEmpty(), v["name"].str.orEmpty(), it)) }
                    "pong" -> {
                        val rtt = System.currentTimeMillis() - (v["c"].long ?: continue)
                        if (rtt in 0 until bestRtt) {
                            bestRtt = rtt
                            offset = (v["s"].long ?: continue) - (v["c"].long!! + rtt / 2)
                        }
                    }
                    "error" -> when (val c = v["code"].str.orEmpty()) {
                        "denied", "rate" -> onEvent(JamEvent.Notice(c))
                        else -> return c.ifEmpty { "lost" }
                    }
                    "ended" -> return "ended"
                }
            }
            return null
        } finally {
            writer.cancel()
            keepalive.cancel()
            ws.close(1000, null)
        }
    }

    private fun members(v: J) = v["members"].list.map { JamMember(it["id"].str.orEmpty(), it["name"].str.orEmpty()) }

    private fun local(ts: Long?): Long {
        val now = System.currentTimeMillis()
        return now - (now + offset - (ts ?: (now + offset))).coerceIn(0, 60_000)
    }

    private fun state(v: J): JamEvent.State? = readState(v)?.let { JamEvent.State(it, local(v["ts"].long)) }

    private fun tick(v: J): JamEvent.Tick? {
        if (v.isNull) return null
        return JamEvent.Tick(JamTick(v["vid"].str ?: return null, v["pos"].long ?: 0, v["playing"].bool == true), local(v["ts"].long))
    }

    companion object {
        /** A room's state, or null when a song in it isn't one: the queue would no longer match its index. */
        fun readState(v: J): JamState? {
            if (v.isNull) return null
            val s = runCatching { AppJson.decodeFromJsonElement<JamState>(v.e!!) }.getOrNull() ?: return null
            if (s.vid.isNotEmpty() && !Links.isVideoId(s.vid)) return null
            // A missing cap is an old host's 5; only an explicit null lifts it.
            val cap = if ((v.e as JsonObject).containsKey("guest_waiting")) v["guest_waiting"].int else 5
            return s.copy(queue = s.queue.map { checked(it) ?: return null }, guestWaiting = cap)
        }

        /** A song from someone else in the room, who could send anything. */
        fun checked(t: Track): Track? {
            if (!Links.isVideoId(t.id)) return null
            return t.copy(localUri = null, setId = null, thumbs = t.thumbs.filter { youtubeImage(it.url) })
        }

        private fun youtubeImage(url: String): Boolean {
            val host = runCatching { java.net.URI(url) }.getOrNull()?.takeIf { it.scheme == "https" }?.host ?: return false
            return listOf("ytimg.com", "googleusercontent.com", "ggpht.com").any { host == it || host.endsWith(".$it") }
        }

        fun encode(c: JamCmd): JsonObject = buildJsonObject {
            when (c) {
                is JamCmd.Add -> { put("k", "add"); put("track", AppJson.encodeToJsonElement(c.track)) }
                is JamCmd.Next -> { put("k", "next"); put("track", AppJson.encodeToJsonElement(c.track)) }
                JamCmd.Toggle -> put("k", "toggle")
                JamCmd.Skip -> put("k", "skip")
                JamCmd.Prev -> put("k", "prev")
                is JamCmd.Seek -> { put("k", "seek"); put("pos", c.pos) }
                is JamCmd.Jump -> { put("k", "jump"); put("index", c.index) }
            }
        }

        fun decode(v: J): JamCmd? {
            fun track() = runCatching { AppJson.decodeFromJsonElement<Track>(v["track"].e!!) }.getOrNull()?.let(::checked)
            return when (v["k"].str) {
                "add" -> track()?.let { JamCmd.Add(it) }
                "next" -> track()?.let { JamCmd.Next(it) }
                "toggle" -> JamCmd.Toggle
                "skip" -> JamCmd.Skip
                "prev" -> JamCmd.Prev
                "seek" -> v["pos"].long?.let { JamCmd.Seek(it) }
                "jump" -> v["index"].int?.let { JamCmd.Jump(it) }
                else -> null
            }
        }
    }
}
