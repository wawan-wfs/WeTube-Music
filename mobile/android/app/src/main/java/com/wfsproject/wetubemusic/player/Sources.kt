package com.wfsproject.wetubemusic.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.core.AudioStream
import com.wfsproject.wetubemusic.core.Http
import com.wfsproject.wetubemusic.core.HttpError
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream

/** `wtm://song/<id>` for a song's audio, `wtm://hls/<id>.m3u8` for the video with it. */
object SongUri {
    fun audio(id: String): Uri = Uri.parse("wtm://song/$id")
    fun video(id: String): Uri = Uri.parse("wtm://hls/$id.m3u8")
}

/** YouTube cut the file short, as it does on some networks: the rest has to come another way. */
class CutShort : IOException("The stream ended early")

/** A song's audio, read a piece at a time: YouTube slows down anyone who asks for it whole. */
private class SongSource(private val app: App) : BaseDataSource(true) {
    private var stream: AudioStream? = null
    private var uri: Uri? = null
    private var at = 0L
    private var end = 0L
    private var response: Response? = null
    private var input: InputStream? = null
    private var left = 0L

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        uri = spec.uri
        val s = blocking { app.resolver.audio(spec.uri.lastPathSegment!!) }
        app.player.heard(spec.uri.lastPathSegment!!, s)
        stream = s
        at = spec.position
        end = if (spec.length == C.LENGTH_UNSET.toLong()) s.size else minOf(s.size, spec.position + spec.length)
        transferStarted(spec)
        return end - at
    }

    private fun <T> blocking(f: suspend () -> T): T = try {
        runBlocking { f() }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw java.io.InterruptedIOException()
    }

    private fun piece() {
        var s = stream!!
        val last = minOf(at + PIECE, end) - 1
        for (attempt in 0..1) {
            val r = Http.client.newCall(Request.Builder().url("${s.url}&range=$at-$last").header("User-Agent", s.userAgent).build()).execute()
            if (r.isSuccessful) {
                response = r
                input = r.body!!.byteStream()
                left = last - at + 1
                return
            }
            r.close()
            if (attempt == 1 || r.code !in listOf(403, 410)) throw if (r.code == 403 && at > 0) CutShort() else HttpError(r.code, "HTTP ${r.code}")
            // The address ran out, or was for another network.
            s = blocking { app.resolver.audio(uri!!.lastPathSegment!!, fresh = true) }
            stream = s
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (at >= end) return C.RESULT_END_OF_INPUT
        if (input == null) piece()
        val n = input!!.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (n < 0) throw CutShort()
        at += n
        left -= n
        if (left == 0L) closePiece()
        bytesTransferred(n)
        return n
    }

    private fun closePiece() {
        runCatching { response?.close() }
        response = null
        input = null
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        closePiece()
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }

    private companion object {
        const val PIECE = 512L * 1024
    }
}

/** Sends each address to what reads it: the app's own, or whatever Android knows. */
private class RoutingSource(private val app: App, private val songs: DataSource.Factory, private val rest: DataSource.Factory) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var current: DataSource? = null

    override fun addTransferListener(l: TransferListener) {
        listeners += l
    }

    override fun open(spec: DataSpec): Long {
        val hls = spec.uri.scheme == "wtm" && spec.uri.host == "hls"
        val source = (if (spec.uri.scheme == "wtm" && !hls) songs else rest).createDataSource()
        listeners.forEach(source::addTransferListener)
        current = source
        if (!hls) return source.open(spec)
        val url = try {
            runBlocking { app.resolver.hls(spec.uri.lastPathSegment!!.removeSuffix(".m3u8")) }
        } catch (e: InterruptedException) {
            throw java.io.InterruptedIOException()
        }
        return source.open(spec.withUri(Uri.parse(url)))
    }

    override fun read(b: ByteArray, off: Int, len: Int) = current!!.read(b, off, len)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() {
        current?.close()
        current = null
    }
}

class Sources(private val app: App) {
    val cache: SimpleCache by lazy {
        SimpleCache(File(app.cacheDir, "songs"), LeastRecentlyUsedCacheEvictor(app.settings.value.cacheMb.coerceAtLeast(64).toLong() shl 20), StandaloneDatabaseProvider(app))
    }

    val factory: DataSource.Factory by lazy {
        val songs = CacheDataSource.Factory().setCache(cache)
            .setCacheKeyFactory { "${it.uri.lastPathSegment}:${app.settings.value.quality}" }
            .setUpstreamDataSourceFactory { SongSource(app) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val rest = DefaultDataSource.Factory(app as Context, DefaultHttpDataSource.Factory().setUserAgent(app.resolver.hlsUserAgent).setAllowCrossProtocolRedirects(true))
        DataSource.Factory { RoutingSource(app, songs, rest) }
    }

    fun clear() {
        cache.keys.toList().forEach(cache::removeResource)
    }
}
