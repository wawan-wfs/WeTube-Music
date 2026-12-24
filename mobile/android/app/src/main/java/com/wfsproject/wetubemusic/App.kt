package com.wfsproject.wetubemusic

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import com.wfsproject.wetubemusic.core.Http
import com.wfsproject.wetubemusic.core.JsonFile
import com.wfsproject.wetubemusic.core.LocalStore
import com.wfsproject.wetubemusic.core.LyricsFinder
import com.wfsproject.wetubemusic.core.Scrobbler
import com.wfsproject.wetubemusic.core.Settings
import com.wfsproject.wetubemusic.core.StreamResolver
import com.wfsproject.wetubemusic.core.Vault
import com.wfsproject.wetubemusic.core.YouTubeMusic
import com.wfsproject.wetubemusic.core.YtApi
import com.wfsproject.wetubemusic.downloads.Downloads
import com.wfsproject.wetubemusic.player.PlayerHub
import com.wfsproject.wetubemusic.player.Room
import com.wfsproject.wetubemusic.ui.Nav
import com.wfsproject.wetubemusic.widget.PlayerWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Everything that lives as long as the process does. */
class App : Application(), ImageLoaderFactory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings by lazy { JsonFile(File(filesDir, "settings.json"), Settings.serializer(), Settings()) }
    val vault by lazy { Vault(this) }
    val store by lazy { LocalStore(filesDir) }
    val api by lazy { YtApi(vault) { settings.value } }
    val music by lazy { YouTubeMusic(api) { settings.value } }
    val resolver by lazy { StreamResolver(api) { settings.value } }
    val lyrics by lazy { LyricsFinder(music, File(filesDir, "lyrics")) }
    val scrobbler by lazy { Scrobbler(vault, filesDir) { settings.value } }
    val downloads by lazy { Downloads(this) }
    val player by lazy { PlayerHub(this) }
    val room by lazy { Room(this) }
    val nav by lazy { Nav() }

    override fun onCreate() {
        super.onCreate()
        app = this
        PlayerWidget.follow(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Http.client)
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(160L shl 20).build() }
        .crossfade(180)
        .build()

    companion object {
        lateinit var app: App
            private set
    }
}
