package com.wfsproject.wetubemusic

import android.Manifest
import android.app.PictureInPictureParams
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.wfsproject.wetubemusic.core.Links
import com.wfsproject.wetubemusic.core.SearchFilter
import com.wfsproject.wetubemusic.core.Updater
import com.wfsproject.wetubemusic.player.PlaybackService
import com.wfsproject.wetubemusic.ui.MusicTheme
import com.wfsproject.wetubemusic.ui.Page
import com.wfsproject.wetubemusic.ui.Panel
import com.wfsproject.wetubemusic.ui.Shell
import com.wfsproject.wetubemusic.ui.VideoView
import com.wfsproject.wetubemusic.ui.isDark
import com.wfsproject.wetubemusic.ui.say
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null
    private var pip by mutableStateOf(false)
    private var fullscreen by mutableStateOf(false)
    private var language = "system"
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun attachBaseContext(base: Context) {
        language = App.app.settings.value.language
        super.attachBaseContext(base.inLanguage(language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = App.app
        setContent {
            val settings by app.settings.state.collectAsState()
            val dark = isDark(settings)
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(settings.language) { if (settings.language != language) recreate() }
            val playing by app.player.playing.collectAsState()
            val awake = fullscreen || playing && settings.keepScreenOn && app.nav.player && app.nav.panel == Panel.Lyrics
            LaunchedEffect(awake) { if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            BackHandler(fullscreen) { showFullscreen(false) }
            MusicTheme(settings, dark) {
                if (pip || fullscreen) Box(Modifier.fillMaxSize().background(Color.Black).clickable(enabled = !pip) { showFullscreen(false) }) { VideoView(Modifier.fillMaxSize()) }
                else Shell()
            }
        }
        if (savedInstanceState == null) handle(intent)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) lifecycleScope.launch {
            // Asked once there's something to show in one.
            app.player.playing.first { it }
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (savedInstanceState == null && app.settings.value.checkUpdates) lifecycleScope.launch {
            runCatching { Updater.check(BuildConfig.VERSION_NAME) }.getOrNull()?.let { say(R.string.version_available, it.version) }
        }
    }

    override fun onStart() {
        super.onStart()
        // Being bound to is what lets the service show its notification once a song plays.
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        controller?.let(MediaController::releaseFuture)
        controller = null
        App.app.player.save()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val app = App.app
        if (intent.getBooleanExtra(SHOW_PLAYER, false)) app.nav.player = true
        // "Play … on WeTube Music", said to the assistant.
        if (intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val q = intent.getStringExtra(SearchManager.QUERY).orEmpty()
            if (q.isBlank()) app.player.resume() else app.change(null) { app.music.search(q, SearchFilter.Songs).tracks.firstOrNull()?.let(app.player::playRadio) }
            return
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }?.let { text ->
            val o = Links.parse(text)
            if (o != null) app.open(o) else if (intent.action == Intent.ACTION_SEND) app.nav.open(Page.Search(text.take(200)))
        }
    }

    fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val s = App.app.player.videoSize.value
        // Android refuses anything longer than about 2.39 to 1.
        val ratio = if (s.height > 0) (s.width.toFloat() / s.height).coerceIn(0.42f, 2.38f) else 16f / 9
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational((ratio * 1000).toInt(), 1000)).build()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val p = App.app.player
        if (p.video.value && p.playing.value && (App.app.nav.player || fullscreen)) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip = isInPictureInPictureMode
    }

    fun showFullscreen(on: Boolean) {
        fullscreen = on
        val s = App.app.player.videoSize.value
        requestedOrientation = if (on && s.width > s.height) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        const val SHOW_PLAYER = "show-player"
    }
}
