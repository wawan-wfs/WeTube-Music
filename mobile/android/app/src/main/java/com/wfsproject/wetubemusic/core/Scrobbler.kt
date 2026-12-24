package com.wfsproject.wetubemusic.core

import com.wfsproject.wetubemusic.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@Serializable
data class Listen(val artist: String, val title: String, val album: String? = null, val duration: Int? = null, val at: Long)

/**
 * Tells ListenBrainz and Last.fm what's playing, and what was listened to: a song counts
 * after half its length or 4 minutes, the rule both use. What can't be sent waits for the next.
 */
class Scrobbler(private val vault: Vault, dir: File, private val settings: () -> Settings) {
    val listenBrainz = MutableStateFlow(vault.get("listenbrainz")?.substringBefore('\n'))
    val lastFm = MutableStateFlow(vault.get("lastfm")?.substringBefore('\n'))
    private val waitingBrainz = JsonFile(File(dir, "listenbrainz.json"), ListSerializer(Listen.serializer()), emptyList())
    private val waitingLast = JsonFile(File(dir, "lastfm.json"), ListSerializer(Listen.serializer()), emptyList())
    private val sending = Mutex()

    val lastFmAvailable = BuildConfig.LASTFM_KEY.isNotEmpty() && BuildConfig.LASTFM_SECRET.isNotEmpty()

    private fun secret(name: String) = vault.get(name)?.substringAfter('\n')

    /** The name of the account the token is for. */
    suspend fun connectListenBrainz(token: String): String {
        val v = Http.json(Request.Builder().url(LB + "validate-token").header("Authorization", "Token ${token.trim()}").build())
        val name = v["user_name"].str?.takeIf { v["valid"].bool == true } ?: throw IOException("invalid token")
        vault.put("listenbrainz", "$name\n${token.trim()}")
        listenBrainz.value = name
        return name
    }

    fun disconnectListenBrainz() {
        vault.put("listenbrainz", null)
        waitingBrainz.update { emptyList() }
        listenBrainz.value = null
    }

    fun disconnectLastFm() {
        vault.put("lastfm", null)
        waitingLast.update { emptyList() }
        lastFm.value = null
    }

    /** Last.fm's desktop sign-in: [open] shows the page where the user allows it. */
    suspend fun connectLastFm(open: (String) -> Unit): String {
        val token = last("auth.getToken", emptyMap())["token"].str ?: throw IOException("no token from Last.fm")
        open("https://www.last.fm/api/auth/?api_key=${BuildConfig.LASTFM_KEY}&token=$token")
        repeat(100) {
            delay(3000)
            val s = runCatching { last("auth.getSession", mapOf("token" to token)) }.getOrNull()?.get("session") ?: return@repeat
            val name = s["name"].str ?: return@repeat
            vault.put("lastfm", "$name\n${s["key"].str}")
            lastFm.value = name
            return name
        }
        throw IOException("not allowed")
    }

    private suspend fun last(method: String, params: Map<String, String>, post: Boolean = false): J {
        val all = sortedMapOf("method" to method, "api_key" to BuildConfig.LASTFM_KEY).apply { putAll(params) }
        val signature = all.entries.joinToString("") { it.key + it.value } + BuildConfig.LASTFM_SECRET
        val md5 = MessageDigest.getInstance("MD5").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        val form = FormBody.Builder().apply { all.forEach { (k, v) -> add(k, v) } }.add("api_sig", md5).add("format", "json").build()
        val req = Request.Builder().header("User-Agent", Http.APP_UA)
        val v = if (post) Http.json(req.url(FM).post(form).build())
        else Http.json(req.url("$FM?" + (0 until form.size).joinToString("&") { "${form.encodedName(it)}=${form.encodedValue(it)}" }).build())
        if (!v["error"].isNull) throw HttpError(400, v["message"].str ?: "Last.fm")
        return v
    }

    private fun metadata(l: Listen) = buildJsonObject {
        put("artist_name", l.artist)
        put("track_name", l.title)
        if (l.album != null) put("release_name", l.album)
        putJsonObject("additional_info") {
            put("media_player", "WeTube Music")
            put("submission_client", "WeTube Music")
            put("submission_client_version", BuildConfig.VERSION_NAME)
            put("music_service", "music.youtube.com")
            if (l.duration != null) put("duration_ms", l.duration * 1000L)
        }
    }

    private suspend fun submit(type: String, listens: List<Listen>) {
        val token = secret("listenbrainz") ?: return
        val body = buildJsonObject {
            put("listen_type", type)
            putJsonArray("payload") {
                listens.forEach { l ->
                    addJsonObject {
                        if (type != "playing_now") put("listened_at", l.at)
                        put("track_metadata", metadata(l))
                    }
                }
            }
        }
        Http.text(Request.Builder().url(LB + "submit-listens").header("Authorization", "Token $token").post(jsonBody(body)).build())
    }

    suspend fun nowPlaying(l: Listen) {
        if (!settings().scrobble) return
        if (listenBrainz.value != null) runCatching { submit("playing_now", listOf(l)) }
        val key = secret("lastfm")
        if (lastFmAvailable && key != null) runCatching {
            last("track.updateNowPlaying", buildMap {
                put("artist", l.artist)
                put("track", l.title)
                l.album?.let { put("album", it) }
                l.duration?.let { put("duration", it.toString()) }
                put("sk", key)
            }, post = true)
        }
    }

    suspend fun listened(l: Listen) {
        if (!settings().scrobble) return
        if (listenBrainz.value != null) waitingBrainz.update { (it + l).takeLast(1000) }
        if (lastFmAvailable && lastFm.value != null) waitingLast.update { (it + l).takeLast(1000) }
        flush()
    }

    private suspend fun flush() = sending.withLock {
        while (waitingBrainz.value.isNotEmpty()) {
            val batch = waitingBrainz.value.take(50)
            if (runCatching { submit(if (batch.size == 1) "single" else "import", batch) }.isFailure) break
            waitingBrainz.update { it.drop(batch.size) }
        }
        val key = secret("lastfm")
        while (key != null && waitingLast.value.isNotEmpty()) {
            val batch = waitingLast.value.take(50)
            val params = buildMap {
                batch.forEachIndexed { i, l ->
                    put("artist[$i]", l.artist)
                    put("track[$i]", l.title)
                    put("timestamp[$i]", l.at.toString())
                    l.album?.let { put("album[$i]", it) }
                    l.duration?.let { put("duration[$i]", it.toString()) }
                }
                put("sk", key)
            }
            if (runCatching { last("track.scrobble", params, post = true) }.isFailure) break
            waitingLast.update { it.drop(batch.size) }
        }
    }

    private companion object {
        const val LB = "https://api.listenbrainz.org/1/"
        const val FM = "https://ws.audioscrobbler.com/2.0/"
    }
}
