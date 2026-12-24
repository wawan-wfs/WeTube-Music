package com.wfsproject.wetubemusic.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.SearchFilter
import com.wfsproject.wetubemusic.core.Shazam
import com.wfsproject.wetubemusic.core.Signature
import com.wfsproject.wetubemusic.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** Listens for up to 12 seconds, asking after 4, 8 and 12. [level] says how loud it is. */
@SuppressLint("MissingPermission")
private suspend fun listen(level: (Float) -> Unit): Shazam.Heard? = withContext(Dispatchers.IO) {
    val rate = Signature.SAMPLE_RATE
    val size = maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), rate)
    val mic = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
    try {
        check(mic.state == AudioRecord.STATE_INITIALIZED) { "no microphone" }
        mic.startRecording()
        val all = ShortArray(12 * rate)
        var n = 0
        for (seconds in listOf(4, 8, 12)) {
            while (n < seconds * rate) {
                coroutineContext.ensureActive()
                val got = mic.read(all, n, minOf(1600, seconds * rate - n))
                check(got > 0) { "the microphone stopped" }
                var peak = 0
                for (i in n until n + got) peak = maxOf(peak, abs(all[i].toInt()))
                level(peak / 32768f)
                n += got
            }
            Shazam.identify(Signature.of(all, n))?.let { return@withContext it }
        }
        null
    } finally {
        runCatching { mic.stop() }
        mic.release()
    }
}

@Composable
fun RecognizeScreen() {
    val app = App.app
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var level by remember { mutableFloatStateOf(0f) }
    var heard by remember { mutableStateOf<Shazam.Heard?>(null) }
    var found by remember { mutableStateOf<Track?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }

    fun start() {
        // The app's own music would be all it hears.
        app.player.pause()
        heard = null
        found = null
        message = null
        job = scope.launch {
            try {
                val h = listen { level = it }
                heard = h
                if (h == null) message = R.string.not_recognized
                else found = runCatching { app.music.search("${h.title} ${h.artist}", SearchFilter.Songs).tracks.firstOrNull() }.getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = if (e is java.io.IOException) R.string.offline_title else R.string.no_microphone
            } finally {
                job = null
                level = 0f
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) start() else message = R.string.no_microphone }
    fun tap() {
        val j = job
        if (j != null) j.cancel()
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else ask.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.recognize))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).padding(bottom = LocalBottomSpace.current), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(20.dp))
            val swell by animateFloatAsState(if (LocalReduceMotion.current) 0f else level, label = "level")
            val accent = MaterialTheme.colorScheme.primary
            Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { if (job != null) drawCircle(accent.copy(alpha = 0.18f), size.minDimension * (0.32f + swell * 0.18f)) }
                Box(Modifier.size(132.dp).clip(CircleShape).background(accent).clickable(role = Role.Button, onClick = ::tap), contentAlignment = Alignment.Center) {
                    Icon(if (job == null) Icons.Rounded.GraphicEq else Icons.Rounded.Stop, stringResource(if (job == null) R.string.start_listening else R.string.stop_listening), Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Text(stringResource(if (job != null) R.string.listening else message ?: R.string.recognize_text), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 380.dp))
            heard?.let { h ->
                Spacer(Modifier.height(28.dp))
                Text(h.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(h.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                found?.let { t -> Button(onClick = { app.player.playRadio(t); app.nav.player = true }) { Text(stringResource(R.string.play)) } }
                TextButton(onClick = { app.nav.open(Page.Search("${h.title} ${h.artist}")) }) { Text(stringResource(R.string.search)) }
            }
            Text(stringResource(R.string.recognize_note), Modifier.padding(top = 32.dp).widthIn(max = 420.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
