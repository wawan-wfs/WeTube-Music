package com.wfsproject.wetubemusic.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class AudioStream(val url: String, val size: Long, val mime: String, val itag: Int, val bitrate: Int, val loudnessDb: Float?, val userAgent: String, val expires: Long)

/** YouTube answered, and won't play this one: its own reason why. */
class Refused(val reason: String) : IOException(reason)

/**
 * Where a song's audio is. The clients and their profiles are the desktop app's
 * (`src/innertube.rs`), whose addresses need no cipher and no PO token; update together.
 */
class StreamResolver(private val api: YtApi, private val settings: () -> Settings) {
    private class Client(val name: String, val id: String, val version: String, val ua: String, val make: String, val model: String, val os: String, val osVersion: String, val sdk: Int? = null)

    private val visionOs = Client(
        "VISIONOS", "101", "1.02",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
        "Apple", "RealityDevice17,1", "visionOS", "26.5.23O471",
    )

    /** Plays the Made for Kids songs visionOS says aren't available. */
    private val iosProducer = Client(
        "IOS_PRODUCER", "92", "0.147.945",
        "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        "Apple", "iPhone16,2", "iPhone", "18.3.2.22D82",
    )

    private val streams = ConcurrentHashMap<String, AudioStream>()
    private val shared = Shared<String, AudioStream>()

    private suspend fun player(videoId: String, c: Client, freshVisitor: Boolean): J {
        val visitor = api.visitorData(freshVisitor)
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", c.name)
                    put("clientVersion", c.version)
                    put("deviceMake", c.make)
                    put("deviceModel", c.model)
                    put("userAgent", c.ua)
                    put("osName", c.os)
                    put("osVersion", c.osVersion)
                    put("hl", "en")
                    put("gl", "US")
                    put("visitorData", visitor)
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val req = Request.Builder().url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", c.ua).header("X-YouTube-Client-Name", c.id).header("X-YouTube-Client-Version", c.version)
            .header("X-Goog-Visitor-Id", visitor).header("Origin", "https://www.youtube.com")
            .post(jsonBody(body)).build()
        val v = Http.json(req)
        val status = v["playabilityStatus"]
        if (status["status"].str != "OK") throw Refused(status["reason"].str ?: status["status"].str ?: "Unavailable")
        return v
    }

    /** [aac]: only AAC in MP4, which a download is saved as. */
    suspend fun audio(videoId: String, aac: Boolean = false, fresh: Boolean = false): AudioStream {
        val key = if (aac) "$videoId:aac" else "$videoId:${settings().quality}"
        if (!fresh) streams[key]?.takeIf { it.expires > System.currentTimeMillis() }?.let { return it }
        return shared.run(key) {
            var last: Exception? = null
            for ((i, c) in listOf(visionOs, visionOs, iosProducer).withIndex()) {
                try {
                    return@run pick(player(videoId, c, i == 1), c, aac).also { streams[key] = it }
                } catch (e: Refused) {
                    last = last as? Refused ?: e
                } catch (e: HttpError) {
                    last = last ?: e
                }
            }
            throw last ?: IOException("no stream")
        }
    }

    private fun pick(v: J, c: Client, aac: Boolean): AudioStream {
        val formats = v["streamingData"]["adaptiveFormats"].list
        val itags = when {
            aac -> listOf(140, 139)
            settings().quality == "low" -> listOf(250, 249, 139, 251, 140)
            else -> listOf(251, 140, 250, 139)
        }
        val f = itags.firstNotNullOfOrNull { itag -> original(formats.filter { it["itag"].int == itag && it["url"].str != null && it["contentLength"].long != null }) }
            ?: throw Refused("No audio stream")
        val track = v["playerConfig"]["audioConfig"]
        val loudness = f["loudnessDb"].double ?: (track["trackAbsoluteLoudnessLkfs"].double ?: track["perceptualLoudnessDb"].double)?.let { it - (track["loudnessTargetLkfs"].double ?: -14.0) }
        val life = v["streamingData"]["expiresInSeconds"].long ?: 3600
        return AudioStream(
            f["url"].str!!, f["contentLength"].long!!, f["mimeType"].str.orEmpty().substringBefore(';'), f["itag"].int!!,
            f["averageBitrate"].int ?: f["bitrate"].int ?: 0, loudness?.toFloat(), c.ua, System.currentTimeMillis() + (life - 300).coerceAtLeast(60) * 1000,
        )
    }

    /** A dubbed video lists each format once for every language; this is the one it was made in. */
    private fun original(same: List<J>): J? =
        same.firstOrNull { it["audioTrack"]["id"].str?.endsWith(".4") == true } ?: same.firstOrNull { it["audioTrack"]["audioIsDefault"].bool == true } ?: same.firstOrNull()

    /** The HLS playlist: the video itself, and the audio where YouTube cuts the plain file short. */
    suspend fun hls(videoId: String): String = player(videoId, visionOs, false)["streamingData"]["hlsManifestUrl"].str ?: throw Refused("No video stream")

    fun known(videoId: String): AudioStream? = streams["$videoId:${settings().quality}"] ?: streams["$videoId:aac"]

    val hlsUserAgent: String get() = visionOs.ua

    fun forget() = streams.clear()
}
