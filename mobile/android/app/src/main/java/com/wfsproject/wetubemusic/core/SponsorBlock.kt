package com.wfsproject.wetubemusic.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.security.MessageDigest

data class Segment(val startMs: Long, val endMs: Long)

/** Parts of a music video that aren't music. Only the start of the id's hash is sent, so the server isn't told which song it is. */
object SponsorBlock {
    suspend fun segments(videoId: String, durationMs: Long): List<Segment> {
        val hash = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray()).take(2).joinToString("") { "%02x".format(it) }
        val url = "https://sponsor.ajay.app/api/skipSegments/$hash".toHttpUrl().newBuilder()
            .addQueryParameter("categories", """["music_offtopic","sponsor","selfpromo","interaction"]""")
            .addQueryParameter("actionType", "skip").build()
        val v = try {
            Http.json(Request.Builder().url(url).header("User-Agent", Http.APP_UA).build())
        } catch (e: HttpError) {
            if (e.status == 404) return emptyList() else throw e
        }
        return parse(v, videoId, durationMs)
    }

    fun parse(v: J, videoId: String, durationMs: Long): List<Segment> = v.list.filter { it["videoID"].str == videoId }.flatMap { it["segments"].list }.mapNotNull { s ->
        val (a, b) = (s["segment"][0].double ?: return@mapNotNull null) to (s["segment"][1].double ?: return@mapNotNull null)
        // Marked on another cut of the video: its times are off here.
        val made = s["videoDuration"].double ?: 0.0
        if (s["actionType"].str != "skip" || b <= a + 0.5 || made > 0 && durationMs > 0 && kotlin.math.abs(made * 1000 - durationMs) > 3000) null
        else Segment((a * 1000).toLong(), (b * 1000).toLong())
    }.sortedBy { it.startMs }
}
