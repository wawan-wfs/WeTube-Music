package com.wfsproject.wetubemusic.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import com.wfsproject.wetubemusic.core.Settings
import kotlin.math.ln

/** The device's own equalizer, bass boost and loudness, on the player's audio session. Some devices have none. */
class Effects(session: Int) {
    private val equalizer = runCatching { Equalizer(0, session) }.getOrNull()
    private val bass = runCatching { BassBoost(0, session) }.getOrNull()
    private val loudness = runCatching { LoudnessEnhancer(session) }.getOrNull()

    val available: Boolean get() = equalizer != null

    fun apply(s: Settings) {
        runCatching {
            equalizer?.let { eq ->
                val (low, high) = eq.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
                for (i in 0 until eq.numberOfBands) {
                    // The app has five bands; a device with others gets the nearest by pitch.
                    val hz = eq.getCenterFreq(i.toShort()) / 1000.0
                    val nearest = FREQUENCIES.indices.minBy { kotlin.math.abs(ln(hz.coerceAtLeast(1.0)) - ln(FREQUENCIES[it].toDouble())) }
                    eq.setBandLevel(i.toShort(), (s.bands.getOrElse(nearest) { 0 } * 100).coerceIn(low, high).toShort())
                }
                eq.enabled = s.equalizer
            }
        }
        runCatching {
            bass?.setStrength((s.bass * 10).coerceIn(0, 1000).toShort())
            bass?.enabled = s.equalizer && s.bass > 0
        }
        runCatching {
            loudness?.setTargetGain(s.loudness * 100)
            loudness?.enabled = s.equalizer && s.loudness > 0
        }
    }

    companion object {
        val FREQUENCIES = listOf(60, 230, 910, 3600, 14000)
        val PRESETS = linkedMapOf(
            "flat" to listOf(0, 0, 0, 0, 0),
            "bass" to listOf(6, 4, 0, 0, 1),
            "vocal" to listOf(-2, 0, 4, 3, 0),
            "treble" to listOf(0, 0, 1, 4, 6),
            "rock" to listOf(5, 2, -1, 3, 5),
            "pop" to listOf(-1, 2, 4, 2, -1),
            "dance" to listOf(5, 3, 1, 2, 4),
            "acoustic" to listOf(3, 2, 1, 3, 2),
        )
    }
}
