package com.wfsproject.wetubemusic.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.MainActivity
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.inLanguage
import com.wfsproject.wetubemusic.core.Http
import com.wfsproject.wetubemusic.core.HttpError
import com.wfsproject.wetubemusic.core.JsonFile
import com.wfsproject.wetubemusic.core.Link
import com.wfsproject.wetubemusic.core.Links
import com.wfsproject.wetubemusic.core.Mp4Tags
import com.wfsproject.wetubemusic.core.Thumb
import com.wfsproject.wetubemusic.core.Track
import com.wfsproject.wetubemusic.core.await
import com.wfsproject.wetubemusic.player.CutShort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

@Serializable
data class Downloaded(val track: Track, val uri: String, val size: Long, val at: Long)

enum class Stage { Waiting, WaitingForWifi, Running, Failed }

data class Download(val track: Track, val stage: Stage, val progress: Float = 0f)

/** Songs saved as tagged `.m4a` files in the device's music folder, one at a time. */
class Downloads(private val app: App) {
    private val file = JsonFile(File(app.filesDir, "downloads.json"), ListSerializer(Downloaded.serializer()), emptyList())
    val done: StateFlow<List<Downloaded>> = file.state
    private val _queue = MutableStateFlow<List<Download>>(emptyList())
    val queue: StateFlow<List<Download>> = _queue
    private var worker: Job? = null
    private var current: String? = null

    fun uri(id: String): String? = file.value.firstOrNull { it.track.id == id }?.uri

    fun add(tracks: List<Track>) {
        val have = (file.value.map { it.track.id } + _queue.value.filter { it.stage != Stage.Failed }.map { it.track.id }).toSet()
        val new = tracks.filter { !it.isLocal && it.id !in have }.distinctBy { it.id }
        if (new.isEmpty()) return
        _queue.update { q -> q.filterNot { d -> new.any { it.id == d.track.id } } + new.map { Download(it, Stage.Waiting) } }
        start()
    }

    fun start() {
        if (worker?.isActive == true) return
        if (_queue.value.none { it.stage != Stage.Failed }) return
        ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
        worker = app.scope.launch { work() }
    }

    fun cancel(id: String) {
        _queue.update { q -> q.filterNot { it.track.id == id } }
        if (current == id) {
            worker?.cancel()
            worker = null
            start()
        }
        if (_queue.value.none { it.stage != Stage.Failed }) stopService()
    }

    fun cancelAll() {
        worker?.cancel()
        worker = null
        _queue.value = emptyList()
        stopService()
    }

    fun delete(d: Downloaded) {
        file.update { l -> l.filterNot { it.track.id == d.track.id } }
        app.scope.launch(Dispatchers.IO) {
            runCatching {
                val u = Uri.parse(d.uri)
                if (u.scheme == "file") File(u.path!!).delete() else app.contentResolver.delete(u, null, null)
            }
        }
    }

    /** Files the user deleted elsewhere leave the list. */
    suspend fun prune() {
        val gone = withContext(Dispatchers.IO) {
            file.value.filter { d -> runCatching { app.contentResolver.openFileDescriptor(Uri.parse(d.uri), "r")!!.close() }.exceptionOrNull() is java.io.FileNotFoundException }
        }
        if (gone.isNotEmpty()) file.update { it - gone.toSet() }
    }

    private fun stopService() {
        app.stopService(Intent(app, DownloadService::class.java))
    }

    private fun set(id: String, stage: Stage, progress: Float = 0f) = _queue.update { q -> q.map { if (it.track.id == id) it.copy(stage = stage, progress = progress) else it } }

    private suspend fun work() {
        try {
            while (true) {
                val next = _queue.value.firstOrNull { it.stage != Stage.Failed }?.track ?: break
                if (app.settings.value.wifiOnly && app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
                    _queue.update { q -> q.map { if (it.stage == Stage.Failed) it else it.copy(stage = Stage.WaitingForWifi) } }
                    break
                }
                current = next.id
                set(next.id, Stage.Running)
                try {
                    val saved = withContext(Dispatchers.IO) { save(next) }
                    file.update { listOf(saved) + it.filterNot { d -> d.track.id == next.id } }
                    _queue.update { q -> q.filterNot { it.track.id == next.id } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Downloads", "couldn't save ${next.id}", e)
                    set(next.id, Stage.Failed)
                }
            }
            stopService()
        } finally {
            current = null
        }
    }

    private suspend fun save(t: Track): Downloaded {
        val dir = File(app.cacheDir, "saving").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val raw = File(dir, "raw")
        fetch(t.id, raw)
        val muxed = File(dir, "muxed").also { remux(raw, it) }
        val cover = t.cover(1200)?.let { url -> runCatching { Http.client.newCall(Request.Builder().url(url).build()).await().use { r -> r.body?.bytes()?.takeIf { r.isSuccessful && isPicture(it) } } }.getOrNull() }
        val lyrics = runCatching { app.lyrics.find(t)?.toLrc() }.getOrNull()
        val tagged = File(dir, "tagged")
        Mp4Tags.write(muxed, tagged, Mp4Tags.Tags(t.title, t.artistLine, t.album?.name, lyrics, cover, Links.song(t.id)))
        val uri = publish(t, tagged)
        return Downloaded(t.copy(setId = null), uri.toString(), tagged.length(), System.currentTimeMillis()).also { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun isPicture(b: ByteArray) = b.size > 4 && (b[0] == 0xff.toByte() && b[1] == 0xd8.toByte() || b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte())

    private suspend fun fetch(id: String, to: File) {
        var s = app.resolver.audio(id, aac = true)
        var at = 0L
        var renewed = false
        to.outputStream().use { out ->
            val buf = ByteArray(1 shl 16)
            while (at < s.size) {
                val end = minOf(at + (1 shl 20), s.size) - 1
                Http.client.newCall(Request.Builder().url("${s.url}&range=$at-$end").header("User-Agent", s.userAgent).build()).await().use { r ->
                    if (r.isSuccessful) {
                        val from = at
                        val input = r.body!!.byteStream()
                        while (at <= end) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), end - at + 1).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n)
                            at += n
                        }
                        if (at == from) throw CutShort()
                    } else if (!renewed && r.code == 403) {
                        renewed = true
                        s = app.resolver.audio(id, aac = true, fresh = true)
                    } else {
                        throw HttpError(r.code, "HTTP ${r.code}")
                    }
                }
                set(id, Stage.Running, at.toFloat() / s.size)
            }
        }
    }

    /** From YouTube's fragments to a plain file any player can seek in. */
    private fun remux(from: File, to: File) {
        val x = MediaExtractor()
        try {
            x.setDataSource(from.path)
            val i = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("no audio")
            x.selectTrack(i)
            val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val o = muxer.addTrack(x.getTrackFormat(i))
                muxer.start()
                val buf = ByteBuffer.allocate(1 shl 18)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val n = x.readSampleData(buf, 0)
                    if (n < 0) break
                    info.set(0, n, x.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(o, buf, info)
                    x.advance()
                }
                muxer.stop()
            } finally {
                muxer.release()
            }
        } finally {
            x.release()
        }
    }

    private fun publish(t: Track, from: File): Uri {
        val name = "${t.artistLine} - ${t.title}".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.', '-').take(120).ifEmpty { t.id } + ".m4a"
        if (Build.VERSION.SDK_INT < 29) {
            val dir = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: app.filesDir
            return Uri.fromFile(from.copyTo(File(dir, name), overwrite = true))
        }
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/WeTube Music")
            put(MediaStore.Audio.Media.TITLE, t.title)
            put(MediaStore.Audio.Media.ARTIST, t.artistLine)
            t.album?.let { put(MediaStore.Audio.Media.ALBUM, it.name) }
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: throw IOException("the music folder can't be written to")
        try {
            resolver.openOutputStream(uri)!!.use { o -> from.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** Music already on the device, newest first. Needs the audio permission. */
    suspend fun device(): List<Track> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Track>()
        val c = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID)
        app.contentResolver.query(c, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { q ->
            while (q.moveToNext()) {
                val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), q.getLong(5)).toString()
                out += Track(
                    id = "device-${q.getLong(0)}", title = q.getString(1) ?: continue,
                    artists = q.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING }?.let { listOf(Link(it)) }.orEmpty(),
                    album = q.getString(3)?.let { Link(it) }, duration = (q.getLong(4) / 1000).toInt(),
                    thumbs = listOf(Thumb(art, 300, 300)), localUri = ContentUris.withAppendedId(c, q.getLong(0)).toString(),
                )
            }
        }
        out
    }
}

/** Keeps the app alive while songs are being saved, and shows how far along they are. */
class DownloadService : Service() {
    private var job: Job? = null

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(base.inLanguage(App.app.settings.value.language))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            App.app.downloads.cancelAll()
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.tab_downloads), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, ID, notification(App.app.downloads.queue.value), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        job?.cancel()
        job = App.app.scope.launch {
            var last = -1
            App.app.downloads.queue.collect { q ->
                val step = q.size * 1000 + ((q.firstOrNull { it.stage == Stage.Running }?.progress ?: 0f) * 20).toInt()
                if (step == last) return@collect
                last = step
                getSystemService(NotificationManager::class.java).notify(ID, notification(q))
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(q: List<Download>): android.app.Notification {
        val now = q.firstOrNull { it.stage == Stage.Running }
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(this, 2, Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(now?.track?.title ?: getString(R.string.tab_downloads))
            .setContentText(resources.getQuantityString(R.plurals.songs_left, q.size, q.size))
            .setProgress(100, ((now?.progress ?: 0f) * 100).toInt(), now == null)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .addAction(0, getString(R.string.cancel), cancel).build()
    }

    /** Android ends a data service after six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val ID = 41
        const val CANCEL = "cancel"
    }
}
