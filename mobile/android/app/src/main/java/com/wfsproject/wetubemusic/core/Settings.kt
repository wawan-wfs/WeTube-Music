package com.wfsproject.wetubemusic.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

@Serializable
data class Settings(
    // Look
    val theme: String = "dark", // "dark" | "light" | "system"
    val oled: Boolean = false,
    val highContrast: Boolean = false,
    val accent: Long = 0xFFFF0033,
    /** Player colors taken from the cover. */
    val coverColors: Boolean = true,
    val reduceMotion: Boolean = false,
    val language: String = "system", // "system" | "en" | "in"
    val layout: String = "auto", // "auto" | "tablet" | "phone"
    val navigation: String = "auto", // "auto" | "bottom" | "rail"
    // What YouTube Music shows
    val country: String = "",
    val hideExplicit: Boolean = false,
    val showVideos: Boolean = true,
    val restrictedMode: Boolean = false,
    // Playback
    val quality: String = "high", // "high" | "low"
    val normalize: Boolean = true,
    val skipSilence: Boolean = false,
    val crossfade: Int = 0,
    val autoplay: Boolean = true,
    val sponsorBlock: Boolean = false,
    val stopWithApp: Boolean = false,
    val equalizer: Boolean = false,
    val bands: List<Int> = List(EQ_BANDS) { 0 },
    val bass: Int = 0,
    val loudness: Int = 0,
    val vocals: String = "off",
    val cacheMb: Int = 512,
    // Lyrics
    val lyricsSize: Int = 24,
    val lyricsTranslate: Boolean = false,
    val keepScreenOn: Boolean = true,
    // Downloads
    val wifiOnly: Boolean = false,
    // Privacy
    val keepHistory: Boolean = true,
    val reportHistory: Boolean = true,
    val scrobble: Boolean = true,
    val jamName: String = "",
    val checkUpdates: Boolean = true,
) {
    /** YouTube still knows Indonesian by the code Android gave up. */
    fun contentLanguage(): String = when (val l = if (language == "system") Locale.getDefault().language else language) {
        "in" -> "id"
        "iw" -> "he"
        else -> l.ifEmpty { "en" }
    }

    fun contentCountry(): String = country.ifEmpty { Locale.getDefault().country.takeIf { it.length == 2 } ?: "US" }

    companion object {
        const val EQ_BANDS = 5
    }
}

/** One value kept as a JSON file, written in the background and always whole. */
class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>, default: T) {
    private val _state = MutableStateFlow(runCatching { AppJson.decodeFromString(serializer, file.readText()) }.getOrDefault(default))
    val state: StateFlow<T> = _state
    val value: T get() = _state.value

    fun update(f: (T) -> T) {
        val before = _state.value
        _state.update(f)
        if (_state.value != before) writer.execute(::write)
    }

    private fun write() {
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(AppJson.encodeToString(serializer, _state.value))
            tmp.renameTo(file)
        }
    }

    private companion object {
        val writer = Executors.newSingleThreadExecutor()
    }
}
