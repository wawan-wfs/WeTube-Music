package com.wfsproject.wetubemusic.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpError(val status: Int, message: String) : IOException(message)

class NotSignedIn : IOException("Not signed in")

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
    })
}

object Http {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    val APP_UA = "WeTubeMusic-Android/${com.wfsproject.wetubemusic.BuildConfig.VERSION_NAME} (https://github.com/wawan-wfs/WeTube-Music)"
    val JSON = "application/json; charset=utf-8".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** The body of a request's answer; an [HttpError] for anything but success. */
    suspend fun text(req: Request): String = client.newCall(req).await().use { r ->
        val body = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }
        if (!r.isSuccessful) throw HttpError(r.code, "HTTP ${r.code}")
        body
    }

    suspend fun json(req: Request): J = withContext(Dispatchers.Default) { J.parse(text(req)) }
}

fun jsonBody(e: JsonElement) = e.toString().toRequestBody(Http.JSON)

/** music.youtube.com's own API, signed in or not. The desktop app's `src/ytmapi.rs`, for Android. */
class YtApi(private val vault: Vault, private val settings: () -> Settings) {
    private data class Web(val version: String, val visitor: String, val sts: Int?, val at: Long)

    private val webLock = Mutex()
    private var web: Web? = null
    private val _session = MutableStateFlow(vault.get(VAULT)?.let { runCatching { AppJson.decodeFromString<Session>(it) }.getOrNull() }?.takeIf { it.valid })
    val session: StateFlow<Session?> = _session

    val signedIn: Boolean get() = _session.value != null

    fun signIn(s: Session) {
        _session.value = s
        vault.put(VAULT, AppJson.encodeToString(Session.serializer(), s))
    }

    fun signOut() {
        _session.value = null
        vault.put(VAULT, null)
    }

    private fun keep(used: Session, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        synchronized(this) {
            val now = _session.value ?: return
            // Signed out, or in as someone else, while the request ran.
            if (now.get("SID") != used.get("SID")) return
            val next = now.updated(setCookies)
            if (next != now) signIn(next)
        }
    }

    private suspend fun web(fresh: Boolean = false): Web = webLock.withLock {
        val now = System.currentTimeMillis()
        web?.takeIf { !fresh && now - it.at < 12 * 3600_000 }?.let { return it }
        val read = runCatching {
            val html = Http.text(Request.Builder().url(ORIGIN).header("User-Agent", Http.UA).header("Cookie", CONSENT).header("Accept-Language", "en").build())
            fun between(a: String) = html.substringAfter(a, "").substringBefore('"').ifEmpty { null }
            Web(
                between("\"INNERTUBE_CLIENT_VERSION\":\"") ?: FALLBACK_VERSION,
                between("\"VISITOR_DATA\":\"")?.replace("\\u003d", "=").orEmpty(),
                Regex("\"STS\":(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull(),
                now,
            )
        }.getOrNull()
        (read ?: web ?: Web(FALLBACK_VERSION, "", null, 0)).also { web = it }
    }

    suspend fun visitorData(fresh: Boolean = false): String {
        val w = web(fresh)
        if (w.visitor.isNotEmpty()) return w.visitor
        val v = call("music/get_search_suggestions", auth = false) { put("input", "") }["responseContext"]["visitorData"].str.orEmpty()
        webLock.withLock { web = web?.copy(visitor = v) }
        return v
    }

    suspend fun signatureTimestamp(): Int? = web().sts

    /** [auth]: as the account, when one is signed in. */
    suspend fun call(endpoint: String, auth: Boolean = true, body: JsonObjectBuilder.() -> Unit): J {
        val s = if (auth) _session.value else null
        var wait = 500L
        repeat(2) { i ->
            try {
                return once(endpoint, s, fresh = i > 0 && s == null, body)
            } catch (e: HttpError) {
                if (e.status != 429 && e.status < 500 && !(s == null && e.status in listOf(400, 403))) throw e
            } catch (e: IOException) {
                if (i > 0) throw e
            }
            delay(wait)
            wait *= 3
        }
        return once(endpoint, s, false, body)
    }

    suspend fun callSignedIn(endpoint: String, body: JsonObjectBuilder.() -> Unit): J {
        if (!signedIn) throw NotSignedIn()
        return call(endpoint, true, body)
    }

    private suspend fun once(endpoint: String, s: Session?, fresh: Boolean, body: JsonObjectBuilder.() -> Unit): J {
        val w = web(fresh)
        val prefs = settings()
        val visitor = s?.visitorData ?: w.visitor
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", w.version)
                    put("platform", "DESKTOP")
                    put("originalUrl", ORIGIN)
                    put("visitorData", visitor)
                    put("hl", prefs.contentLanguage())
                    put("gl", prefs.contentCountry())
                    put("timeZone", TimeZone.getDefault().id)
                    put("utcOffsetMinutes", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000)
                }
                putJsonObject("request") { put("useSsl", true) }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                    if (prefs.restrictedMode) put("enableSafetyMode", true)
                }
            }
            body()
        }
        val req = Request.Builder()
            .url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", Http.UA)
            .header("Origin", ORIGIN).header("X-Origin", ORIGIN).header("Referer", "$ORIGIN/")
            .header("X-YouTube-Client-Name", "67").header("X-YouTube-Client-Version", w.version)
            .apply {
                if (visitor.isNotEmpty()) header("X-Goog-Visitor-Id", visitor)
                sign(this, s)
            }
            .post(jsonBody(payload)).build()
        return Http.client.newCall(req).await().use { r ->
            if (s != null) keep(s, r.headers("Set-Cookie"))
            val text = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }
            if (!r.isSuccessful) throw HttpError(r.code, runCatching { J.parse(text)["error"]["message"].str }.getOrNull() ?: "HTTP ${r.code}")
            withContext(Dispatchers.Default) { J.parse(text) }
        }
    }

    private fun sign(b: Request.Builder, s: Session?) {
        if (s == null) {
            b.header("Cookie", CONSENT)
        } else {
            b.header("Cookie", s.cookie).header("Authorization", s.authorization(ORIGIN, System.currentTimeMillis() / 1000)).header("X-Goog-AuthUser", "0")
        }
    }

    /** One of the player's own statistics addresses, which puts a play in the account's history. */
    suspend fun ping(url: String) {
        val s = _session.value ?: return
        val req = Request.Builder().url(url).header("User-Agent", Http.UA).header("Origin", ORIGIN).header("Referer", "$ORIGIN/").apply { sign(this, s) }.build()
        Http.client.newCall(req).await().close()
    }

    companion object {
        const val ORIGIN = "https://music.youtube.com"
        private const val FALLBACK_VERSION = "1.20261006.10.00"
        private const val CONSENT = "SOCS=CAISAiAD"
        private const val VAULT = "youtube"
    }
}

/** Runs work once for callers that ask for the same key at the same time. */
class Shared<K : Any, V> {
    private val lock = Mutex()
    private val running = HashMap<K, CompletableDeferred<V>>()

    suspend fun run(key: K, work: suspend () -> V): V {
        var mine = false
        val d = lock.withLock { running.getOrPut(key) { mine = true; CompletableDeferred() } }
        if (!mine) return d.await()
        try {
            return work().also { d.complete(it) }
        } catch (e: Throwable) {
            d.completeExceptionally(e)
            throw e
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) { lock.withLock { running.remove(key) } }
        }
    }
}

internal fun JsonObject.with(k: String, v: JsonElement) = JsonObject(this + (k to v))
