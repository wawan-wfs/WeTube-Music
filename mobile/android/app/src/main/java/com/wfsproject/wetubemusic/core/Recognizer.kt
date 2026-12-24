package com.wfsproject.wetubemusic.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/**
 * Shazam's audio signature: peaks picked from a 16 kHz mono spectrogram, in its binary format.
 *
 * Ported from the desktop app's `src/recognize/signature.rs`, itself a port of SongRec
 * 0.8.2, copyright marin-m and the SongRec contributors,
 * https://github.com/marin-m/SongRec, licensed under the GNU GPL v3.
 */
class Signature private constructor(private val samples: Int, private val bands: List<List<Peak>>) {
    private class Peak(val pass: Int, val magnitude: Int, val bin: Int)

    val durationMs: Int get() = (samples * 1000L / SAMPLE_RATE).toInt()
    val peaks: Int get() = bands.sumOf { it.size }

    fun toBinary(): ByteArray {
        val body = ByteArrayOutputStream()
        fun u32(out: ByteArrayOutputStream, v: Int) = repeat(4) { out.write(v ushr (8 * it)) }
        fun u16(out: ByteArrayOutputStream, v: Int) = repeat(2) { out.write(v ushr (8 * it)) }
        bands.forEachIndexed { band, peaks ->
            if (peaks.isEmpty()) return@forEachIndexed
            val b = ByteArrayOutputStream()
            var pass = 0
            for (p in peaks) {
                if (p.pass - pass >= 255) {
                    b.write(0xff)
                    u32(b, p.pass)
                    pass = p.pass
                }
                b.write(p.pass - pass)
                u16(b, p.magnitude)
                u16(b, p.bin)
                pass = p.pass
            }
            u32(body, 0x60030040 + band)
            u32(body, b.size())
            body.write(b.toByteArray())
            repeat((4 - b.size() % 4) % 4) { body.write(0) }
        }
        val size = body.size() + 8
        val out = ByteBuffer.allocate(48 + size).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0xcafe2580.toInt()).putInt(0).putInt(size).putInt(0x94119c00.toInt())
        repeat(3) { out.putInt(0) }
        out.putInt(3 shl 27) // 16 kHz
        repeat(2) { out.putInt(0) }
        out.putInt(samples + (SAMPLE_RATE * 0.24f).toInt()).putInt((15 shl 19) + 0x40000)
        out.putInt(0x40000000).putInt(size)
        out.put(body.toByteArray())
        val bytes = out.array()
        val crc = CRC32().apply { update(bytes, 8, bytes.size - 8) }.value.toInt()
        out.putInt(4, crc)
        return bytes
    }

    private class Generator {
        val ring = ShortArray(2048)
        var ringAt = 0
        val ffts = Array(256) { FloatArray(1025) }
        var fftsAt = 0
        val spread = Array(256) { FloatArray(1025) }
        var spreadAt = 0
        var done = 0
        val bands = List(4) { mutableListOf<Peak>() }
        private val re = FloatArray(2048)
        private val im = FloatArray(2048)

        fun feed(chunk: ShortArray, from: Int) {
            chunk.copyInto(ring, ringAt, from, from + 128)
            ringAt = (ringAt + 128) and 2047
            for (i in 0 until 2048) {
                re[i] = ring[(i + ringAt) and 2047] * WINDOW[i]
                im[i] = 0f
            }
            fft(re, im)
            val out = ffts[fftsAt]
            for (i in 0..1024) out[i] = max((re[i] * re[i] + im[i] * im[i]) / (1 shl 17), 1e-10f)
            fftsAt = (fftsAt + 1) and 255
            spread()
            if (++done >= 46) recognize()
        }

        private fun spread() {
            val s = spread[spreadAt]
            ffts[(fftsAt - 1) and 255].copyInto(s)
            for (i in 0..1022) s[i] = max(s[i], max(s[i + 1], s[i + 2]))
            for (former in intArrayOf(1, 3, 6)) {
                val f = spread[(spreadAt - former) and 255]
                for (i in f.indices) f[i] = max(f[i], s[i])
            }
            spreadAt = (spreadAt + 1) and 255
        }

        private fun mag(v: Float) = max(ln(v), 1f / 64) * 1477.3f + 6144f

        private fun recognize() {
            val fft46 = ffts[(fftsAt - 46) and 255]
            val spread49 = spread[(spreadAt - 49) and 255]
            for (bin in 10..1014) {
                val v = fft46[bin]
                if (v < 1f / 64 || v < spread49[bin - 1]) continue
                var around = 0f
                for (o in NEAR) around = max(around, spread49[bin + o])
                if (v <= around) continue
                for (o in WHEN) around = max(around, spread[(spreadAt + o) and 255][bin - 1])
                if (v <= around) continue
                val m = mag(v)
                val before = mag(fft46[bin - 1])
                val after = mag(fft46[bin + 1])
                val flat = m * 2 - before - after
                // The peak was tested against the spread spectrum, so it can be flat here.
                if (flat <= 0f || !flat.isFinite()) continue
                val corrected = (bin * 64 + ((after - before) * 32 / flat).toInt()) and 0xffff
                val band = when ((corrected * (16000f / 2 / 1024 / 64)).toInt()) {
                    in 250..519 -> 0
                    in 520..1449 -> 1
                    in 1450..3499 -> 2
                    in 3500..5500 -> 3
                    else -> continue
                }
                bands[band] += Peak(done - 46, m.toInt().coerceIn(0, 0xffff), corrected)
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private val NEAR = intArrayOf(-10, -7, -4, -3, 1, 2, 5, 8)
        private val WHEN = intArrayOf(-53, -45, 165, 172, 179, 186, 193, 200, 214, 221, 228, 235, 242, 249)
        private val WINDOW = FloatArray(2048) { (0.5 - 0.5 * cos(2 * PI * (it + 1) / 2049.0)).toFloat() }
        private val COS = FloatArray(1024) { cos(2 * PI * it / 2048).toFloat() }
        private val SIN = FloatArray(1024) { -sin(2 * PI * it / 2048).toFloat() }

        /** In place, for 2048 points. */
        internal fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    re[i] = re[j].also { re[j] = re[i] }
                    im[i] = im[j].also { im[j] = im[i] }
                }
            }
            var len = 2
            while (len <= n) {
                val step = n / len
                for (i in 0 until n step len) {
                    for (k in 0 until len / 2) {
                        val a = i + k
                        val b = a + len / 2
                        val c = COS[k * step]
                        val s = SIN[k * step]
                        val x = re[b] * c - im[b] * s
                        val y = re[b] * s + im[b] * c
                        re[b] = re[a] - x
                        im[b] = im[a] - y
                        re[a] += x
                        im[a] += y
                    }
                }
                len = len shl 1
            }
        }

        fun of(samples: ShortArray, count: Int = samples.size): Signature {
            val g = Generator()
            for (i in 0 until count / 128) g.feed(samples, i * 128)
            return Signature(count, g.bands)
        }
    }
}

/** The request follows SongRec 0.8.2 (`communication.rs`), under the same license as above. */
object Shazam {
    data class Heard(val title: String, val artist: String)

    /** Null when no song like it is known. */
    suspend fun identify(sig: Signature): Heard? {
        val now = System.currentTimeMillis()
        val uri = "data:audio/vnd.shazam.sig;base64," + java.util.Base64.getEncoder().encodeToString(sig.toBinary())
        val body = buildJsonObject {
            putJsonObject("geolocation") { put("altitude", 300); put("latitude", 45); put("longitude", 2) }
            putJsonObject("signature") { put("samplems", sig.durationMs); put("timestamp", now); put("uri", uri) }
            put("timestamp", now)
            put("timezone", "Europe/Paris")
        }
        val url = "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/${UUID.randomUUID().toString().uppercase()}/${UUID.randomUUID()}" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"
        val v = Http.json(
            Request.Builder().url(url).header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 6.0.1; SM-G920F Build/MMB29K)")
                .header("Content-Language", "en_US").post(jsonBody(body)).build()
        )
        return heard(v)
    }

    fun heard(v: J): Heard? = v["track"]["title"].str?.let { Heard(it, v["track"]["subtitle"].str.orEmpty()) }
}
